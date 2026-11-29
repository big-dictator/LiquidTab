package io.github.offlineglass.hook.adapters.hongguo

import android.os.SystemClock
import android.os.Trace
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.AbsListView
import android.widget.FrameLayout
import android.widget.ScrollView
import android.webkit.WebView
import io.github.offlineglass.BuildConfig
import kotlin.math.abs

/** Release the non-feed page viewport's exact native tab-bar reservation. */
internal class HongguoPageViewport {
    private enum class Inset { MARGIN, PADDING }

    private class Binding(val view: ViewGroup, val inset: Inset, val reserve: Int) {
        private var marginParams: FrameLayout.LayoutParams? = null
        private var original: Int? = null

        fun apply() {
            if (inset == Inset.PADDING) {
                val padding = view.paddingBottom
                if (padding > 0 && abs(padding - reserve) <= 2) {
                    original = padding
                    setBottomPadding(0)
                }
                return
            }
            val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
            if (params.bottomMargin > 0 && abs(params.bottomMargin - reserve) <= 2) {
                marginParams = params
                original = params.bottomMargin
                params.bottomMargin = 0
                view.layoutParams = params
            }
        }

        fun restore() {
            val previous = original ?: return
            if (inset == Inset.PADDING) {
                if (view.paddingBottom == 0) setBottomPadding(previous)
                return
            }
            val params = marginParams ?: return
            if (view.layoutParams === params && params.bottomMargin == 0) {
                params.bottomMargin = previous
                view.layoutParams = params
            }
        }

        private fun setBottomPadding(bottom: Int) {
            if (view.isPaddingRelative) {
                view.setPaddingRelative(view.paddingStart, view.paddingTop, view.paddingEnd, bottom)
            } else {
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, bottom)
            }
        }
    }

    private var root: ViewGroup? = null
    private var shell: View? = null
    private var page = -1
    private var reserve = 0
    private var binding: Binding? = null
    private var observer: ViewTreeObserver? = null
    private var dirty = true
    private var nextScan = 0L
    private var misses = 0
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener { dirty = true }
    private val origin = IntArray(2)
    private val location = IntArray(2)

    fun update(scene: ViewGroup, bottomChrome: View, selected: Int) {
        val height = bottomChrome.height
        if (height !in 1..(scene.height / 5)) return clear()
        if (root !== scene || shell !== bottomChrome || page != selected || reserve != height) {
            clear()
            root = scene
            shell = bottomChrome
            page = selected
            reserve = height
            observer = scene.viewTreeObserver.also { it.addOnGlobalLayoutListener(onLayout) }
        }
        val existing = binding
        // A bound page may temporarily slide off centre or become invisible.
        // Keep its inset until the page identity changes or its view detaches.
        if (existing?.view?.isAttachedToWindow == true) {
            dirty = false
            existing.apply()
            return
        }
        if (existing != null) {
            existing.restore()
            binding = null
            dirty = true
        }
        val now = SystemClock.uptimeMillis()
        if (!dirty || now < nextScan) return
        dirty = false
        val trace = BuildConfig.DEBUG && Trace.isEnabled()
        if (trace) Trace.beginSection("LiquidTab.HongguoPageReserveScan")
        try {
            binding = discover(scene, bottomChrome, height)?.also {
                it.apply()
                if (trace) {
                    Trace.beginSection("LiquidTab.HongguoPageReserveApplied")
                    Trace.endSection()
                }
            }
            if (binding == null) {
                nextScan = now + (160L shl misses)
                misses = (misses + 1).coerceAtMost(2)
            } else {
                nextScan = 0L
                misses = 0
            }
        } finally {
            if (trace) Trace.endSection()
        }
    }

    private fun discover(scene: ViewGroup, chrome: View, height: Int): Binding? {
        val chromeBranch = generateSequence(chrome) { it.parent as? View }
            .firstOrNull { it.parent === scene } ?: return null
        scene.getLocationInWindow(origin)
        val viewportBottom = origin[1] + scene.height - height
        val queue = ArrayDeque<Pair<ViewGroup, Int>>()
        for (i in 0 until scene.childCount) {
            val child = scene.getChildAt(i) as? ViewGroup ?: continue
            if (child !== chromeBranch) queue.add(child to 1)
        }
        var result: Binding? = null
        var budget = 128
        while (queue.isNotEmpty() && budget-- > 0) {
            val (view, depth) = queue.removeFirst()
            if (!isFullWidthPage(view, scene)) continue
            val bottom = location[1] + view.height
            val params = view.layoutParams as? FrameLayout.LayoutParams
            val inset = when {
                params?.height == ViewGroup.LayoutParams.MATCH_PARENT && params.bottomMargin > 0 &&
                    abs(params.bottomMargin - height) <= 2 && abs(bottom - viewportBottom) <= 2 -> Inset.MARGIN
                view.paddingBottom > 0 && abs(view.paddingBottom - height) <= 2 &&
                    abs(bottom - view.paddingBottom - viewportBottom) <= 2 -> Inset.PADDING
                else -> null
            }
            if (inset != null && hasPageViewport(view, viewportBottom)) {
                if (result != null) return null
                result = Binding(view, inset, height)
                continue
            }
            if (depth < 7) {
                for (i in 0 until view.childCount) {
                    val child = view.getChildAt(i) as? ViewGroup ?: continue
                    queue.add(child to depth + 1)
                }
            }
        }
        return result.takeIf { queue.isEmpty() }
    }

    private fun isFullWidthPage(view: View, scene: ViewGroup): Boolean {
        if (view.visibility != View.VISIBLE || view.alpha <= .01f ||
            view.width < scene.width * .9f || view.height < scene.height / 2
        ) return false
        view.getLocationInWindow(location)
        return abs(location[0] - origin[0]) <= scene.width * .06f
    }

    /** Full-width reserved overlays are not content. Require a real page viewport. */
    private fun hasPageViewport(owner: ViewGroup, expectedBottom: Int): Boolean {
        val queue = ArrayDeque<Pair<View, Int>>()
        queue.add(owner to 0)
        var budget = 96
        while (queue.isNotEmpty() && budget-- > 0) {
            val (view, depth) = queue.removeFirst()
            if (view.visibility != View.VISIBLE || view.width < owner.width * .8f ||
                view.height < owner.height / 3
            ) continue
            view.getLocationInWindow(location)
            if (abs(location[0] - origin[0]) > owner.width * .1f) continue
            if (depth > 0 && abs(location[1] + view.height - expectedBottom) <= 2 &&
                (view is ScrollView || view is AbsListView || view is WebView || hasViewportType(view))
            ) return true
            if (view is ViewGroup && depth < 9) {
                for (i in 0 until view.childCount) queue.add(view.getChildAt(i) to depth + 1)
            }
        }
        return false
    }

    private fun hasViewportType(view: View): Boolean = generateSequence(view.javaClass as Class<*>) { it.superclass }
        .any { it.name in viewportTypes }

    fun clear() {
        binding?.restore()
        binding = null
        observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(onLayout)
        observer = null
        root = null
        shell = null
        page = -1
        reserve = 0
        dirty = true
        nextScan = 0L
        misses = 0
    }

    private companion object {
        val viewportTypes = setOf(
            "androidx.compose.ui.platform.ComposeView",
            "androidx.recyclerview.widget.RecyclerView",
            "androidx.viewpager.widget.ViewPager",
            "androidx.core.widget.NestedScrollView",
        )
    }
}
