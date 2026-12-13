package io.github.offlineglass.hook.adapters.douyin

import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Rect
import android.os.SystemClock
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
    private var reported = ""
    private var reportsRemaining = 8
    private var titleId = 0
    private var headerRef = WeakReference<TextView>(null)
    private var listRef = WeakReference<View>(null)
    private val visible = Rect()
    private var nextDiscoveryAt = 0L

    private fun isList(view: View): Boolean = recyclerType?.isInstance(view) == true

    private fun belongsToRoot(view: View, root: View) =
        view.isShown && view.rootView === root && view.getGlobalVisibleRect(visible) &&
            visible.width() >= view.width * .9f

    fun reachesBottom(root: View): Boolean? {
        listRef.get()?.takeIf { it.height > 0 && belongsToRoot(it, root) } ?: return null
        return visible.bottom >= root.height - 2
    }

    fun update(root: ViewGroup, selectedTab: Int, barHeight: Int) {
        if (root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) return
        val header = headerRef.get()?.takeIf { belongsToRoot(it, root) }
        val list = listRef.get()?.takeIf { belongsToRoot(it, root) }
        if (header != null && list != null && (selectedTab == 3 || isMessagesTitle(header))) {
            extend(root, header, list, barHeight)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now < nextDiscoveryAt) return
        nextDiscoveryAt = now + 300L
        if (titleId == 0) titleId = root.resources.getIdentifier("tv_title", "id", root.context.packageName)
        if (titleId == 0) return
        val title = findTitle(root, selectedTab) ?: return
        root.getLocationOnScreen(pagePosition)
        val screenBottom = pagePosition[1] + root.height
        // The title's viewport stops at the reservation, before its full-height parent.
        var node = title.parent as? ViewGroup
        var page: ViewGroup? = null
        repeat(10) {
            val candidate = node ?: return@repeat
            if (candidate === root) { node = null; return@repeat }
            candidate.getLocationOnScreen(position)
            val gap = screenBottom - position[1] - candidate.height
            if (candidate.width >= root.width * .9f && candidate.height >= root.height / 2 &&
                gap in 3..(barHeight * 3 / 2)
            ) page = candidate
            node = candidate.parent as? ViewGroup
        }
        val scope = page ?: return report(root, "messages title found, native viewport not found; bar=$barHeight")
        val pending = ArrayDeque<View>()
        pending.add(scope)
        var found: View? = null
        var budget = 96
        while (pending.isNotEmpty() && budget-- > 0) {
            val view = pending.removeFirst()
            if (!view.isShown) continue
            if (isList(view)) {
                if (view.width >= root.width * .9f && view.height >= root.height * .4f &&
                    belongsToRoot(view, root)
                ) {
                    if (found != null) return report(root, "ambiguous list")
                    found = view
                }
                continue
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) pending.add(view.getChildAt(i))
        }
        if (pending.isNotEmpty()) return
        val messages = found ?: return report(root, "list not found")
        headerRef = WeakReference(title)
        listRef = WeakReference(messages)
        extend(root, title, messages, barHeight)
    }

    private fun findTitle(root: ViewGroup, tab: Int): TextView? {
        val first = root.findViewById<View>(titleId) as? TextView
        if (first != null && belongsToRoot(first, root) && isMessagesTitle(first)) return first
        if (tab != 3) return null
        val queue = ArrayDeque<View>()
        queue.add(root)
        var result: TextView? = null
        var budget = 160
        while (queue.isNotEmpty() && budget-- > 0) {
            val view = queue.removeFirst()
            if (!view.isShown || !view.getGlobalVisibleRect(visible) || visible.top > root.height / 3) continue
            if (view.id == titleId && view is TextView && view.text.isNotBlank()) {
                if (result != null) return null
                result = view
            } else if (view is ViewGroup && !isList(view)) {
                for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
            }
        }
        return result.takeIf { queue.isEmpty() }
    }

    private fun isMessagesTitle(title: TextView) =
        title.text.toString() == "消息" || title.contentDescription?.toString() == "消息"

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
    private fun extend(root: ViewGroup, header: View, list: View, barHeight: Int) {
        root.getLocationOnScreen(pagePosition)
        val screenBottom = pagePosition[1] + root.height
        header.getLocationOnScreen(position)
        val titleBottom = position[1] + header.height
        // The list can already be taller than the window while an ancestor
        // clips it at the reserved footer. Use the visible viewport edge.
        if (!list.getGlobalVisibleRect(visible) || pagePosition[1] + visible.top < titleBottom) return
        val listBottom = pagePosition[1] + visible.bottom
        val missing = screenBottom - listBottom
        if (missing <= 2 || missing > barHeight * 3 / 2) return report(root, "gap=$missing bar=$barHeight")

        val chain = ArrayList<View>(8)
        var current: View = list
        var sharesHeader = false
        while (current !== root && chain.size < 12) {
            if (current.width < root.width * .9f || current.height <= 0 ||
                abs(current.translationY) > 1f
            ) return
            current.getLocationOnScreen(position)
            val bottom = position[1] + current.height
            if (bottom > listBottom + 2 && sharesHeader) break
            if (bottom < listBottom - 2) return
            if (abs(bottom - listBottom) <= 2) {
                chain += current
                if (isAncestorOf(current, header)) sharesHeader = true
            }
            current = current.parent as? View ?: return
        }
        val outer = chain.lastOrNull() ?: return
        if (!sharesHeader || heights.containsKey(current)) return report(root, "gap=$missing sharedHeader=$sharesHeader")
        current.getLocationOnScreen(position)
        if (position[1] + current.height < screenBottom - 2) return report(root, "parent is also clipped gap=$missing")

        if (viewport.get() !== outer) {
            restore()
            viewport = WeakReference(outer)
        }
        if (current.paddingBottom > 0 && abs(current.paddingBottom - missing) <= 2) {
            paddedBoundary = WeakReference(current)
            originalBottomPadding = current.paddingBottom
            current.setPadding(current.paddingLeft, current.paddingTop, current.paddingRight, 0)
        }
        report(root, "gap=$missing chain=" + chain.joinToString(" <- ") { view ->
            val lp = view.layoutParams
            "${view.javaClass.simpleName}:${view.height}/${lp?.height}/${(lp as? ViewGroup.MarginLayoutParams)?.bottomMargin}/${(lp as? LinearLayout.LayoutParams)?.weight}"
        })
        for (view in chain.asReversed()) {
            val params = view.layoutParams ?: continue
            val marginParams = params as? ViewGroup.MarginLayoutParams
            val margin = marginParams?.bottomMargin ?: 0
            if (params is LinearLayout.LayoutParams && params.weight > 0f) continue
            if (view !== outer && params.height == ViewGroup.LayoutParams.MATCH_PARENT && margin == 0) continue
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

    private fun report(root: View, status: String) {
        if (reported == status || reportsRemaining == 0) return
        reported = status
        reportsRemaining--
        android.util.Log.i("LiquidTabDouyinMessages", status)
        runCatching {
            java.io.File(root.context.getExternalFilesDir(null), "dy_messages_viewport.txt").writeText(status)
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
