package io.github.offlineglass.hook.adapters.facebook

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowInsets
import android.widget.FrameLayout
import kotlin.math.abs

/** The window is already edge-to-edge. Only the home feed sits inside the inset panel. */
internal class FacebookFeedInsets {
    private var active: Binding? = null
    private var nextProbe = 0L
    private var lastFailure: String? = null

    fun update(tabs: FacebookTabs) {
        val old = active
        if (old != null && !old.current(tabs.pager)) clear()
        if (active == null) {
            val now = SystemClock.uptimeMillis()
            if (now < nextProbe) return
            nextProbe = now + 1_000L
            val binding = discover(tabs.pager) ?: return
            active = binding
            lastFailure = null
            binding.extend()
        }
        active?.updateCovers()
    }

    fun clear() {
        active?.restore()
        active = null
        nextProbe = 0L
    }

    private fun missing(reason: String): Binding? {
        if (reason != lastFailure) Log.i("LiquidTabFacebook", "Feed insets unchanged: $reason")
        lastFailure = reason
        return null
    }

    private fun discover(pager: ViewGroup): Binding? {
        val stage = pager.parent as? ViewGroup ?: return missing("pager detached")
        val content = pager.rootView.findViewById<ViewGroup>(android.R.id.content)
            ?: return missing("window content missing")
        val page = (0 until pager.childCount).map { pager.getChildAt(it) }.singleOrNull {
            it.id == android.R.id.content && it.left == 0 && it.width == pager.width && it.isShown
        } as? ViewGroup ?: return missing("home page not unique")
        // Follow full-height wrappers only. Never inspect the stories or posts themselves.
        val pending = ArrayDeque<ViewGroup>()
        pending.add(page)
        var visited = 0
        var list: ViewGroup? = null
        while (pending.isNotEmpty()) {
            if (++visited > 32) return missing("feed hierarchy exceeds search limit")
            val group = pending.removeFirst()
            if (group.id == android.R.id.list) {
                if (list != null) return missing("multiple full-height lists")
                list = group
                continue
            }
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i) as? ViewGroup ?: continue
                if (child.visibility == View.VISIBLE && child.width == page.width &&
                    child.height == page.height && child.top == 0) pending.add(child)
            }
        }
        val feed = list ?: return missing("no full-height home list")
        val refresh = feed.parent as? ViewGroup ?: return missing("refresh container missing")
        val lp = refresh.layoutParams as? FrameLayout.LayoutParams
            ?: return missing("refresh parent does not use frame margins")
        if (refresh.parent !is FrameLayout || lp.height != MATCH_PARENT ||
            lp.topMargin != 0 || lp.bottomMargin != 0) return missing("nonstandard refresh bounds")
        val chain = ArrayList<ViewGroup>()
        var node = refresh
        while (node !== content && chain.size < 20) {
            chain.add(node)
            node = node.parent as? ViewGroup ?: return missing("detached feed ancestor")
        }
        if (node !== content || page !in chain || stage !in chain) return missing("unexpected feed ancestry")
        val panel = chain.last()
        val top = panel.top
        val bottom = content.height - panel.bottom
        if (top == 0 && bottom == 0) return null
        val insets = content.rootWindowInsets ?: return missing("no window insets")
        val bars = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        if (panel.width != content.width || top < 0 || bottom < 0 ||
            (top != 0 && abs(top - bars.top) > 1) || (bottom != 0 && abs(bottom - bars.bottom) > 1))
            return missing("panel gaps $top/$bottom differ from system bars ${bars.top}/${bars.bottom}")

        // The app draws separate, non-interactive color views above the content panel.
        fun cover(start: Int, end: Int): View? = (0 until content.childCount)
            .map { content.getChildAt(it) }.singleOrNull {
                it !is ViewGroup && !it.isClickable && it.width == content.width &&
                    it.top == start && it.bottom == end && it.visibility == View.VISIBLE
            }
        val upper = if (top > 0) cover(0, top) ?: return missing("status cover not unique") else null
        val lower = if (bottom > 0) cover(panel.bottom, content.height)
            ?: return missing("navigation cover not unique") else null
        val frame = stage.parent as? ViewGroup ?: return missing("page frame detached")
        val header = (0 until frame.childCount).map { frame.getChildAt(it) }.singleOrNull {
            it is ViewGroup && it !== stage && it.width == stage.width && it.top == 0 &&
                it.height in 1..stage.height / 4 && it.visibility == View.VISIBLE
        }
        // The outer header stays stationary. Its full-size child strip performs
        // the actual slide. Follow the unique chain up to the toolbar's buttons.
        val toolbar = ArrayList<ViewGroup>()
        var part = header as? ViewGroup
        while (part != null && toolbar.size < 10) {
            val owner = part
            toolbar.add(owner)
            part = (0 until owner.childCount).map { owner.getChildAt(it) }.singleOrNull {
                it is ViewGroup && it.width == owner.width && it.height == owner.height &&
                    it.visibility == View.VISIBLE
            } as? ViewGroup
        }
        return Binding(content, pager, feed, chain, top, bottom, upper, lower, toolbar)
    }

    private class Binding(
        val content: ViewGroup, val pager: ViewGroup, val list: ViewGroup,
        val chain: List<ViewGroup>, val top: Int, val bottom: Int,
        upper: View?, lower: View?, val toolbar: List<ViewGroup>,
    ) {
        private val refresh = chain.first()
        private val panel = chain.last()
        private val clipChildren = chain.map { it.clipChildren }
        private val clipPadding = list.clipToPadding
        private val paddingTop = list.paddingTop
        private val paddingBottom = list.paddingBottom
        private val status = upper?.let(::Cover)
        private val navigation = lower?.let(::Cover)
        private val point = IntArray(2)

        fun current(source: ViewGroup): Boolean {
            if (pager !== source || !list.isShown || list.parent !== refresh ||
                panel.parent !== content || panel.top != top || content.height - panel.bottom != bottom ||
                (status != null && status.view.parent !== content) ||
                (navigation != null && navigation.view.parent !== content) ||
                (toolbar.isNotEmpty() && toolbar.first().parent !== pager.parent?.parent)) return false
            for (i in 1 until toolbar.size) if (toolbar[i].parent !== toolbar[i - 1]) return false
            for (i in 0 until chain.lastIndex) if (chain[i].parent !== chain[i + 1]) return false
            return true
        }

        fun extend() {
            // SwipeRefreshLayout measures its list exactly. Enlarge the refresh viewport
            // and compensate inside the list so the first and last post keep their anchors.
            val lp = refresh.layoutParams as FrameLayout.LayoutParams
            lp.topMargin = -top
            lp.bottomMargin = -bottom
            refresh.layoutParams = lp
            list.setPadding(list.paddingLeft, paddingTop + top, list.paddingRight, paddingBottom + bottom)
            list.clipToPadding = false
            chain.forEach { it.clipChildren = false }
        }

        fun updateCovers() {
            navigation?.hide()
            if (status == null) return
            val bar = toolbar.lastOrNull()
            if (bar == null || !bar.isShown || bar.height == 0) {
                status.hide()
                return
            }
            bar.getLocationInWindow(point)
            status.showHeight((top + (point[1] - top) * top / bar.height).coerceIn(0, top))
        }

        fun restore() {
            status?.restore()
            navigation?.restore()
            val lp = refresh.layoutParams as? FrameLayout.LayoutParams
            if (lp != null && lp.topMargin == -top && lp.bottomMargin == -bottom) {
                lp.topMargin = 0
                lp.bottomMargin = 0
                refresh.layoutParams = lp
            }
            list.setPadding(list.paddingLeft, if (list.paddingTop == paddingTop + top) paddingTop else list.paddingTop,
                list.paddingRight, if (list.paddingBottom == paddingBottom + bottom) paddingBottom else list.paddingBottom)
            list.clipToPadding = clipPadding
            chain.forEachIndexed { i, view -> view.clipChildren = clipChildren[i] }
        }
    }

    private class Cover(val view: View) {
        private val original = view.clipBounds
        private val applied = Rect()
        private val current = Rect()
        private var changed = false

        fun hide() = showHeight(0)

        fun showHeight(height: Int) {
            if (height == view.height) return restore()
            applied.set(0, 0, view.width, height)
            if (original != null && !applied.intersect(original)) applied.setEmpty()
            if (!view.getClipBounds(current) || current != applied) view.clipBounds = applied
            changed = true
        }

        fun restore() {
            if (changed && view.getClipBounds(current) && current == applied) view.clipBounds = original
            changed = false
        }
    }
}
