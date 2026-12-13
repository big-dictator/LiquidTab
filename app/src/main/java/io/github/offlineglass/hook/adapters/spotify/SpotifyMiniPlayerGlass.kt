package io.github.offlineglass.hook.adapters.spotify

import io.github.offlineglass.hook.isWindowClipBoundary
import io.github.offlineglass.rendering.setFloatUniformExact

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.setBottomBarSquircle
import io.github.offlineglass.rendering.KYANT_LENS_SHADER
import io.github.offlineglass.rendering.NativeBackdropBlur
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** Skin the native MotionLayout background; retain every native player control. */
internal class SpotifyMiniPlayerGlass {
    companion object {
        private val owned = java.util.WeakHashMap<View, Drawable>()
        private val hiddenProgress = java.util.WeakHashMap<View, Float>()
        private val dockWidths = java.util.WeakHashMap<View, Int>()
        private var guardInstalled = false
        private fun guard() {
            if (guardInstalled) return
            XposedBridge.hookAllMethods(View::class.java, "setBackgroundDrawable", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val replacement = owned[param.thisObject] ?: return
                    param.args[0] = replacement
                }
            })
            XposedBridge.hookAllMethods(View::class.java, "setAlpha", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (hiddenProgress.containsKey(param.thisObject)) param.args[0] = 0f
                }
            })
            XposedBridge.hookAllMethods(ViewGroup::class.java, "dispatchTouchEvent", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val width = dockWidths[param.thisObject] ?: return
                    val event = param.args.firstOrNull() as? android.view.MotionEvent ?: return
                    if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN && event.x >= width) {
                        param.result = false
                    }
                }
            })
            guardInstalled = true
        }
    }
    private var player = WeakReference<View>(null)
    private var original: Drawable? = null
    private var material: PlayerMaterial? = null
    private var progress = WeakReference<View>(null)
    private var geometryShell = WeakReference<ViewGroup>(null)
    private var originalMargins: IntArray? = null
    private var originalTranslationY = 0f
    private var originalTranslationX = 0f
    private var dockWidth = 0
    private var dockArtworkHeight = 0
    private val dockClip = Rect()
    private var playerClipBeforeDock: Rect? = null
    private data class DockChild(
        val view: View,
        val isCaption: Boolean = false,
        val x: Float = view.translationX,
        val clip: Rect? = view.clipBounds,
        val alpha: Float = view.alpha,
        val accessibility: Int = view.importantForAccessibility,
    )
    private var dockControls: List<DockChild>? = null
    private var dockPlayback: View? = null
    private var hasDockGeometry = false
    private var dockProgress = 0f
    private val clipping = java.util.WeakHashMap<ViewGroup, Triple<Boolean, Boolean, Boolean>>()
    private var originalHeight: Int? = null
    private var compactHeight = 0
    var expandedHeight = 0
        private set
    private var originalMinimumHeight = 0
    private data class CoverState(val outline: ViewOutlineProvider?, val clipped: Boolean,
        val x: Float, val y: Float)
    private val covers = java.util.WeakHashMap<View, CoverState>()
    private val circularCoverOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val side = minOf(view.width, view.height)
            val left = (view.width - side) / 2
            val top = (view.height - side) / 2
            outline.setOval(left, top, left + side, top + side)
        }
    }
    private val buttonScales = java.util.WeakHashMap<View, Pair<Float, Float>>()
    private val resourceIds = HashMap<String, Int>()
    private fun resourceId(view: View, name: String): Int = resourceIds.getOrPut(name) {
        view.resources.getIdentifier(name, "id", "com.spotify.music")
    }
    private val buttonNames = arrayOf("connect_destination_button", "skippable_ad_view_stub", "add_to_button", "play_pause_button")
    private val coverSizes = java.util.WeakHashMap<View, Long>()
    private val hostLocation = IntArray(2)
    private val playerLocation = IntArray(2)
    private val shellLocation = IntArray(2)
    private val parentLocation = IntArray(2)
    private val coverLocation = IntArray(2)
    private val rootLocation = IntArray(2)

    private fun compactNativeLayout(candidate: View, config: GlassConfig, barHeight: Int) {
        if (barHeight <= 0) return
        val params = candidate.layoutParams ?: return
        if (originalHeight == null) {
            val nativeHeight = if (params.height > 0) params.height else candidate.height
            if (nativeHeight <= 0) return
            originalHeight = params.height
            originalMinimumHeight = candidate.minimumHeight
        }
        expandedHeight = (barHeight * 0.8f).roundToInt().coerceAtLeast(1)
        compactHeight = if (dockWidth > 0) SpotifyPlayerDock.compactRowHeightPx(candidate.resources.displayMetrics.density)
            else expandedHeight
        if (candidate.minimumHeight != 0) candidate.minimumHeight = 0
        if (params.height != compactHeight) {
            params.height = compactHeight
            candidate.layoutParams = params
        }
        // Native cover and carousel are constrained to both parent edges, so they
        // reflow without scaling text. Fit fixed buttons uniformly only when
        // the configured bar height leaves less room than their native size.
        for (name in buttonNames) {
            val id = resourceId(candidate, name)
            candidate.findViewById<View>(id)?.let { button ->
                val old = buttonScales.getOrPut(button) { button.scaleX to button.scaleY }
                val fit = if (button.height > 0) minOf(1f, compactHeight.toFloat() / button.height) else 1f
                if (button.scaleX != old.first * fit) button.scaleX = old.first * fit
                if (button.scaleY != old.second * fit) button.scaleY = old.second * fit
            }
        }
        val coverId = resourceId(candidate, "cover_image")
        candidate.findViewById<View>(coverId)?.let { cover ->
            covers.getOrPut(cover) { CoverState(cover.outlineProvider, cover.clipToOutline,
                cover.translationX, cover.translationY) }
            if (cover.outlineProvider !== circularCoverOutline) cover.outlineProvider = circularCoverOutline
            if (!cover.clipToOutline) cover.clipToOutline = true
            val size = (cover.width.toLong() shl 32) or cover.height.toLong()
            if (coverSizes[cover] != size) {
                coverSizes[cover] = size
                cover.invalidateOutline()
            }
            if (cover.width > 0 && cover.height > 0 && candidate.height == compactHeight) {
                candidate.getLocationInWindow(playerLocation)
                cover.getLocationInWindow(coverLocation)
                val centerX = candidate.height * config.cornerRadiusPercent / 100f
                val wantedX = centerX - (coverLocation[0] - playerLocation[0] -
                    cover.translationX + cover.width / 2f)
                val wantedY = candidate.height / 2f - (coverLocation[1] - playerLocation[1] -
                    cover.translationY + cover.height / 2f)
                // Window locations round to pixels; avoid chasing half-pixel noise.
                if (kotlin.math.abs(wantedX - cover.translationX) > 0.5f) cover.translationX = wantedX
                if (kotlin.math.abs(wantedY - cover.translationY) > 0.5f) cover.translationY = wantedY
            }
        }
    }

    private fun alignGeometry(host: io.github.offlineglass.hook.GlassHostLayout, candidate: View,
        dock: SpotifyPlayerDock?) {
        hasDockGeometry = false
        val id = resourceId(host, "now_playing_view_container")
        val shell = geometryShell.get()?.takeIf { it.isAttachedToWindow && it.rootView === host.rootView && it.id == id }
            ?: host.rootView.findViewById<ViewGroup>(id) ?: return
        val params = shell.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (geometryShell.get() != null && geometryShell.get() !== shell) restoreShellGeometry()
        if (originalMargins == null) {
            geometryShell = WeakReference(shell)
            originalMargins = intArrayOf(params.leftMargin, params.rightMargin, params.marginStart, params.marginEnd)
            originalTranslationY = shell.translationY
            originalTranslationX = shell.translationX
        }
        if (host.width <= 0 || candidate.width <= 0) return
        host.getLocationInWindow(hostLocation)
        candidate.getLocationInWindow(playerLocation)
        shell.getLocationInWindow(shellLocation)
        val parent = shell.parent as? View ?: return
        parent.getLocationInWindow(parentLocation)
        // Preserve the native Compose-to-MotionLayout inset instead of stacking
        // a second horizontal margin around it.
        val insetLeft = playerLocation[0] - shellLocation[0]
        val insetRight = shell.width - insetLeft - candidate.width
        // Keep the approved five-tab width even when individual navigation tabs
        // are disabled. Player width is independent of the visible tab count.
        val root = host.rootView
        root.getLocationInWindow(rootLocation)
        val density = root.resources.displayMetrics.density
        val baseline = io.github.offlineglass.hook.glassHostWidthPx(root, 5, host.config, density)
        val fixedWidth = io.github.offlineglass.hook.fullBottomBarAdjustedWidthPx(
            baseline, root.width, density, host.config.fullBarSideMarginPercent,
        )
        val fixedLeft = rootLocation[0] + (root.width - fixedWidth) / 2
        val left = (fixedLeft - parentLocation[0] - insetLeft).coerceAtLeast(0)
        val right = (parent.width - (fixedLeft - parentLocation[0] + fixedWidth) - insetRight).coerceAtLeast(0)
        if (params.leftMargin != left || params.rightMargin != right) {
            params.leftMargin = left
            params.rightMargin = right
            params.marginStart = left
            params.marginEnd = right
            shell.layoutParams = params
        }
        val gap = io.github.offlineglass.hook.globalGlassBottomGapPx(host) / 2f
        val nativeBottom = playerLocation[1] + candidate.height - shell.translationY
        val expandedY = hostLocation[1] - gap - nativeBottom
        val playback = if (dock == null) null else candidate.findViewById<View>(resourceId(candidate, "play_pause_button"))
            ?.takeIf { it.parent === candidate && it.width > 0 && candidate is ViewGroup }
        hasDockGeometry = playback != null && candidate.width == fixedWidth &&
            candidate.isShown && candidate.alpha > 0.001f
        val layout = if (hasDockGeometry && dock != null && dock.progress > 0f)
            host.animatedNavigationLayout()?.takeIf { it.collapseProgress > 0f } else null
        var wanted = expandedY
        var wantedX = originalTranslationX
        if (layout != null && dock != null && playback != null) {
            val p = dock.progress
            val dockX = hostLocation[0] + dock.playerLeft
            // Narrow the player before it drops into the space between the controls.
            val widthFraction = (p / .72f).coerceAtMost(1f)
            val liftFraction = ((p - .72f) / .28f).coerceIn(0f, 1f)
            val targetWidth = (dock.playerRight - dock.playerLeft).roundToInt()
            val shownWidth = SpotifyPlayerDock.mix(fixedWidth.toFloat(), targetWidth.toFloat(), widthFraction)
                .roundToInt().coerceIn(1, candidate.width)
            wantedX += (dockX - fixedLeft) * widthFraction
            val dockBottom = hostLocation[1] + layout.mainCenterY(host.height.toFloat()) + candidate.height / 2f
            wanted = SpotifyPlayerDock.mix(expandedY, dockBottom - nativeBottom, liftFraction)
            updateDockArtwork(candidate, playback, shownWidth, p)
        } else clearDockArtwork(candidate)
        if (kotlin.math.abs(shell.translationX - wantedX) > 0.5f) shell.translationX = wantedX
        if (kotlin.math.abs(shell.translationY - wanted) > 0.5f) shell.translationY = wanted
        var ancestor: View? = candidate
        while (ancestor != null && !ancestor.isWindowClipBoundary()) {
            if (ancestor is ViewGroup) {
                val group = ancestor
                clipping.getOrPut(group) { Triple(group.clipChildren, group.clipToPadding, group.clipToOutline) }
                if (group.clipChildren) group.clipChildren = false
                if (group.clipToPadding) group.clipToPadding = false
                if (group.clipToOutline) group.clipToOutline = false
            }
            ancestor = ancestor.parent as? View
        }
    }

    fun canDock() = hasDockGeometry

    fun refreshDockGeometry(host: io.github.offlineglass.hook.GlassHostLayout, dock: SpotifyPlayerDock) {
        if (dockWidth == 0 && dock.progress == 0f) return
        player.get()?.takeIf { it.isAttachedToWindow }?.let { alignGeometry(host, it, dock) }
    }

    private fun updateDockArtwork(candidate: View, playback: View, width: Int, progress: Float) {
        if (dockPlayback !== playback) {
            clearDockArtwork(candidate)
            playerClipBeforeDock = candidate.clipBounds
            dockPlayback = playback
            dockControls = buildList {
                add(DockChild(playback))
                for (name in arrayOf("tracks_carousel_view", "device_name_label")) {
                    candidate.findViewById<View>(resourceId(candidate, name))
                        ?.takeIf { it.parent === candidate }?.let { add(DockChild(it, isCaption = true)) }
                }
                for (name in buttonNames) {
                    candidate.findViewById<View>(resourceId(candidate, name))
                        ?.takeIf { it !== playback && it.parent === candidate }?.let { add(DockChild(it)) }
                }
            }
        }
        val controlsProgress = progress.coerceAtMost(.25f)
        if (dockWidth == width && dockArtworkHeight == candidate.height && dockProgress == controlsProgress) return
        dockProgress = controlsProgress
        if (dockWidth != width || dockArtworkHeight != candidate.height) {
            dockWidth = width
            dockArtworkHeight = candidate.height
            dockWidths[candidate] = width
            dockClip.set(0, 0, width, candidate.height)
            candidate.clipBounds = dockClip
            material?.setDockWidth(width)
        }
        val shift = width - candidate.width
        for (child in dockControls.orEmpty()) {
            val view = child.view
            when {
                view === playback -> view.translationX = child.x + shift
                child.isCaption -> {
                    val end = (playback.left + shift - view.left - 4f * candidate.resources.displayMetrics.density)
                        .roundToInt().coerceIn(0, view.width)
                    dockClip.set(0, 0, end, view.height)
                    view.clipBounds = dockClip
                }
                else -> {
                    view.alpha = child.alpha * (1f - controlsProgress * 4f)
                    val hidden = controlsProgress >= .25f
                    view.translationX = if (hidden) child.x + candidate.width else child.x
                    view.importantForAccessibility = if (hidden) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        else child.accessibility
                }
            }
        }
    }

    private fun clearDockArtwork(candidate: View) {
        if (dockPlayback == null) return
        dockWidths.remove(candidate)
        candidate.clipBounds = playerClipBeforeDock
        for (child in dockControls.orEmpty()) {
            child.view.translationX = child.x
            child.view.clipBounds = child.clip
            child.view.alpha = child.alpha
            child.view.importantForAccessibility = child.accessibility
        }
        dockControls = null
        dockPlayback = null
        playerClipBeforeDock = null
        dockWidth = 0
        dockArtworkHeight = 0
        dockProgress = 0f
        material?.setDockWidth(0)
    }

    fun update(host: io.github.offlineglass.hook.GlassHostLayout, scene: View?, dock: SpotifyPlayerDock?): View? {
        val root = host.rootView
        val id = resourceId(root, "now_playing_bar_layout")
        val candidate = player.get()?.takeIf { it.isAttachedToWindow && it.rootView === root }
            ?: if (id != 0) root.findViewById<View>(id) else null
        val config = host.config
        val enabled = config.enabled && scene != null &&
            root.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (!enabled || candidate !== player.get()) restore()
        if (!enabled || candidate == null) return candidate
        if (material == null) {
            guard()
            original = candidate.background
            val skin = PlayerMaterial(candidate, host)
            val nativeFilter = original?.colorFilter
            nativeFilter?.let { filter ->
                // getColor is present at runtime but omitted from SDK stubs.
                runCatching { filter.javaClass.getMethod("getColor").invoke(filter) as Int }
                    .getOrNull()?.let { skin.setTint(it) }
            }
            material = skin
            player = WeakReference(candidate)
            owned[candidate] = skin
            candidate.background = skin
        }
        // Player height, like its horizontal margins, is independent of how
        // many navigation entries are visible. Keep the approved five-tab
        // reference while still following the manager's height setting.
        val standardBarHeight = io.github.offlineglass.hook.glassHostHeightPx(
            host.resources.displayMetrics.density, config, "com.spotify.music", 5)
        alignGeometry(host, candidate, dock)
        compactNativeLayout(candidate, config, standardBarHeight)
        val progressBar = candidate.findViewById<android.widget.ProgressBar>(resourceId(candidate, "progress_bar"))
        val previousProgress = progress.get()
        if (previousProgress !== progressBar) {
            previousProgress?.let { view -> hiddenProgress.remove(view)?.let { view.alpha = it } }
            progress = WeakReference(progressBar)
        }
        progressBar?.let { bar ->
            if (!hiddenProgress.containsKey(bar)) hiddenProgress[bar] = bar.alpha
            if (bar.alpha != 0f) bar.alpha = 0f
        }
        material?.bindProgress(progressBar,
            candidate.findViewById(resourceId(candidate, "cover_image")), config.spotifyProgressFill)
        SpotifyPlaybackHooks.bind(candidate,progressBar)
        material?.update(scene, config)
        return candidate
    }
    fun restore() {
        hasDockGeometry = false
        player.get()?.let { view ->
            clearDockArtwork(view)
            SpotifyPlaybackHooks.unbind(view)
            originalHeight?.let { height ->
                view.layoutParams?.let { params -> params.height = height; view.layoutParams = params }
                view.minimumHeight = originalMinimumHeight
            }
        }
        originalHeight = null
        compactHeight = 0
        expandedHeight = 0
        covers.forEach { (view, old) ->
            view.outlineProvider = old.outline; view.clipToOutline = old.clipped
            view.translationX = old.x; view.translationY = old.y
        }
        covers.clear()
        coverSizes.clear()
        buttonScales.forEach { (view, old) -> view.scaleX = old.first; view.scaleY = old.second }
        buttonScales.clear()
        progress.get()?.let { bar ->
            val oldAlpha = hiddenProgress.remove(bar)
            if (oldAlpha != null) bar.alpha = oldAlpha
        }
        progress.clear()
        restoreShellGeometry()
        player.get()?.let { view ->
            owned.remove(view)
            if (view.background === material) view.background = original
        }
        material?.release()
        player.clear()
        original = null
        material = null
    }

    private fun restoreShellGeometry() {
        geometryShell.get()?.let { shell ->
            val margins = originalMargins
            val params = shell.layoutParams as? ViewGroup.MarginLayoutParams
            if (margins != null && params != null) {
                params.leftMargin = margins[0]; params.rightMargin = margins[1]
                params.marginStart = margins[2]; params.marginEnd = margins[3]
                shell.layoutParams = params
            }
            shell.translationX = originalTranslationX
            shell.translationY = originalTranslationY
        }
        clipping.forEach { (view, old) ->
            view.clipChildren = old.first; view.clipToPadding = old.second; view.clipToOutline = old.third
        }
        clipping.clear()
        geometryShell.clear()
        originalMargins = null
    }

    private class PlayerMaterial(player: View, host: io.github.offlineglass.hook.GlassHostLayout) : Drawable() {
        private val host = WeakReference(host)
        private val target = WeakReference(player)
        private val progressFill = SpotifyProgressFill(target)
        private var scene = WeakReference<View>(null)
        private var config = GlassConfig()
        private val node = RenderNode("SpotifyMiniPlayerBackdrop")
        private val shader = io.github.offlineglass.rendering.PostureGlass.shader(
            io.github.offlineglass.rendering.FlowingLiquid.kyantLensSource(KYANT_LENS_SHADER))
        private val nodeField = View::class.java.getDeclaredField("mRenderNode").apply { isAccessible = true }
        private val path = Path()
        private val rect = RectF()
        private val surfacePaint=Paint(Paint.ANTI_ALIAS_FLAG)
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.TRANSPARENT
        }
        private val sourceLocation = IntArray(2)
        private val targetLocation = IntArray(2)
        private val sourceTransform = Matrix()
        private val targetTransform = Matrix()
        private val recordedTransform = Matrix()
        private var recordedSource: RenderNode? = null
        private var recordedWidth = 0
        private var recordedHeight = 0
        private var recordedPad = 0
        private var sourceReady = false
        private var effectKey = ""
        private var appliedFlowX = Float.NaN
        private var appliedFlowY = Float.NaN
        private var motionWasActive = false
        private var cachedBlurKey = Float.NaN
        private var cachedBlurEffect: RenderEffect? = null
        private var pathKey = ""
        private var glowDensity = Float.NaN
        private var glowOpacity = -1
        private var opacity = 255
        private val glass = io.github.offlineglass.hook.glasmio.GlasmioPlayer { canvas ->
            canvas.drawColor(0xFF121212.toInt())
            val source = scene.get()
            val player = target.get()
            val input = source?.let { nodeField.get(it) as? RenderNode }
            if (source != null && player != null && input?.hasDisplayList() == true) {
                canvas.concat(updateTransform(source, player))
                io.github.offlineglass.hook.glasmio.SurfaceSafeScene.run {
                    draw(canvas, source, input, paths(source))
                }
            }
        }
        private var dockWidth = 0
        fun setDockWidth(width: Int) {
            if (dockWidth == width) return
            dockWidth = width
            invalidateSelf()
        }
        fun update(view: View, options: GlassConfig) {
            val changed = scene.get() !== view || config != options
            if (scene.get() !== view) scene = WeakReference(view)
            config = options
            val player = target.get() ?: return
            if (changed) invalidateSelf()
            if (glass.update(player, view, options, host.get()?.isDarkGlass() ?: true, dockWidth)) return
            if (options.solidBarEnabled || !player.isShown || !player.hasWindowFocus()) return
            val sourceNode = nodeField.get(view) as? RenderNode
            val ready = view.isShown && sourceNode?.hasDisplayList() == true
            if (ready != sourceReady) {
                sourceReady = ready
                invalidateSelf()
            }
            if (ready && (recordedSource !== sourceNode || updateTransform(view, player) != recordedTransform))
                invalidateSelf()
        }
        private fun updateTransform(source: View, player: View): Matrix {
            val parent = source.parent as? View ?: source
            if (!SpotifyBackdropSampling.transform(parent, player, sourceTransform, targetTransform)) {
                parent.getLocationInWindow(sourceLocation)
                player.getLocationInWindow(targetLocation)
                sourceTransform.setTranslate((sourceLocation[0]-targetLocation[0]).toFloat(),
                    (sourceLocation[1]-targetLocation[1]).toFloat())
            }
            return sourceTransform
        }
        fun bindProgress(bar: android.widget.ProgressBar?, cover: android.widget.ImageView?, enabled: Boolean) {
            progressFill.bind(bar, cover, enabled)
        }
        fun release() { glass.release(); progressFill.release(); scene.clear(); recordedSource=null; node.discardDisplayList() }
        override fun draw(canvas: Canvas) {
            val player = target.get() ?: return
            if (bounds.isEmpty) return
            val density = player.resources.displayMetrics.density
            val w = if (dockWidth > 0) minOf(bounds.width(), dockWidth) else bounds.width()
            val h = bounds.height()
            val blur = config.blurRadius * density
            val pad = NativeBackdropBlur.padding(blur, 24f * density * config.refractionPaddingScale).toInt()
            val radius = h * config.cornerRadiusPercent / 100f
            rect.set(bounds)
            rect.right = rect.left + w
            val newPathKey = "$rect:$radius:${config.cornerSmoothing}"
            if (pathKey != newPathKey) {
                path.setBottomBarSquircle(rect, radius, config.cornerSmoothing)
                pathKey = newPathKey
            }
            if (glass.paint(canvas)) {
                progressFill.draw(canvas, rect, path, opacity, density)
                return
            }
            if (config.solidBarEnabled) {
                if (node.hasDisplayList()) node.discardDisplayList()
                recordedSource=null
                io.github.offlineglass.rendering.PostureGlass.track(player, false)
                io.github.offlineglass.rendering.FlatGlassSurface.draw(canvas, path, surfacePaint,
                    config.surfaceTintColor(true), true, density, config.outlineEnabled, opacity)
                progressFill.draw(canvas, rect, path, opacity, density)
                return
            }
            val source = scene.get() ?: return
            if (!canvas.isHardwareAccelerated || !source.isShown) return
            val sourceNode = nodeField.get(source) as? RenderNode ?: return
            if (!sourceNode.hasDisplayList()) return
            // Match Spotify's navigation glow: a broad, faint, zero-offset shadow.
            if (glowDensity != density || glowOpacity != opacity) {
                glowPaint.setShadowLayer(18f * density, 0f, 0f,
                    Color.argb(14 * opacity / 255, 220, 235, 255))
                glowDensity = density
                glowOpacity = opacity
            }
            val glowSave = canvas.save()
            canvas.clipOutPath(path)
            if (config.postureEffectsEnabled && config.liquidGlassEnabled && !config.solidBarEnabled)
                io.github.offlineglass.rendering.PostureGlass.shadow(canvas, player, rect) {
                    canvas.drawPath(path, glowPaint)
                } else canvas.drawPath(path, glowPaint)
            canvas.restoreToCount(glowSave)
            // View RenderNodes are positioned in their parent's coordinates.
            val transform = updateTransform(source,player)
            if (!node.hasDisplayList() || recordedSource !== sourceNode || recordedWidth != w ||
                recordedHeight != h || recordedPad != pad || recordedTransform != transform) {
                val recording = node.beginRecording(w + pad * 2, h + pad * 2)
                try {
                    recording.drawColor(0xFF121212.toInt())
                    recording.translate(pad.toFloat(),pad.toFloat())
                    recording.concat(transform)
                    recording.drawRenderNode(sourceNode)
                } finally { node.endRecording() }
                node.setPosition(0,0,w + pad * 2,h + pad * 2)
                recordedSource=sourceNode;recordedWidth=w;recordedHeight=h;recordedPad=pad
                recordedTransform.set(transform)
            }
            val flowEnabled = config.postureEffectsEnabled && config.liquidGlassEnabled && !config.solidBarEnabled
            io.github.offlineglass.rendering.PostureGlass.track(player, flowEnabled)
            io.github.offlineglass.rendering.LiquidMotion.configure(player,
                config.flowHorizontalStrength, config.flowVerticalStrength)
            val motion = io.github.offlineglass.rendering.LiquidMotion.sample(player, config.liquidViscosity, flowEnabled)
            val pose = motion.pose
            val motionChanged = motion.active || motionWasActive
            motionWasActive = motion.active
            val key = "$w:$h:$pad:$radius:$blur:${config.liquidGlassEnabled}:$flowEnabled:${config.refractionStrength}"
            val poseChanged = (kotlin.math.abs(pose[0] - appliedFlowX) > 0.0005f ||
                kotlin.math.abs(pose[1] - appliedFlowY) > 0.0005f)
            if (key != effectKey || poseChanged || motionChanged) {
                if (cachedBlurKey != blur) {
                    cachedBlurEffect = if (blur > 0f || config.liquidGlassEnabled) SpotifyBackdropSampling.effect(blur) else null
                    cachedBlurKey = blur
                }
                var effect = cachedBlurEffect.takeIf { blur > 0f || config.liquidGlassEnabled }
                if (config.liquidGlassEnabled) {
                    // Keep source artwork fixed; only the shader's sample field flows.
                    shader.setFloatUniform("postureTilt", 0f, 0f)
                    shader.setFloatUniform("flowTilt", pose[0], pose[1])
                    shader.setFloatUniform("flowRipple", motion.rippleAmplitude, motion.rippleAge,
                        motion.rippleX, motion.rippleY)
                    shader.setFloatUniform("flowRebound", motion.reboundX, motion.reboundY)
                    shader.setFloatUniformExact("flowMotionEnabled", 1f)
                    shader.setFloatUniform("fullSurfaceWeight", if (flowEnabled) 1f else 0f)
                    shader.setFloatUniform("size", w.toFloat(), h.toFloat())
                    shader.setFloatUniform("offset", -pad.toFloat(), -pad.toFloat())
                    shader.setFloatUniform("safeSampleBounds", pad + 0.5f, pad + 0.5f,
                        pad + w - 0.5f, pad + h - 0.5f)
                    shader.setFloatUniform("cornerRadii", radius, radius, radius, radius)
                    // Compact (<5-tab) bars also reduce the player's height.
                    // Keep opposite refraction bands away from the centre:
                    // its signed-distance normal flips there and would sample
                    // two different scene rows, producing a horizontal seam.
                    shader.setFloatUniform("refractionHeight", minOf(24f * density, h * 0.45f))
                    shader.setFloatUniform("refractionAmount", -24f * density * config.refractionScale)
                    shader.setFloatUniform("depthEffect", 0f)
                    val lensEffect = RenderEffect.createRuntimeShaderEffect(shader, "content")
                    effect = effect?.let { RenderEffect.createChainEffect(lensEffect, it) } ?: lensEffect
                }
                node.setRenderEffect(effect)
                effectKey = key
                appliedFlowX = pose[0]
                appliedFlowY = pose[1]
            }
            val saved = if (opacity == 255) canvas.save() else canvas.saveLayerAlpha(rect, opacity)
            canvas.clipPath(path)
            canvas.clipRect(rect)
            canvas.translate(bounds.left - pad.toFloat(), bounds.top - pad.toFloat())
            canvas.drawRenderNode(node)
            canvas.restoreToCount(saved)
            val tint=config.surfaceTintColor(true)
            surfacePaint.color=tint
            val faceAlpha = if (config.shortVideoBarCustom) 255f * config.shortVideoBarOpacity else Color.alpha(tint) * config.spotifyBarOpacity
            surfacePaint.alpha=(faceAlpha*opacity/255f).roundToInt().coerceIn(0,255)
            canvas.drawPath(path,surfacePaint)
            progressFill.draw(canvas, rect, path, opacity, density)
            val highlightSave = if (opacity == 255) canvas.save() else canvas.saveLayerAlpha(rect, opacity)
            if (config.outlineEnabled) host.get()?.drawAccessoryPanelHighlight(canvas, rect, radius, path)
            canvas.restoreToCount(highlightSave)
        }
        override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0, 255); invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) = Unit
        override fun setTint(tintColor: Int) {
            target.get()?.let { SpotifyPlaybackHooks.tint(it,tintColor) }
            progressFill.setThemeColor(tintColor)
        }
        override fun setTintList(tint: android.content.res.ColorStateList?) {
            tint?.let { setTint(it.getColorForState(state, it.defaultColor)) }
        }
        @Deprecated("Drawable opacity")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
