package io.github.offlineglass.hook.adapters.xhs

import io.github.offlineglass.rendering.setFloatUniformExact

import io.github.offlineglass.hook.glasmio.GlasmioButton
import android.graphics.*
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.content.res.ColorStateList
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.adapters.setGlasmioContour
import io.github.offlineglass.rendering.NativeBackdropBlur
import io.github.offlineglass.rendering.PostureGlass

/** Video-feed background views only. Native text, artwork and hit targets stay native. */
internal class XhsVideoButtons {
    private val skins = LinkedHashMap<View, Material>()
    private var scanAt = 0L
    private var boundPlayer: View? = null
    private var boundBars = emptyList<View>()
    private var boundRows = emptyList<XhsVideoActionRow>()
    private val backdrop = XhsVideoBackdrop()
    private val foregrounds = LinkedHashMap<View, WhiteForeground>()
    private val dividers = LinkedHashMap<View, Float>()
    private var overlayRoot: View? = null
    private var shadowState = Long.MIN_VALUE
    private var shadowConfig: GlassConfig? = null
    private val shadowPosition = IntArray(2)
    private val shadowOverlay = object : Drawable() {
        private val rootPosition = IntArray(2)
        override fun draw(canvas: Canvas) {
            if (latestConfig.glassmioEnabled && latestConfig.liquidGlassEnabled && !latestConfig.solidBarEnabled) return
            val root = overlayRoot ?: return
            root.getLocationInWindow(rootPosition)
            val saved = canvas.save()
            // No button's shadow may darken either glass interior or its text.
            for (material in skins.values) material.excludeInterior(canvas, rootPosition)
            for (material in skins.values) material.drawShadow(canvas, rootPosition)
            canvas.restoreToCount(saved)
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    fun isEnabled(root: View): Boolean {
        refreshConfig(root, SystemClock.uptimeMillis())
        return latestConfig.enabled
    }

    fun updateComment(root: View, button: View, source: View, underlay: Int?) {
        val config = latestConfig
        if (overlayRoot !== root) {
            overlayRoot?.overlay?.remove(shadowOverlay)
            overlayRoot = root; root.overlay.add(shadowOverlay)
        }
        shadowOverlay.setBounds(0, 0, root.width, root.height)
        val material = skins.getOrPut(button) { Material(button, button.background, highlightScale = .60f) }
        val dark = XhsTopTheme.dark(root.context, config.themeMode)
        val fill = config.surfaceTintColor(dark)
        val sourceColor = underlay ?: (fill or Color.BLACK)
        if (config.solidBarEnabled) backdrop.release() else backdrop.bind(listOf(source))
        material.bind(backdrop.prepare(root), config, true, backdrop.consumeContentUpdate(), fill, dark, sourceColor)
        if (button.background !== material) button.background = material
        updateShadow(config)
    }
    fun update(root: View, bars: List<View>, player: View?, visiblePlayers: List<View>,
               rows: List<XhsVideoActionRow>) {
        val now = SystemClock.uptimeMillis()
        refreshConfig(root, now)
        val config = latestConfig
        if (player == null || !config.enabled) { restore(); return }
        if (overlayRoot !== root) {
            overlayRoot?.overlay?.remove(shadowOverlay)
            overlayRoot = root
            root.overlay.add(shadowOverlay)
        }
        shadowOverlay.setBounds(0, 0, root.width, root.height)
        if (boundPlayer !== player || boundBars != bars || boundRows != rows || scanAt == 0L || now - scanAt >= 500L) {
            boundPlayer = player
            if (boundBars != bars) boundBars = bars.toList()
            if (boundRows != rows) boundRows = rows.toList()
            scanAt = now
            val wanted = ArrayList<View>()
            val wantedForegrounds = LinkedHashSet<View>()
            val wantedDividers = LinkedHashSet<View>()
            fun whiten(view: View) {
                if (view is TextView || view is ImageView) wantedForegrounds.add(view)
                if (view is ViewGroup && !XhsTopBinding.isRecycler(view))
                    for (i in 0 until view.childCount) whiten(view.getChildAt(i))
            }
            for (row in rows) {
                wanted.add(row.left)
                wanted.add(row.right)
                // Preserve native active colors and the full bounds of like animations.
                whiten(row.comment)
            }
            for (bar in bars) {
                val comment = XhsTopBinding.find(bar) {
                    it.javaClass.name == "com.xingin.videofeed.container.bottombar.commentbar.InnerStreamBottomCommentBarView"
                } as? ViewGroup
                comment?.let { host ->
                    commentLayout(host)?.let { layout ->
                        commentPlate(layout, host.width)?.let { plate ->
                            wanted.add(plate)
                            whiten(layout)
                        }
                    }
                }
                // A clickable Lottie icon and a passive square plate occupy
                // the exact same slot in a direct sibling of the comment branch.
                val commentBranch = comment?.parent
                val fullscreen = (bar as? ViewGroup)?.children().orEmpty().filter { it !== commentBranch }
                    .mapNotNull(::fullscreenPair).singleOrNull()
                fullscreen?.let { (plate, icon) ->
                    wanted.add(plate)
                    whiten(icon)
                }
            }
            // The runtime tree identifies a separate 6px full-width strip
            // beneath the native seekbar. Preserve the seekbar and its listener.
            val item = (player.parent as? View)?.parent as? View
            val seek = item?.let { XhsTopBinding.find(it) { view ->
                view.javaClass.name == "com.xingin.video.feed.videoitem.progress.VideoSeekBar"
            } }
            val progress = seek?.parent?.parent as? ViewGroup
            progress?.children()?.singleOrNull { child ->
                child.javaClass == View::class.java && (!child.isClickable || rows.any { it.player === player }) &&
                    child.id == View.NO_ID &&
                    child.width >= progress.width * .95f && child.height in
                    1..(3f * root.resources.displayMetrics.density).toInt()
            }?.let(wantedDividers::add)
            foregrounds.keys.filter { it !in wantedForegrounds }.forEach { foregrounds.remove(it)?.restore() }
            dividers.keys.filter { it !in wantedDividers }.forEach { view ->
                dividers.remove(view)?.let { view.alpha = it }
            }
            for (view in wantedForegrounds) foregrounds.getOrPut(view) { WhiteForeground(view) }
            for (view in wantedDividers) dividers.putIfAbsent(view, view.alpha)
            skins.keys.toList().filter { it !in wanted }.forEach { view -> skins.remove(view)?.release() }
            for (view in wanted) skins.getOrPut(view) { Material(view, view.background, clearSurface = true) }
        }
        if (config.solidBarEnabled || skins.isEmpty()) backdrop.release() else backdrop.bind(visiblePlayers)
        val sourceState = backdrop.prepare(root)
        val sourceDirty = backdrop.consumeContentUpdate()
        for ((view, material) in skins) {
            material.bind(sourceState, config, visiblePlayers.isNotEmpty(), sourceDirty)
            if (view.background !== material) view.background = material
        }
        foregrounds.forEach { (view, ink) -> if (view.isShown) ink.apply() }
        dividers.keys.forEach { if (it.alpha != 0f) it.alpha = 0f }
        updateShadow(config)
    }

    private fun updateShadow(config: GlassConfig) {
        var state = 0L
        for (view in skins.keys) {
            view.getLocationInWindow(shadowPosition)
            state = state * 31 + shadowPosition[0]
            state = state * 31 + shadowPosition[1]
            state = state * 31 + view.width * 31 + view.height
            state = state * 31 + PostureGlass.revision(view,
                config.postureEffectsEnabled && config.liquidGlassEnabled && !config.solidBarEnabled)
        }
        if (state != shadowState || config != shadowConfig) {
            shadowState = state
            shadowConfig = config
            shadowOverlay.invalidateSelf()
        }
    }
    fun restore() {
        skins.values.forEach { it.release() }
        skins.clear(); scanAt = 0L
        boundPlayer = null
        boundBars = emptyList()
        boundRows = emptyList()
        foregrounds.values.forEach { it.restore() }; foregrounds.clear()
        dividers.forEach { (view, alpha) -> view.alpha = alpha }; dividers.clear()
        overlayRoot?.overlay?.remove(shadowOverlay); overlayRoot = null
        shadowState = Long.MIN_VALUE; shadowConfig = null
        backdrop.release()
    }
    private class WhiteForeground(private val view: View) {
        private val colors: ColorStateList? = (view as? TextView)?.textColors
        private val hints: ColorStateList? = (view as? TextView)?.hintTextColors
        private val originalFilter = (view as? ImageView)?.colorFilter
        private val originalTint = (view as? ImageView)?.imageTintList
        private val white = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        private val whiteTint = ColorStateList.valueOf(Color.WHITE)
        private val lottie = view.javaClass.name.contains("LottieAnimationView")
        private var callbackMethod: java.lang.reflect.Method? = null
        private var keyPath: Any? = null
        private var property: Any? = null
        private var callback: Any? = null
        private var lastDrawable: Drawable? = null
        private var lastComposition: Any? = null
        private val compositionGetter = if (lottie) runCatching { view.javaClass.getMethod("getComposition") }.getOrNull() else null
        private var tintAttempted = false
        private fun bindTint() {
            if (!lottie || tintAttempted || !XhsNativeBindings.ready) return
            tintAttempted = true
            runCatching {
                val filter = XhsNativeBindings.field("lottieFilter") ?: return@runCatching
                // The native XML color-filter call identifies the property;
                // KeyPath and ValueCallback are validated by their constructors.
                val method = view.javaClass.methods.single { method ->
                    val types = method.parameterTypes
                    types.size == 3 && types[1] == Any::class.java && method.returnType == Void.TYPE &&
                        types[0].constructors.any { it.parameterTypes.contentEquals(arrayOf(Array<String>::class.java)) } &&
                        types[2].constructors.any { it.parameterTypes.contentEquals(arrayOf(Any::class.java)) }
                }
                val keyType = method.parameterTypes[0]
                val valueType = method.parameterTypes[2]
                keyPath = keyType.getConstructor(Array<String>::class.java).newInstance(arrayOf("**") as Any)
                property = filter.get(null)
                callback = valueType.getConstructor(Any::class.java).newInstance(white)
                callbackMethod = method
            }.onFailure { android.util.Log.w("LiquidTabInject", "XHS fullscreen stroke tint unavailable", it) }
        }
        fun apply() {
            bindTint()
            // Native alpha controls send/input transitions; tint must never reveal hidden actions.
            if (view is TextView) {
                if (view.currentTextColor != Color.WHITE) view.setTextColor(Color.WHITE)
                if (view.currentHintTextColor != Color.WHITE) view.setHintTextColor(Color.WHITE)
            }
            if (view is ImageView) {
                if (lottie) {
                    if (callbackMethod == null) return
                    val composition = runCatching { compositionGetter?.invoke(view) }.getOrNull()
                    if (view.drawable !== lastDrawable || composition !== lastComposition) {
                        runCatching { callbackMethod!!.invoke(view, keyPath, property, callback) }
                        lastDrawable = view.drawable; lastComposition = composition
                    }
                } else {
                    if (view.imageTintList !== whiteTint) view.imageTintList = whiteTint
                    if (view.colorFilter !== white) view.colorFilter = white
                }
            }
        }
        fun restore() {
            if (view is TextView) { colors?.let(view::setTextColor); hints?.let(view::setHintTextColor) }
            if (view is ImageView) {
                if (lottie && callbackMethod != null) runCatching {
                    callbackMethod!!.invoke(view, keyPath, property, null)
                } else { view.imageTintList = originalTint; view.colorFilter = originalFilter }
            }
        }
    }
    private inner class Material(
        private val owner: View,
        private val original: Drawable?,
        private val highlightScale: Float = .84f,
        private val clearSurface: Boolean = false,
    ) : Drawable() {
        private var buttons: XhsNoteButtons? = null
        private var mount: ViewGroup? = null
        // Glasmio draws the exterior hairline and ambient shadow outside the
        // shape. Keep this extra output space out of native layout measurement.
        private val gutter = kotlin.math.ceil(8f * owner.resources.displayMetrics.density).toInt()
        private var sceneX = 0
        private var sceneY = 0
        private fun releaseButtons() {
            buttons?.release()
            buttons = null
            mount = null
        }

        private fun bindButtons(refresh: Boolean) {
            val parent = (owner as? ViewGroup) ?: owner.parent as? ViewGroup
            if (mount !== parent) releaseButtons()
            if (parent == null || !owner.isAttachedToWindow || !config.glassmioEnabled ||
                !config.liquidGlassEnabled || config.solidBarEnabled) {
                releaseButtons()
                return
            }
            val layer = buttons ?: XhsNoteButtons(parent, owner, gutter) { canvas ->
                canvas.drawColor(inputColor)
                if (hasSource && backdrop.scene.hasDisplayList()) {
                    canvas.translate(sceneX.toFloat(), sceneY.toFloat())
                    canvas.drawRenderNode(backdrop.scene)
                }
            }.also {
                buttons = it
                mount = parent
                PostureGlass.track(owner, false)
                node.discardDisplayList()
                recordingInputs.clear()
            }
            layer.visibility = if (owner.isShown) View.VISIBLE else View.INVISIBLE
            if (!owner.isShown) return
            owner.getLocationInWindow(ownerPosition)
            owner.rootView.getLocationInWindow(sourcePosition)
            val x = sourcePosition[0] - ownerPosition[0] + gutter
            val y = sourcePosition[1] - ownerPosition[1] + gutter
            val moved = x != sceneX || y != sceneY
            sceneX = x
            sceneY = y
            val inset = gutter.toFloat()
            layer.sync(listOf(GlasmioButton(RectF(inset, inset, owner.width + inset, owner.height + inset), 1f,
                surfaceColor = if (clearSurface) androidx.compose.ui.graphics.Color.Transparent else null,
                continuous = true)),
                refresh || moved)
        }
        private var hasSource = false
        private var sourceState = Long.MIN_VALUE
        private var config = GlassConfig()
        private var tint = Color.argb(32, 28, 28, 32)
        private var dark = true
        private var inputColor = Color.BLACK
        private var solidColor = Color.rgb(30, 30, 34)
        fun bind(state: Long, value: GlassConfig, hasPixels: Boolean, sourceDirty: Boolean,
                 fill: Int? = null, darkTheme: Boolean = true, underlay: Int = Color.BLACK) {
            val newTint = if (clearSurface) Color.TRANSPARENT else fill ?: Color.argb(32, 28, 28, 32)
            val changed = state != sourceState || config != value || hasSource != hasPixels ||
                tint != newTint || dark != darkTheme
            val baseChanged = inputColor != underlay
            if (baseChanged) recordingInputs.clear()
            inputColor = underlay
            tint = newTint
            dark = darkTheme
            solidColor = fill?.or(Color.BLACK) ?: Color.rgb(30, 30, 34)
            hasSource = hasPixels
            sourceState = state
            if (config != value) config = value
            bindButtons(changed || sourceDirty || baseChanged)
            if (buttons != null) {
                if (changed) invalidateSelf()
                return
            }
            if (sourceDirty && owner.isShown && !config.solidBarEnabled) {
                // HWUI can cache the filtered layer separately from the child
                // TextureView. Damage the small sampling node on each new frame.
                recordingInputs.clear()
                invalidateSelf()
            } else if (changed) invalidateSelf()
        }
        private val node = RenderNode("XHS-video-button")
        private val lens by lazy(LazyThreadSafetyMode.NONE) { PostureGlass.shader(GlassHostLayout.ROUNDED_RECT_REFRACTION_SHADER) }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shadowNode = RenderNode("XHS-video-button-independent-shadow")
        private val path = Path()
        private val shadowClip = Path()
        private val glassEdge = io.github.offlineglass.rendering.NativeGlassEdge()
        private val rect = RectF()
        private val sourcePosition = IntArray(2)
        private val ownerPosition = IntArray(2)
        private val effectInputs = io.github.offlineglass.rendering.ExactRenderInputs(9)
        private var blurEffect: RenderEffect? = null
        private val recordingInputs = io.github.offlineglass.rendering.ExactRenderInputs(4)
        override fun draw(canvas: Canvas) {
            if (buttons != null) return
            if (!canvas.isHardwareAccelerated || (!hasSource && !config.solidBarEnabled)) return
            val width = bounds.width().toFloat()
            val height = bounds.height().toFloat()
            if (width <= 0 || height <= 0) return
            val dp = owner.resources.displayMetrics.density
            val blur = minOf(config.blurRadius, 8f) * dp
            val pad = NativeBackdropBlur.padding(blur, 24f * dp * config.refractionPaddingScale).toInt()
            val w = bounds.width() + pad * 2
            val h = bounds.height() + pad * 2
            val radius = minOf(width, height) / 2f
            if (rect.width() != width || rect.height() != height || path.isEmpty) {
                rect.set(0f, 0f, width, height)
                path.setGlasmioContour(rect, radius)
            }
            if (config.solidBarEnabled) {
                if (node.hasDisplayList()) node.discardDisplayList()
                PostureGlass.track(owner, false)
                io.github.offlineglass.rendering.FlatGlassSurface.draw(canvas, path, paint,
                    solidColor, dark, dp, config.outlineEnabled)
                return
            }
            val dynamic = config.postureEffectsEnabled && config.liquidGlassEnabled && !config.solidBarEnabled
            PostureGlass.sync(lens, owner, dynamic, config.liquidViscosity,
                config.flowHorizontalStrength, config.flowVerticalStrength)
            owner.getLocationInWindow(ownerPosition)
            val root = owner.rootView
            root.getLocationInWindow(sourcePosition)
            val sx = sourcePosition[0] - ownerPosition[0] + pad
            val sy = sourcePosition[1] - ownerPosition[1] + pad
            effectInputs.set(0, width)
            effectInputs.set(1, height)
            effectInputs.set(2, pad.toFloat())
            effectInputs.set(3, sx.toFloat())
            effectInputs.set(4, sy.toFloat())
            effectInputs.set(5, root.width.toFloat())
            effectInputs.set(6, root.height.toFloat())
            effectInputs.set(7, dp)
            effectInputs.set(8, blur)
            val geometryChanged = !effectInputs.matches(config)
            val poseChanged = PostureGlass.effectChanged(lens)
            if (geometryChanged) {
                lens.setFloatUniform("size", width, height)
                lens.setFloatUniform("offset", -pad.toFloat(), -pad.toFloat())
                lens.setFloatUniform("cornerRadii", radius, radius, radius, radius)
                lens.setFloatUniform("safeSampleBounds", maxOf(.5f, sx + .5f), maxOf(.5f, sy + .5f),
                    minOf(w - .5f, sx + root.width - .5f), minOf(h - .5f, sy + root.height - .5f))
                lens.setFloatUniform("refractionHeight", 12f * dp)
                lens.setFloatUniform("refractionAmount", -24f * dp * config.refractionScale)
                lens.setFloatUniform("depthEffect", 0f)
                lens.setFloatUniform("detachedGeometry", 0f, 0f, 0f)
                lens.setFloatUniformExact("flowingLiquidEnabled", 1f)
                lens.setFloatUniformExact("unifiedDropletPilot", 0f)
                lens.setFloatUniformExact("directionalRimPilot", 0f)
                lens.setFloatUniformExact("monotoneFlowPilot", 0f)
                lens.setFloatUniformExact("flowMotionEnabled", 1f)
                lens.setFloatUniform("continuousShape", 0f)
                blurEffect = NativeBackdropBlur.effect(blur)
                effectInputs.commit(config)
            }
            if (geometryChanged || poseChanged) {
                val background = checkNotNull(blurEffect)
                node.setRenderEffect(if (config.liquidGlassEnabled && !config.solidBarEnabled)
                    RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(lens, "content"), background)
                    else background)
            }
            val scene = backdrop.scene
            recordingInputs.set(0, w.toFloat())
            recordingInputs.set(1, h.toFloat())
            recordingInputs.set(2, sx.toFloat())
            recordingInputs.set(3, sy.toFloat())
            if (!recordingInputs.matches(scene) || !node.hasDisplayList()) {
                node.setPosition(0, 0, w, h)
                val recording = node.beginRecording(w, h)
                try {
                    recording.drawColor(inputColor)
                    recording.translate(sx.toFloat(), sy.toFloat())
                    recording.drawRenderNode(scene)
                } finally { node.endRecording() }
                recordingInputs.commit(scene)
            }
            val save = canvas.save()
            canvas.clipPath(path)
            canvas.translate(-pad.toFloat(), -pad.toFloat())
            canvas.drawRenderNode(node)
            canvas.restoreToCount(save)
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = tint
            canvas.drawPath(path, paint)
            if (config.outlineEnabled) glassEdge.draw(canvas, path, dp, dark, highlightScale * config.darkBarHighlightStrength)
        }
        fun excludeInterior(canvas: Canvas, rootPosition: IntArray) {
            if (!owner.isShown || path.isEmpty) return
            owner.getLocationInWindow(ownerPosition)
            shadowClip.set(path)
            shadowClip.offset((ownerPosition[0] - rootPosition[0]).toFloat(),
                (ownerPosition[1] - rootPosition[1]).toFloat())
            canvas.clipOutPath(shadowClip)
        }
        fun drawShadow(canvas: Canvas, rootPosition: IntArray) {
            if (!owner.isShown || path.isEmpty || !canvas.isHardwareAccelerated) return
            val dp = owner.resources.displayMetrics.density
            val pad = kotlin.math.ceil(48f * dp).toInt()
            val w = owner.width + pad * 2
            val h = owner.height + pad * 2
            if (shadowNode.width != w || shadowNode.height != h || !shadowNode.hasDisplayList()) {
                shadowNode.setPosition(0, 0, w, h)
                shadowNode.setRenderEffect(RenderEffect.createBlurEffect(8f * dp, 8f * dp, Shader.TileMode.DECAL))
                val recording = shadowNode.beginRecording(w, h)
                try {
                    recording.translate(pad.toFloat(), pad.toFloat())
                    shadow.color = Color.argb(88, 0, 0, 0)
                    recording.drawPath(path, shadow)
                } finally { shadowNode.endRecording() }
            }
            owner.getLocationInWindow(ownerPosition)
            val save = canvas.save()
            canvas.translate((ownerPosition[0] - rootPosition[0]).toFloat(),
                (ownerPosition[1] - rootPosition[1]).toFloat())
            PostureGlass.shadow(canvas, owner, rect, pad.toFloat()) {
                val nodeSave = canvas.save()
                canvas.translate(-pad.toFloat(), -pad.toFloat())
                canvas.drawRenderNode(shadowNode)
                canvas.restoreToCount(nodeSave)
            }
            canvas.restoreToCount(save)
        }
        fun release() {
            releaseButtons()
            PostureGlass.track(owner, false)
            if (owner.background === this) owner.background = original
            node.discardDisplayList()
            shadowNode.discardDisplayList()
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    companion object {
        fun commentLayout(host: View): ViewGroup? {
            val id = host.resources.getIdentifier("commentLayout", "id", host.context.packageName)
            return if (id != 0) host.findViewById<View>(id) as? ViewGroup else null
        }

        fun commentPlate(layout: ViewGroup, width: Int): View? =
            layout.children().singleOrNull { it is LinearLayout && it.isShown && it.isClickable &&
                it.childCount == 0 && it.width > width * .6f && it.height > 0 }

        private fun fullscreenPair(branch: View): Pair<View, View>? {
            val group = (branch as? ViewGroup)?.children()?.filterIsInstance<android.widget.RelativeLayout>()
                ?.singleOrNull() ?: return null
            val icon = group.children().singleOrNull {
                it is ImageView && it.javaClass.name == "com.airbnb.lottie.LottieAnimationView" &&
                    it.isShown && it.isClickable && it.width > 0 && kotlin.math.abs(it.width - it.height) <= 2
            } ?: return null
            val plate = group.children().singleOrNull {
                it.javaClass == View::class.java && it.isShown && !it.isClickable &&
                    it.left == icon.left && it.top == icon.top && it.right == icon.right && it.bottom == icon.bottom
            } ?: return null
            return plate to icon
        }

        private fun ViewGroup.children(): List<View> = List(childCount, ::getChildAt)

        fun needsVideoPixels() = latestConfig.enabled && !latestConfig.solidBarEnabled
        @Volatile private var latestConfig = GlassConfig()
        private val reading = java.util.concurrent.atomic.AtomicBoolean(false)
        private var readAt = 0L
        private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
            Thread(task, "LiquidTab-XhsVideoConfig").apply { isDaemon = true }
        }
        private fun refreshConfig(root: View, now: Long) {
            if (now - readAt < 600L || !reading.compareAndSet(false, true)) return
            readAt = now
            val context = root.context.applicationContext
            worker.execute {
                try {
                    val updated = HookConfigReader.read(context, "com.xingin.xhs").normalized()
                    if (latestConfig != updated) latestConfig = updated
                }
                finally { reading.set(false) }
            }
        }
    }
}
