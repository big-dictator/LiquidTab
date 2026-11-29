package io.github.offlineglass.hook.adapters.douyin

import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs

/** Owns only the bottom reservation on the main Messages tab. */
internal class DouyinMessageViewport(loader: ClassLoader) {
    private val recyclerType = runCatching {
        Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader)
    }.getOrNull()
    private val position = IntArray(2)
    private val pagePosition = IntArray(2)
    private var viewport = WeakReference<View>(null)
    private var paddedBoundary = WeakReference<View>(null)
    private var originalBottomPadding = 0
    private data class Height(
        val params: ViewGroup.LayoutParams,
        val originalHeight: Int,
        val originalMargin: Int,
        val appliedHeight: Int,
        val appliedMargin: Int,
    )
    private val heights = WeakHashMap<View, Height>()

    fun isList(view: View): Boolean = recyclerType?.isInstance(view) == true

    fun contains(view: View): Boolean {
        val bound = viewport.get() ?: return false
        var node: View? = view
        while (node != null) {
            if (node === bound) return true
            node = node.parent as? View
        }
        return false
    }

    /** The title and the vertically sized list must occupy separate branches of one viewport. */
    fun update(root: ViewGroup, title: View?, lists: List<View>, barHeight: Int) {
        if (root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) return
        val header = title ?: return
        val list = lists.singleOrNull() ?: return
        root.getLocationOnScreen(pagePosition)
        val screenBottom = pagePosition[1] + root.height
        header.getLocationOnScreen(position)
        val titleBottom = position[1] + header.height
        list.getLocationOnScreen(position)
        if (position[1] < titleBottom) return
        val listBottom = position[1] + list.height
        val missing = screenBottom - listBottom
        if (missing <= 2 || missing > barHeight * 3 / 2) return

        val chain = ArrayList<View>(8)
        var current: View = list
        var sharesHeader = false
        while (current !== root && chain.size < 12) {
            if (current.width < root.width * .9f || current.height <= 0 ||
                abs(current.translationY) > 1f || current.isLayoutRequested
            ) return
            current.getLocationOnScreen(position)
            if (abs(position[1] + current.height - listBottom) > 2) break
            chain += current
            if (isAncestorOf(current, header)) sharesHeader = true
            current = current.parent as? View ?: return
        }
        val outer = chain.lastOrNull() ?: return
        if (!sharesHeader || heights.containsKey(current)) return
        current.getLocationOnScreen(position)
        if (position[1] + current.height < screenBottom - 2) return

        if (viewport.get() !== outer) {
            restore()
            viewport = WeakReference(outer)
        }
        if (current.paddingBottom > 0 && abs(current.paddingBottom - missing) <= 2) {
            paddedBoundary = WeakReference(current)
            originalBottomPadding = current.paddingBottom
            current.setPadding(current.paddingLeft, current.paddingTop, current.paddingRight, 0)
        }
        for (view in chain.asReversed()) {
            val params = view.layoutParams ?: continue
            val marginParams = params as? ViewGroup.MarginLayoutParams
            val margin = marginParams?.bottomMargin ?: 0
            if (params is LinearLayout.LayoutParams && params.weight > 0f) continue
            if (view !== outer && params.height <= 0) continue
            val previous = heights[view]
            if (previous?.params === params && previous.appliedHeight == params.height &&
                previous.appliedMargin == margin
            ) continue
            val height = view.height + missing
            val adjustedMargin = if (abs(margin - missing) <= 2) 0 else margin
            heights[view] = Height(params, params.height, margin, height, adjustedMargin)
            params.height = height
            if (marginParams != null) marginParams.bottomMargin = adjustedMargin
            view.layoutParams = params
        }
    }

    private fun isAncestorOf(ancestor: View, child: View): Boolean {
        var node: View? = child.parent as? View
        while (node != null) {
            if (node === ancestor) return true
            node = node.parent as? View
        }
        return false
    }

    fun restore() {
        heights.forEach { (view, saved) ->
            val params = view.layoutParams
            if (params !== saved.params) return@forEach
            var changed = false
            if (params.height == saved.appliedHeight) {
                params.height = saved.originalHeight
                changed = true
            }
            if (params is ViewGroup.MarginLayoutParams && params.bottomMargin == saved.appliedMargin &&
                saved.appliedMargin != saved.originalMargin
            ) {
                params.bottomMargin = saved.originalMargin
                changed = true
            }
            if (changed) view.layoutParams = params
        }
        heights.clear()
        paddedBoundary.get()?.takeIf { it.paddingBottom == 0 }?.let {
            it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, originalBottomPadding)
        }
        paddedBoundary.clear()
        viewport.clear()
    }
}
