package io.github.offlineglass.hook.adapters.fanqie

import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt

/** Operate in pager coordinates, including the prefetched next episode. */
internal class FanqieVideoControls {
    private val viewport = FanqieVideoViewport()
    private class Shift(var base: Float, var applied: Float)
    private val shifts = mutableMapOf<View, Shift>()
    private val seen = mutableSetOf<View>()
    private val xy = IntArray(2)
    private var dirty = true
    private var lastTop = -1
    private var lastGap = -1
    private var lastPage: Int? = null

    fun invalidate() { dirty = true }

    fun update(pages: ViewGroup, host: View, selection: Int?, density: Float) {
        val parent = host.parent as? ViewGroup
        if (parent == null || host.height <= 0 || !host.isShown || selection == null) {
            restore()
            return
        }
        // The layout edge stays fixed while the glass scales or translates.
        val top = host.top - parent.scrollY
        val gap = (parent.height - top - host.height).coerceAtLeast(0)
        if (!dirty && lastTop == top && lastGap == gap && lastPage == selection) return
        lastTop = top
        lastGap = gap
        lastPage = selection
        dirty = false
        parent.getLocationInWindow(xy)
        val trackLine = xy[1] + top - gap / 2
        val separation = (4f * density).roundToInt()
        var budget = 256
        fun visit(group: ViewGroup, depth: Int) {
            if (depth > 16 || budget <= 0) return
            if (group.javaClass.name == "androidx.viewpager2.widget.ViewPager2") {
                val owner = group.parent as? ViewGroup ?: return
                if (!owner.javaClass.name.startsWith("com.dragon.read.component.shortvideo.") ||
                    group.childCount != 1) return
                val list = group.getChildAt(0) as? ViewGroup ?: return
                viewport.update(owner, pages)
                if (list.width != group.width || list.childCount !in 1..10) return
                list.getLocationInWindow(xy)
                val line = trackLine - xy[1]
                for (i in 0 until list.childCount) {
                    val item = list.getChildAt(i) as? ViewGroup ?: continue
                    if (item.width == list.width && item.height == list.height && item.isShown)
                        adjust(item, line, separation)
                }
                return
            }
            for (i in 0 until group.childCount) {
                if (--budget < 0) return
                val child = group.getChildAt(i) as? ViewGroup ?: continue
                if (child.visibility == View.VISIBLE && child.width == pages.width &&
                    child.height >= pages.height / 2 && child.right > group.scrollX &&
                    child.left < group.scrollX + group.width) visit(child, depth + 1)
            }
        }
        visit(pages, 0)
        viewport.finish()
        releaseUnseen()
    }

    private fun adjust(item: ViewGroup, line: Int, separation: Int) {
        if (item.childCount !in 1..32 || item.height <= item.width) return
        var progress: ViewGroup? = null
        var center = 0
        for (i in 0 until item.childCount) {
            val layer = item.getChildAt(i) as? ViewGroup ?: continue
            if (layer.width != item.width || layer.height != item.height ||
                layer.top != 0 || layer.childCount !in 1..48 || !layer.isShown) continue
            for (j in 0 until layer.childCount) {
                val branch = layer.getChildAt(j) as? ViewGroup ?: continue
                if (branch.width != layer.width || branch.top < layer.height * 3 / 4 ||
                    branch.height !in 1..layer.height / 6 || branch.childCount !in 1..8) continue
                for (k in 0 until branch.childCount) {
                    val holder = branch.getChildAt(k) as? ViewGroup ?: continue
                    if (holder.childCount !in 1..8 || holder.width != branch.width) continue
                    for (n in 0 until holder.childCount) {
                        val track = holder.getChildAt(n)
                        // Series SDK draws its own track on a plain View, not Android SeekBar.
                        if (track is ViewGroup || track.width != holder.width || track.height <= 0 ||
                            !track.javaClass.name.startsWith("com.dragon.read.component.seriessdk.ui.progressbarlayer.") ||
                            !track.javaClass.name.endsWith("SeekBar")) continue
                        if (progress != null) return
                        progress = branch
                        center = branch.top + holder.top + track.top + track.height / 2
                    }
                }
            }
        }
        val bar = progress ?: return
        val layer = bar.parent as ViewGroup
        shift(bar, minOf(0, line - center))
        // Preserve the native spacing between the episode strip, caption and side actions.
        // Full-screen layers own playback and gestures and must stay put.
        val dy = minOf(0, minOf(line, center) - separation - layer.height)
        for (i in 0 until layer.childCount) {
            val child = layer.getChildAt(i) as? ViewGroup ?: continue
            if (child !== bar && child.height > 0 && child.width > 0 &&
                child.top >= layer.height / 3 && child.bottom >= layer.height * 2 / 3)
                shift(child, dy)
        }
    }

    private fun shift(view: View, dy: Int) {
        if (dy == 0) return
        seen.add(view)
        val current = view.translationY
        val state = shifts.getOrPut(view) { Shift(current, current) }
        if (current != state.applied) state.base = current
        state.applied = state.base + dy
        if (current != state.applied) view.translationY = state.applied
    }

    private fun releaseUnseen() {
        shifts.entries.removeAll { (view, state) ->
            if (view in seen) return@removeAll false
            if (view.translationY == state.applied) view.translationY = state.base
            true
        }
        seen.clear()
    }

    fun restore() {
        viewport.restore()
        dirty = true
        seen.clear()
        releaseUnseen()
    }
}
