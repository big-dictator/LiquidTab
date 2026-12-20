package io.github.offlineglass.hook.adapters.apple_music

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.glasmio.EdgeBlurBackdrop
import io.github.offlineglass.hook.glasmio.SurfaceSafeScene

/** MainActivity and MusicContentFragment each own a full-size gradient-only
 * ComposeView. The former is hidden on the tab route. Never sample either
 * gradient from its own subtree or change the app's visibility/alpha state. */
internal class AppleMusicEdgeGradients(private val root: ViewGroup) :
    ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnGlobalLayoutListener {
    private fun id(name: String) = root.resources.getIdentifier(name, "id", targetSpec.packageName)
    private val main = id("main_container")
    private val drawer = id("drawer_layout")
    private val content = id("content_container")
    private val nav = id("nav_host_fragment_activity_main")
    private val scene = id("blur_target")
    private val tabs = id("tab_navigation_host")
    private val gradients = id("top_and_bottom_gradients")
    private val toolbar = id("main_toolbar")
    private val player = id("player_coordinator")
    private val fallback = root.resources.getIdentifier("status_bar_height", "dimen", "android")
        .takeIf { it != 0 }?.let(root.resources::getDimensionPixelSize) ?: 0
    private var observer: ViewTreeObserver? = null
    private var activityLayer: Layer? = null
    private var tabLayer: Layer? = null
    private var dirty = true
    private var top = false
    private var bottom = false
    private var lastFailure: String? = null

    fun configure(config: GlassConfig) {
        val nextTop = config.enabled && config.topGradientBlurEnabled
        val nextBottom = config.enabled && config.bottomGradientBlurEnabled
        if (!nextTop && !nextBottom) {
            dispose()
            return
        }
        if (observer?.isAlive != true) {
            observer = root.viewTreeObserver.also {
                it.addOnGlobalLayoutListener(this)
                it.addOnPreDrawListener(this)
            }
            dirty = true
        } else if (nextTop == top && nextBottom == bottom) return
        top = nextTop
        bottom = nextBottom
        android.util.Log.i("LiquidTabAppleEdge", "configured top=$top bottom=$bottom")
        root.invalidate()
    }

    override fun onGlobalLayout() { dirty = true }

    // NavHostFragment.onCreateView creates a second container with the XML
    // host's own ID. Resolve that one hop only. During replacement, reject
    // overlapping destinations instead of choosing the first gradient.
    private fun musicRoot(navigation: ViewGroup): ViewGroup? {
        var route: ViewGroup? = null
        for (i in 0 until navigation.childCount) {
            val child = navigation.getChildAt(i)
            if (child.id != content && child.id != nav) continue
            if (route != null || child !is ViewGroup) return null
            route = child
        }
        return if (route?.id == nav) route.uniqueChild(content) as? ViewGroup else route
    }

    // Keep the outer navigation container as the activity's sampling source.
    private fun resolve() {
        val frame = (root.uniqueChild(drawer) as? ViewGroup) ?: root
        val container = frame.uniqueChild(main) as? ViewGroup
        val outer = if (frame === root) container else
            (container?.uniqueChild(scene) as? ViewGroup)?.uniqueChild(content) as? ViewGroup
        val navigation = outer?.uniqueChild(nav) as? ViewGroup
        val music = navigation?.let(::musicRoot)
        val backdrop = (music?.uniqueChild(scene) as? ViewGroup)
            ?.takeIf { it.uniqueChild(tabs) is ViewGroup }
        val activity = bind(activityLayer, outer, navigation, toolbar)
        activityLayer = activity
        tabLayer = bind(tabLayer, music, backdrop, player)
        val failure = when {
            activity == null -> "missing or ambiguous activity gradient / navigation siblings"
            music == null && !activity.host.isShown -> "missing or ambiguous music destination"
            music != null && tabLayer == null -> "missing or ambiguous music gradient / tab source"
            else -> null
        }
        if (failure != null && failure != lastFailure) android.util.Log.w("LiquidTabAppleEdge", failure)
        lastFailure = failure
    }

    private fun bind(old: Layer?, owner: ViewGroup?, source: ViewGroup?, after: Int): Layer? {
        val host = owner?.uniqueChild(gradients) as? ViewGroup
        val anchor = owner?.uniqueChild(after)
        if (owner != null && source != null && host != null && anchor != null &&
            owner.indexOfChild(source) < owner.indexOfChild(host) &&
            owner.indexOfChild(host) < owner.indexOfChild(anchor) && host.childCount == 1) {
            val paint = host.getChildAt(0)
            if (paint is ViewGroup && host.layoutParams.width == -1 && host.layoutParams.height == -1) {
                if (old?.host === host && old.paint === paint && old.source === source) return old
                old?.release()
                return Layer(host, paint, source)
            }
        }
        old?.release()
        return null
    }

    override fun onPreDraw(): Boolean {
        if (dirty) {
            dirty = false
            resolve()
        }
        val status = root.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())
            ?.top?.takeIf { it > 0 } ?: fallback
        // During a route transition both containers can coexist. Suppress
        // selected native edges in both, but filter the outer scene only once.
        val outer = activityLayer?.update(top, bottom, status, true) == true
        tabLayer?.update(top, bottom, status, !outer)
        return true
    }

    fun dispose() {
        val tree = observer ?: return
        val live = if (tree.isAlive) tree else root.viewTreeObserver
        live.removeOnGlobalLayoutListener(this)
        live.removeOnPreDrawListener(this)
        observer = null
        activityLayer?.release()
        tabLayer?.release()
        activityLayer = null
        tabLayer = null
        top = false
        bottom = false
    }

    private class Layer(val host: ViewGroup, val paint: View, val source: View) : Drawable() {
        private val original = paint.clipBounds
        private val clip = Rect()
        private val applied = Rect()
        private val upper = Rect()
        private val lower = Rect()
        private val topBlur = EdgeBlurBackdrop()
        private val bottomBlur = EdgeBlurBackdrop(bottomEdge = true)
        private var clipped = false
        private var attached = false
        private var reported = false

        fun update(top: Boolean, bottom: Boolean, status: Int, render: Boolean): Boolean {
            val w = host.width
            val h = host.height
            if (!host.isShown || host.alpha <= 0f || !source.isShown || source.alpha <= 0f ||
                paint.parent !== host || source.parent !== host.parent || w <= 0 || h < 2 ||
                paint.width != w || paint.height != h || status <= 0 ||
                !host.isHardwareAccelerated || !SurfaceSafeScene.canReplay()) {
                release()
                return false
            }
            // Only the two opposing edge strips are painted by this child.
            // Clip the native child, not its overlay, leaving the other
            // gradient's color, insets and animated opacity entirely native.
            clip.set(0, if (top) h / 2 else 0, w, if (bottom) h / 2 else h)
            if (original != null && !clip.intersect(original)) clip.setEmpty()
            if (!clipped || applied != clip) {
                paint.clipBounds = clip
                applied.set(clip)
                clipped = true
            }
            if (!render) {
                removeBlur()
                return false
            }
            val strip = status.coerceAtMost(h / 2)
            val topHeight = if (top) strip else 0
            val bottomHeight = if (bottom) strip else 0
            val resized = bounds.width() != w || bounds.height() != h ||
                upper.height() != topHeight || lower.height() != bottomHeight
            if (resized) {
                reported = false
                setBounds(0, 0, w, h)
                upper.set(0, 0, w, topHeight)
                lower.set(0, h - bottomHeight, w, h)
            }
            val topChanged = if (top) topBlur.sync(host, source) else topBlur.clear()
            val bottomChanged = if (bottom) bottomBlur.sync(host, source) else bottomBlur.clear()
            if (!attached) {
                host.overlay.add(this)
                attached = true
            } else if (resized || topChanged || bottomChanged) invalidateSelf()
            return true
        }

        override fun draw(canvas: Canvas) {
            val topDrawn = !upper.isEmpty && topBlur.draw(canvas, host, upper)
            val bottomDrawn = !lower.isEmpty && bottomBlur.draw(canvas, host, lower)
            if (!reported && (upper.isEmpty || topDrawn) && (lower.isEmpty || bottomDrawn)) {
                reported = true
                android.util.Log.i("LiquidTabAppleEdge",
                    "rendered top=${upper.height()} bottom=${lower.height()} clip=$applied")
            }
        }

        private fun removeBlur() {
            if (!attached) return
            host.overlay.remove(this)
            attached = false
            topBlur.clear()
            bottomBlur.clear()
        }

        fun release() {
            removeBlur()
            if (clipped && paint.clipBounds == applied) paint.clipBounds = original
            clipped = false
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
