package io.github.offlineglass.hook.adapters.fanqie

import android.view.View
import android.view.ViewGroup

/** The player reserves a tab inset and the outer channel paints a separate strip over it. */
internal class FanqieVideoViewport {
    private class Inset(val holder: ViewGroup, val strip: View, val alpha: Float) {
        var margin = 0
        var padding = 0
        var fixedHeight = 0
        var seen = false

        fun extend(owner: ViewGroup) {
            seen = true
            if (strip.alpha != 0f) strip.alpha = 0f
            val gap = strip.height
            if (gap <= 0) return
            val params = owner.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            if (holder.paddingBottom == gap) {
                padding = gap
                holder.bottomPadding(0)
            }
            if (params.bottomMargin == gap) {
                margin = gap
                params.bottomMargin = 0
                owner.layoutParams = params
            } else if (params.height > 0 && params.height + gap == holder.height) {
                fixedHeight = params.height
                params.height = ViewGroup.LayoutParams.MATCH_PARENT
                owner.layoutParams = params
            }
        }

        fun restore(owner: ViewGroup) {
            if (strip.alpha == 0f) strip.alpha = alpha
            if (padding > 0 && holder.paddingBottom == 0) holder.bottomPadding(padding)
            if (owner.parent !== holder) return
            val params = owner.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            if (margin > 0 && params.bottomMargin == 0) {
                params.bottomMargin = margin
                owner.layoutParams = params
            }
            if (fixedHeight > 0 && params.height == ViewGroup.LayoutParams.MATCH_PARENT) {
                params.height = fixedHeight
                owner.layoutParams = params
            }
        }

        private fun ViewGroup.bottomPadding(value: Int) =
            setPadding(paddingLeft, paddingTop, paddingRight, value)
    }

    private val insets = mutableMapOf<ViewGroup, Inset>()

    fun update(owner: ViewGroup, pages: ViewGroup) {
        val holder = owner.parent as? ViewGroup ?: return
        if (holder.width != pages.width || holder.height != pages.height || owner.top != 0) return
        val previous = insets[owner]
        val gap = holder.height - owner.bottom
        if (previous != null && previous.holder === holder && previous.strip.isAttachedToWindow &&
            previous.strip.parent != null && (gap == 0 || gap == previous.strip.height)) {
            previous.extend(owner)
            return
        }
        if (gap !in 1..holder.height / 5) return
        // Only a plain noninteractive sibling above the full-screen video branch
        // whose exact bounds fill the missing area can be the tab background.
        var branch = holder
        var match: View? = null
        for (depth in 0 until 10) {
            val parent = branch.parent as? ViewGroup ?: break
            if (parent === pages || parent.width != holder.width || parent.height != holder.height ||
                branch.top != 0 || branch.left != 0 || parent.childCount > 32) break
            for (i in parent.indexOfChild(branch) + 1 until parent.childCount) {
                val v = parent.getChildAt(i)
                if (v.javaClass != View::class.java || v.isClickable || v.visibility != View.VISIBLE ||
                    v.left != 0 || v.width != holder.width || v.top != owner.bottom ||
                    v.bottom != holder.height || v.background == null) continue
                if (match != null) return
                match = v
            }
            branch = parent
        }
        val strip = match ?: return
        previous?.restore(owner)
        val inset = Inset(holder, strip, strip.alpha)
        insets[owner] = inset
        inset.extend(owner)
    }

    fun finish() {
        insets.entries.removeAll { (owner, state) ->
            val release = !state.seen
            if (release) state.restore(owner)
            state.seen = false
            release
        }
    }

    fun restore() {
        insets.forEach { (owner, state) -> state.restore(owner) }
        insets.clear()
    }
}
