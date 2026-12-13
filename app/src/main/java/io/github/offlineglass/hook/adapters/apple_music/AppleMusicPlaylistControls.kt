package io.github.offlineglass.hook.adapters.apple_music

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.SpringFloat
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.setBottomBarSquircle
import io.github.offlineglass.rendering.GlassEdgeHighlight
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** The playlist header lives in a recycled View row, outside the Compose toolbar. */
internal class AppleMusicPlaylistControls(private val bottom: GlassHostLayout, private val pageTint: () -> Float) {
    private val playlistRoot = id("playlist_fragment_root")
    private val toolbarContainer = id("floating_app_bar_container")
    private val trackList = id("recycler_view")
    private val blurTargetId = id("blur_target")
    private val rowIds = setOf(id("playback_buttons"), id("playback_buttons_uber")).filter { it != 0 }
    private val shuffleId = id("button_shuffle")
    private val playId = id("button_play")
    private val libraryId = id("button_action")
    private val labelId = id("button_label")
    private var page: View? = null
    private var list: ViewGroup? = null
    private var backdrop: View? = null
    private val backdropLocation = IntArray(2)
    private var leadingChild: View? = null
    private var childCount = -1
    private var row: Row? = null

    fun toolbar(page: View): View? =
        page.takeIf { playlistRoot != 0 && it.id == playlistRoot && toolbarContainer != 0 }
            ?.findViewById<View>(toolbarContainer)?.takeIf { it.parent === page }

    fun update(candidate: View?) {
        val visiblePage = candidate?.takeIf { playlistRoot != 0 && it.isAttachedToWindow && it.isShown && it.id == playlistRoot }
        if (page !== visiblePage) {
            row?.close()
            row = null
            page = visiblePage
            list = if (trackList == 0) null else visiblePage?.findViewById<View>(trackList) as? ViewGroup
            val target = if (blurTargetId == 0) null else visiblePage?.findViewById<View>(blurTargetId)
            backdrop = target?.takeIf { it.parent === visiblePage &&
                it.javaClass.name == "eightbitlab.com.blurview.BlurTarget" &&
                generateSequence<View>(list) { node -> node.parent as? View }.any { node -> node === it }
            }
            leadingChild = null
            childCount = -1
        }
        val recycler = list ?: return
        val first = recycler.getChildAt(0)
        if (leadingChild !== first || childCount != recycler.childCount || row?.view?.isAttachedToWindow == false) {
            leadingChild = first
            childCount = recycler.childCount
            val match = findRow(recycler)
            if (match?.first !== row?.view) {
                row?.close()
                row = match?.let { (view, buttons) -> Row(view, buttons) }
                if (row != null) ArtistDiagnostics.log("playlist native playback row bound")
            }
        }
        row?.refresh()
    }

    val canSampleBackdrop get() = backdrop != null

    fun backdropSources(): List<AppleMusicArtistCompose.Source> {
        val scene = backdrop?.takeIf { it.isAttachedToWindow } ?: return emptyList()
        val node = bottom.retainedBackdropNodeForAdapter(scene) ?: return emptyList()
        scene.getLocationOnScreen(backdropLocation)
        return listOf(AppleMusicArtistCompose.Source(node, backdropLocation[0].toFloat(), backdropLocation[1].toFloat()))
    }

    private fun findRow(recycler: ViewGroup): Pair<LinearLayout, List<View>>? {
        if (rowIds.isEmpty() || shuffleId == 0 || playId == 0 || libraryId == 0 || labelId == 0) return null
        // The controller puts the header ahead of the tracks. Check only the leading attached items.
        var match: Pair<LinearLayout, List<View>>? = null
        for (i in 0 until minOf(recycler.childCount, 4)) {
            val header = recycler.getChildAt(i) as? ViewGroup ?: continue
            for (j in 0 until header.childCount) {
                val group = header.getChildAt(j) as? LinearLayout ?: continue
                if (group.id !in rowIds || group.orientation != LinearLayout.HORIZONTAL) continue
                val shuffle = group.findViewById<View>(shuffleId) as? FrameLayout ?: continue
                val play = group.findViewById<View>(playId) as? LinearLayout ?: continue
                val library = group.findViewById<View>(libraryId) as? FrameLayout ?: continue
                if (play.javaClass.name != "com.apple.android.music.common.views.KnockoutButton" ||
                    play.findViewById<View>(labelId) !is android.widget.TextView ||
                    shuffle.parent !== group || play.parent !== group || library.parent !== group) continue
                if (match != null) return null
                match = group to listOf(shuffle, play, library)
            }
        }
        return match
    }

