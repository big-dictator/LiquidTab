package io.github.offlineglass.hook.adapters.instagram

import android.util.SparseArray
import android.view.View
import android.view.ViewGroup

/** The decoder has one owner, but both attached pages must be laid out before a swipe settles. */
internal class InstagramReelsControls {
    private class Offset(var native: Float, var applied: Float, var generation: Long)

    private val offsets = java.util.IdentityHashMap<View, Offset>()
    private val names = SparseArray<String>()
    private val location = IntArray(2)
    private var generation = 0L
    private var lastFailure: String? = null

    private fun View.resource(): String {
        if (id <= 0) return ""
        return names[id] ?: runCatching { resources.getResourceEntryName(id) }.getOrDefault("").also {
            if (names.size() < 128) names.put(id, it)
        }
    }

    // Follow only the tab slots. A first mount or a replaced pager must not wait for the
    // decoder poll, and offscreen media subtrees are never traversed to find controls.
    private fun viewer(wrapper: ViewGroup): ViewGroup? {
        val tabs = wrapper.group("swipeable_tab_view_pager")
            ?.group("swipeable_nav_view_pager_inner_recycler_view") ?: return null
        if (tabs.childCount !in 1..8) return null
        var found: ViewGroup? = null
        for (index in 0 until tabs.childCount) {
            val slot = tabs.getChildAt(index) as? ViewGroup ?: continue
            val pager = slot.group("layout_container_swipeable")?.group("root_clips_layout")
                ?.group("clips_linear_layout_container")?.group("gesture_manager")
                ?.group("clips_viewer_container")?.group("clips_swipe_refresh_container")
                ?.group("clips_viewer_view_pager") ?: continue
            if (found != null) {
                report("ambiguous clips pager")
                return null
            }
            found = pager
        }
        return found
    }

    private fun ViewGroup.group(name: String) = uniqueChild(name) as? ViewGroup

    fun update(host: View, wrapper: ViewGroup?) {
        val pager = wrapper?.let(::viewer)
        val viewport = pager?.takeIf { it.childCount == 1 }?.getChildAt(0) as? ViewGroup
        if (viewport == null || viewport.height <= 0 ||
            viewport.childCount !in 1..8 || !viewport.isAttachedToWindow || host.height <= 0) {
            clear()
            return
        }
        // Window coordinates of a moving item include the swipe delta. Only the stationary
        // viewport and the glass bar define the reserved space at the foot of every page.
        viewport.getLocationInWindow(location)
        val bottom = location[1] + viewport.height
        host.getLocationInWindow(location)
        val lift = (bottom - location[1] + 8f * host.resources.displayMetrics.density)
            .coerceIn(0f, viewport.height * .3f)
        generation++
        for (index in 0 until viewport.childCount) {
            val item = viewport.getChildAt(index) as? ViewGroup ?: continue
            if (item.childCount != 1) continue
            val page = item.getChildAt(0) as? ViewGroup ?: continue
            bindPage(page, lift)
        }
        if (offsets.values.any { it.generation == generation }) {
            wrapper.uniqueChild("clips_expanded_touch_view")?.let { applyLift(it, lift) }
        }
        val iterator = offsets.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.generation != generation) {
                restore(entry.key, entry.value)
                iterator.remove()
            }
        }
    }

    private fun ViewGroup.uniqueChild(name: String): View? {
        if (childCount > 48) return null
        var match: View? = null
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.id <= 0 || child.resource() != name) continue
            if (match != null) {
                report("duplicate $name")
                return null
            }
            match = child
        }
        return match
    }

    // Litho mounts the overlay, author, rail and scrubber independently, including while
    // scrolling without another layout pass. Inspect only their shallow structural slots.
    private fun bindPage(page: ViewGroup, lift: Float) {
        if (page.childCount !in 2..12 || page.uniqueChild("clips_media_component") == null) return
        var overlay: ViewGroup? = null
        for (i in 0 until page.childCount) {
            val child = page.getChildAt(i) as? ViewGroup ?: continue
            if (child.uniqueChild("clips_touchable_background") == null) continue
            if (overlay != null) return report("ambiguous clips overlay")
            overlay = child
        }
        val layer = overlay ?: return
        if (layer.childCount > 24) return report("clips overlay exceeds child budget")
        var info: View? = null
        var rail: View? = null
        var scrubber: View? = null
        for (i in 0 until layer.childCount) {
            val branch = layer.getChildAt(i) as? ViewGroup ?: continue
            if (branch.childCount > 24) continue
            for (j in 0 until branch.childCount) {
                val child = branch.getChildAt(j)
                when (child.resource()) {
                    "clips_media_info_component" -> {
                        if (info != null) return report("duplicate clips info")
                        info = child
                    }
                    "clips_ufi_component" -> {
                        if (rail != null) return report("duplicate clips rail")
                        rail = child
                    }
                    "" -> if (child is ViewGroup && child.childCount <= 16) {
                        for (k in 0 until child.childCount) {
                            val nested = child.getChildAt(k)
                            when (nested.resource()) {
                                "clips_media_info_component" -> {
                                    if (info != null) return report("duplicate nested clips info")
                                    info = nested
                                }
                                "clips_ufi_component" -> {
                                    if (rail != null) return report("duplicate nested clips rail")
                                    rail = nested
                                }
                                "scrubber" -> if (branch.height < page.height / 2) {
                                    if (scrubber != null) return report("duplicate scrubber")
                                    scrubber = branch
                                }
                            }
                        }
                    }
                }
            }
        }
        if (info != null && rail != null && info.parent !== rail.parent) return report("split clips row")
        // A survey or call-to-action can occupy its own full-width slot immediately
        // below both columns. It shares their baseline but has no stable resource ID.
        if (info != null && rail != null && info.bottom == rail.bottom) {
            val row = info.parent as? ViewGroup
            if (row != null && row.width == page.width && info.bottom > row.height / 2) {
                var footer: View? = null
                for (i in 0 until row.childCount) {
                    val slot = row.getChildAt(i) as? ViewGroup ?: continue
                    if (slot.top != info.bottom || slot.left != 0 || slot.width != row.width ||
                        slot.height <= 0 || slot.bottom > row.height || slot.childCount == 0) continue
                    if (footer != null) return report("ambiguous clips footer")
                    footer = slot
                }
                footer?.let { applyLift(it, lift) }
            }
        }
        info?.let { applyLift(it, lift) }
        rail?.let { applyLift(it, lift) }
        scrubber?.let { applyLift(it, lift) }
    }

    private fun applyLift(view: View, lift: Float) {
        val state = offsets.getOrPut(view) { Offset(view.translationY, view.translationY, generation) }
        state.generation = generation
        if (view.translationY != state.applied) state.native = view.translationY
        state.applied = state.native - lift
        if (view.translationY != state.applied) view.translationY = state.applied
    }

    private fun report(reason: String) {
        if (lastFailure != reason) android.util.Log.i("LiquidTabInstagram", reason)
        lastFailure = reason
    }

    private fun restore(view: View, state: Offset) {
        if (view.translationY == state.applied) view.translationY = state.native
    }

    fun clear() {
        offsets.forEach { (view, state) -> restore(view, state) }
        offsets.clear()
    }
}
