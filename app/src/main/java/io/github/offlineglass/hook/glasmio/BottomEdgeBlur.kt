package io.github.offlineglass.hook.glasmio

import android.graphics.Canvas
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay

/** One screen-edge layer behind the main navigation. Never transform it with
 * the moving indicator or include it in the navigation's own glass source. */
internal class BottomEdgeBlur(private val host: GlassHostLayout) :
    View(host.context), AdapterOwnedOverlay, ViewTreeObserver.OnPreDrawListener {
    private val observer = host.viewTreeObserver
    private val blur = EdgeBlurBackdrop(bottomEdge = true)
    private val area = Rect()
    private val siblings = ArrayList<View>()
    private var disposed = false
    private val fallbackHeight by lazy(LazyThreadSafetyMode.NONE) {
        resources.getIdentifier("status_bar_height", "dimen", "android")
            .takeIf { it != 0 }?.let(resources::getDimensionPixelSize) ?: 0
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setForceDarkAllowed(false)
        observer.addOnPreDrawListener(this)
    }

    override fun onPreDraw(): Boolean {
        if (disposed) return true
        val container = host.parent as? FrameLayout
        val h = host.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top
            ?.takeIf { it > 0 } ?: fallbackHeight
        if (container == null || h <= 0 || !host.isShown || host.alpha <= 0f ||
            host.width <= 0 || host.height <= 0 || host.windowVisibility != VISIBLE) {
            if (visibility != INVISIBLE) visibility = INVISIBLE
            blur.clear()
            return true
        }
        val hostIndex = container.indexOfChild(host)
        if (hostIndex < 0) return true
        // A detached search field, mini player or folding action can precede
        // the main host. All of those layers must stay above the screen strip.
        val current = container.indexOfChild(this)
        val boundary = edgeInsertionIndex(hostIndex, current, { index ->
            val child = container.getChildAt(index)
            child is AdapterOwnedOverlay || child is GlassHostLayout ||
                child === host.opticalSurfaceViewForAdapter
        }, { index -> container.getChildAt(index) is BottomEdgeBlur })
        if (current != boundary) {
            if (current >= 0) container.removeView(this)
            if (parent != null) return true
            val params = FrameLayout.LayoutParams(-1, h, Gravity.BOTTOM).apply {
                bottomMargin = -container.paddingBottom
                leftMargin = -container.paddingLeft
                rightMargin = -container.paddingRight
            }
            blur.clear()
            container.addView(this, boundary, params)
            // Wait for the new window coordinates before binding a page.
            invalidate()
            return true
        }
        if (parent !== container) return true
        val lp = layoutParams as FrameLayout.LayoutParams
        if (lp.height != h || lp.bottomMargin != -container.paddingBottom ||
            lp.leftMargin != -container.paddingLeft || lp.rightMargin != -container.paddingRight) {
            lp.height = h
            lp.bottomMargin = -container.paddingBottom
            lp.leftMargin = -container.paddingLeft
            lp.rightMargin = -container.paddingRight
            layoutParams = lp
        }
        if (visibility != VISIBLE) visibility = VISIBLE
        if (alpha != host.alpha) alpha = host.alpha
        if (height != h || width <= 0) return true

        val state = host.appNavigationState
        if (state?.suppliesRetainedNavigationBackdrop == true) {
            val page = state.retainedNavigationBackdrop()
            if (blur.syncRetained(this, page?.node, page?.toScreen)) invalidate()
            return true
        }
        val scene = state?.resolveBackdropScene(host)
        val owner = scene?.parent as? ViewGroup ?: container
        val limit = if (scene == null) hostIndex else owner.childCount
        val selected = state?.backdropSceneViews(owner, limit)
        val changed = when {
            // A verified, committed hardware WebView can be the entire scene.
            // Never substitute the window when an adapter returns an empty list.
            selected != null -> blur.sync(this, scene, selected)
            scene != null -> blur.sync(this, scene)
            else -> {
                // Only direct siblings below navigation, never a window/tree search.
                for (i in 0 until current) {
                    val child = container.getChildAt(i)
                    if (child !is AdapterOwnedOverlay && child !is GlassHostLayout) siblings.add(child)
                }
                val dirty = blur.sync(this, null, siblings)
                siblings.clear()
                dirty
            }
        }
        if (changed) invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        area.set(0, 0, width, height)
        blur.draw(canvas, this, area)
    }

    fun dispose() {
        disposed = true
        if (observer.isAlive) observer.removeOnPreDrawListener(this)
        visibility = INVISIBLE
        blur.clear()
        // The host can detach inside the parent's child traversal.
        val owner = parent as? ViewGroup ?: return
        android.os.Handler(android.os.Looper.getMainLooper()).post { if (parent === owner) owner.removeView(this) }
    }
}