    private fun id(name: String) = bottom.resources.getIdentifier(name, "id", targetSpec.packageName)

    private inner class Row(val view: LinearLayout, nativeButtons: List<View>) : Drawable() {
        private val buttons = nativeButtons.map { Button(it, it.id == playId) }
        private var dark = bottom.isDarkGlass()
        private var direction = Int.MIN_VALUE
        private var highlight = -1f
        private val density = view.resources.displayMetrics.density

        init {
            view.overlay.add(this)
            buttons.forEach { observeTouch(it) }
        }

        fun refresh() {
            var changed = false
            val dark = bottom.isDarkGlass()
            val direction = AppleMusicArtistOptics.lightDirection(view, bottom.config.postureEffectsEnabled)
            val highlight = if (bottom.config.outlineEnabled)
                GlassEdgeHighlight.panelLightAlpha(dark, albumHighlightStrength(bottom.config.darkBarHighlightStrength))
            else 0f
            if (this.dark != dark || this.direction != direction || this.highlight != highlight) {
                this.dark = dark
                this.direction = direction
                this.highlight = highlight
                buttons.forEach { it.rimDirty = true }
                changed = true
            }
            // Include space outside the row so the shadow is invalidated with the surface.
            val pad = (12f * density).toInt()
            if (bounds.right != view.width + pad || bounds.bottom != view.height + pad) {
                setBounds(-pad, -pad, view.width + pad, view.height + pad)
                changed = true
            }
            buttons.forEach { if (it.refreshShape()) changed = true }
            if (changed) invalidateSelf()
        }

        fun close() {
            view.overlay.remove(this)
            buttons.forEach(Button::close)
        }

        override fun draw(canvas: Canvas) {
            if (!canvas.isHardwareAccelerated || !view.isShown) return
            buttons.forEach { it.draw(canvas) }
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Android Drawable API")
        override fun getOpacity() = PixelFormat.TRANSLUCENT

        private inner class Button(override val target: View, private val play: Boolean) : TouchTarget {
            private val contour = Path()
            private val size = RectF()
            private val outline = object : ViewOutlineProvider() {
                override fun getOutline(view: View, result: Outline) {
                    if (!contour.isEmpty) result.setPath(contour)
                }
            }
            private var nativeOutline = target.outlineProvider
            private var nativeClip = target.clipToOutline
            private var nativeBackground: Drawable? = null
            private var observedBackground: Drawable? = null
            private var shapedBackground: Drawable? = null
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            private val ambient = AppleMusicAmbientPaint(density)
            private val shader by lazy { GlassEdgeHighlight.shader() }
            private val rim = RenderNode("Playlist button rim")
            var rimDirty = true
            private var pressure = 0f
            private var scale = 1f
            private var originalScaleX = target.scaleX
            private var originalScaleY = target.scaleY
            private val spring = lazy {
                SpringFloat(0f, 300f, .5f, .001f) { value, _ ->
                    pressure = value
                    scale = 1f + .08f * value.coerceIn(-.2f, 1.2f)
                    target.scaleX = originalScaleX * scale
                    target.scaleY = originalScaleY * scale
                    invalidateSelf()
                }
            }
            private val release = Runnable { if (spring.isInitialized()) spring.value.animateTo(0f) }

            private val glass = io.github.offlineglass.hook.glasmio.GlasmioControls()
            private val sample = RenderNode("Playlist button backdrop")
            private val position = IntArray(2)
            private var wrapped: LayerDrawable? = null
            private var glassMode = false
            private var lastTint = Float.NaN
            private val face = object : Drawable() {
                override fun draw(canvas: Canvas) {
                    if (!glassMode || !canvas.isHardwareAccelerated || size.isEmpty) return
                    val w = target.width
                    val h = target.height
                    if (w <= 0 || h <= 0) return
                    // The blur target contains this row. Replay only siblings below it,
                    // never the parent display list that contains this very button.
                    val parent = view.parent as? ViewGroup ?: return
                    target.getLocationOnScreen(position)
                    val x = position[0]
                    val y = position[1]
                    sample.setPosition(0, 0, w, h)
                    val c = sample.beginRecording()
                    try {
                        c.drawColor(appleMusicBackdropBase(view, if (dark) Color.BLACK else Color.WHITE))
                        for (i in 0 until parent.indexOfChild(view)) {
                            val child = parent.getChildAt(i)
                            if (!child.isShown || child.alpha <= 0f) continue
                            val node = bottom.retainedBackdropNodeForAdapter(child) ?: continue
                            child.getLocationOnScreen(position)
                            val save = c.save()
                            c.translate((position[0] - x - node.left).toFloat(), (position[1] - y - node.top).toFloat())
                            c.drawRenderNode(node)
                            c.restoreToCount(save)
                        }
                    } finally { sample.endRecording() }
                    val radius = if (play) AppleMusicArtistCorners.albumPlayRadius(h.toFloat()) else h / 2f
                    glass.draw(target, canvas, bottom.config, dark, sample, 0f, 0f, w, h,
                        signature = (x.toLong() shl 32) xor y.toLong(),
                        pageTint = pageTint(),
                        contour = io.github.offlineglass.ui.BottomBarSquircleShape(
                            androidx.compose.foundation.shape.CornerSize(radius), -1f))
                }
                override fun setAlpha(alpha: Int) = Unit
                override fun setColorFilter(colorFilter: ColorFilter?) = Unit
                @Deprecated("Android Drawable API")
                override fun getOpacity() = PixelFormat.TRANSLUCENT
            }

            fun refreshShape(): Boolean {
                val cfg = bottom.config
                val enabled = cfg.glassmioEnabled && cfg.liquidGlassEnabled && !cfg.solidBarEnabled && cfg.backdropCapture
                if (enabled != glassMode) {
                    if (shapedBackground != null && target.background === shapedBackground) target.background = nativeBackground
                    shapedBackground = null
                    wrapped = null
                    observedBackground = null
                    glassMode = enabled
                    if (!enabled) glass.release()
                }
                val background = target.background
                if (background !== shapedBackground && background !== observedBackground) {
                    observedBackground = background
                    nativeBackground = background
                    shapedBackground = background?.constantState?.newDrawable(target.resources, target.context.theme)
                        ?.mutate()?.takeIf(::shapeBackground)
                    shapedBackground?.let { replacement ->
                        replacement.colorFilter = background?.colorFilter
                        // The play label and glyph are cut out of its native fill. The circular
                        // actions have their own icons and only need the reconstructed rim.
                        if (!play) replacement.alpha = 0
                        if (glassMode) {
                            wrapped = LayerDrawable(arrayOf(face, replacement))
                            shapedBackground = wrapped
                            target.background = wrapped
                            lastTint = Float.NaN
                        } else target.background = replacement
                    }
                }
                if (shapedBackground == null || target.width <= 0 || target.height <= 0) return false
                if (glassMode && lastTint != pageTint()) {
                    lastTint = pageTint()
                    // KnockoutButton cuts its glyphs out of the action color.
                    // Only the glass backing follows the page fade.
                    if (play) wrapped?.getDrawable(1)?.alpha = 219
                    target.invalidate()
                }
                val width = target.width.toFloat()
                val height = target.height.toFloat()
                val resized = size.right != width || size.bottom != height
                if (resized) {
                    size.set(0f, 0f, width, height)
                    if (play) contour.setBottomBarSquircle(size, AppleMusicArtistCorners.albumPlayRadius(height), -1f)
                    else contour.apply { rewind(); addOval(size, Path.Direction.CW) }
                    rimDirty = true
                }
                if (target.outlineProvider !== outline) {
                    nativeOutline = target.outlineProvider
                    nativeClip = target.clipToOutline
                    target.outlineProvider = outline
                }
                if (!target.clipToOutline) target.clipToOutline = true
                if (resized) target.invalidateOutline()
                return resized
            }

            private fun shapeBackground(drawable: Drawable): Boolean = when (drawable) {
                is GradientDrawable -> {
                    if (play && drawable.shape == GradientDrawable.RECTANGLE) {
                        drawable.cornerRadii = null
                        drawable.cornerRadius = 0f
                        true
                    } else if (!play && drawable.shape == GradientDrawable.OVAL) {
                        drawable.setStroke(0, Color.TRANSPARENT)
                        true
                    } else false
                }
                is StateListDrawable -> drawable.stateCount > 0 &&
                    (0 until drawable.stateCount).all { drawable.getStateDrawable(it)?.let(::shapeBackground) == true }
                is LayerDrawable -> drawable.numberOfLayers > 0 &&
                    (0 until drawable.numberOfLayers).all { shapeBackground(drawable.getDrawable(it)) }
                else -> false
            }

            fun draw(canvas: Canvas) {
                if (glassMode || shapedBackground == null || !target.isShown || target.alpha <= 0f || contour.isEmpty) return
                if (highlight > 0f && (rimDirty || !rim.hasDisplayList())) {
                    rim.setPosition(0, 0, target.width, target.height)
                    val recording = rim.beginRecording()
                    try {
                        drawAppleMusicControlRim(recording, contour, paint, shader, size.width(), size.height(),
                            density, dark, highlight, direction)
                    } finally { rim.endRecording() }
                    rimDirty = false
                }
                val checkpoint = canvas.save()
                try {
                    canvas.translate(target.x - view.scrollX, target.y - view.scrollY)
                    canvas.scale(target.scaleX, target.scaleY, target.pivotX, target.pivotY)
                    ambient.draw(canvas, contour, dark, .8f * target.alpha)
                    if (highlight > 0f) canvas.drawRenderNode(rim)
                    if (pressure > 0f && highlight > 0f) {
                        pressPaint.alpha = (255 * (pressure * highlight).coerceIn(0f, 1f)).toInt()
                        canvas.drawPath(contour, pressPaint)
                    }
                } finally { canvas.restoreToCount(checkpoint) }
            }

            override fun touch(event: MotionEvent) {
                if (shapedBackground == null) return
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (target.isEnabled && target.isClickable && !contour.isEmpty) {
                        target.removeCallbacks(release)
                        if (scale == 1f) {
                            originalScaleX = target.scaleX
                            originalScaleY = target.scaleY
                        }
                        pressPaint.shader = RadialGradient(event.x, event.y, size.height(),
                            0x70ffffff, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                        spring.value.animateTo(1f)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                        if (!spring.isInitialized()) return
                        target.removeCallbacks(release)
                        val delay = if (event.actionMasked == MotionEvent.ACTION_UP)
                            (event.downTime + 60L - SystemClock.uptimeMillis()).coerceAtLeast(0L) else 0L
                        if (delay > 0) target.postDelayed(release, delay) else release.run()
                    }
                }
            }

            fun close() {
                glass.release()
                sample.discardDisplayList()
                touchTargets.remove(target)
                target.removeCallbacks(release)
                if (spring.isInitialized()) spring.value.snapTo(0f)
                if (shapedBackground != null && target.background === shapedBackground) target.background = nativeBackground
                if (target.outlineProvider === outline) {
                    target.outlineProvider = nativeOutline
                    target.clipToOutline = nativeClip
                }
                rim.discardDisplayList()
            }
        }
    }

    private interface TouchTarget {
        val target: View
        fun touch(event: MotionEvent)
    }

    private companion object {
        val touchTargets = WeakHashMap<View, WeakReference<TouchTarget>>()
        val hooks = HashSet<java.lang.reflect.Method>()

        fun observeTouch(binding: TouchTarget) {
            val target = binding.target
            val method = target.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java)
            if (method !in hooks) {
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        touchTargets[param.thisObject]?.get()?.touch(param.args[0] as MotionEvent)
                    }
                })
                hooks += method
            }
            touchTargets[target] = WeakReference(binding)
        }
    }
}
