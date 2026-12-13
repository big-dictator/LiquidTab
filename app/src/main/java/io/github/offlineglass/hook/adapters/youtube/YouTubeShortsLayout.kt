package io.github.offlineglass.hook.adapters.youtube

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Removes Shorts' reserved footer space without lifting the decoder layer. */
internal class YouTubeShortsLayout {
    private var page: ViewGroup? = null
    var player: ViewGroup? = null
        private set
    private var pager: ViewGroup? = null
    private var nextProbe = 0L
    private val bottomScrims = LinkedHashMap<View, Drawable>()
    private val pending = ArrayDeque<ViewGroup>()
    private var pageBaseMargin = 0
    private var extension = 0
    private var lastScan = 0L
    private val clips = LinkedHashMap<ViewGroup, Pair<Boolean, Boolean>>()
    private val paddings = LinkedHashMap<View, Int>()
    private val controls = LinkedHashMap<View, ControlBaseline>()
    private val location = IntArray(2)
    private val parentLocation = IntArray(2)

    private fun ViewGroup.uniqueChild(name: String): ViewGroup? {
        var found: ViewGroup? = null
        for (index in 0 until childCount) {
            val child = getChildAt(index) as? ViewGroup ?: continue
            if (AdapterNavigationSearch.resourceEntryName(child) != name) continue
            if (found != null) return null
            found = child
        }
        return found
    }

    // The player and the swipe container are siblings. The recycler contains
    // controls and thumbnails, not the decoder that supplies the glass.
    private fun bind(root: ViewGroup): ViewGroup? {
        val current = page
        if (current != null && current.rootView === root && current.isShown &&
            player?.parent === current && pager?.isShown == true &&
            pager?.parent?.parent === current) return current
        if (current != null) restore()
        val now = android.os.SystemClock.uptimeMillis()
        if (now < nextProbe) return null
        nextProbe = now + 200L
        var candidate: ViewGroup? = null
        var remaining = 1024
        pending.add(root)
        try {
            while (pending.isNotEmpty()) {
                val group = pending.removeFirst()
                if (group.visibility != View.VISIBLE || group is GlassHostLayout || group.alpha <= 0f) continue
                if (AdapterNavigationSearch.resourceEntryName(group) == "reel_watch_fragment_root") {
                    if (candidate != null) return null
                    candidate = group
                    continue
                }
                for (index in 0 until group.childCount) {
                    val child = group.getChildAt(index) as? ViewGroup ?: continue
                    if (--remaining < 0) return null
                    pending.add(child)
                }
            }
        } finally {
            pending.clear()
        }
        val found = candidate ?: return null
        val recycler = found.uniqueChild("reel_watch_refresher")?.uniqueChild("reel_recycler") ?: return null
        val decoderOwner = found.uniqueChild("reel_watch_player") ?: return null
        if (!recycler.isShown || found.width <= 0 || found.height <= 0) return null
        page = found
        player = decoderOwner
        pager = recycler
        pageBaseMargin = (found.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
        XposedBridge.log("[OfflineGlass][YouTubeLayout] Shorts root=${found.width}x${found.height}")
        return found
    }

    fun update(host: GlassHostLayout, active: Boolean) {
        if (!active) {
            if (page != null) restore()
            return
        }
        val content = host.parent as? ViewGroup ?: return
        val shorts = bind(host.rootView as? ViewGroup ?: return) ?: return
        // Only the active Shorts pane owns this native navigation reservation.
        var paddingChanged = false
        for (view in ancestors(shorts)) {
            if (view.id == android.R.id.content) break
            if (AdapterNavigationSearch.resourceEntryName(view) == "pane_fragment_container" &&
                view.paddingBottom > 0) {
                paddings[view] = view.paddingBottom
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, 0)
                paddingChanged = true
            }
        }
        if (paddingChanged) return // Recompute the remaining system inset after native relayout.
        content.getLocationInWindow(parentLocation)
        shorts.getLocationInWindow(location)
        // Measure the unextended bottom, so the adjustment does not accumulate
        // or alternate between zero and the old footer height after relayout.
        val contentBottom = parentLocation[1] + content.height
        val naturalBottom = location[1] + shorts.height - extension
        val deficit = (contentBottom - naturalBottom).coerceIn(0, (content.height * 0.25f).toInt())
        val params = shorts.layoutParams as? ViewGroup.MarginLayoutParams
        if (params != null && (deficit != extension || params.bottomMargin != pageBaseMargin - deficit)) {
            extension = deficit
            params.bottomMargin = pageBaseMargin - extension
            shorts.layoutParams = params
        }
        // Only app-content ancestors are opened. DecorView/window outlines are
        // untouched, preserving freeform-window corners.
        var ancestor: ViewGroup? = shorts
        while (ancestor != null) {
            val group = ancestor
            clips.getOrPut(group) { group.clipChildren to group.clipToPadding }
            group.clipChildren = false
            group.clipToPadding = false
            if (group === content || group.id == android.R.id.content) break
            ancestor = group.parent as? ViewGroup
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastScan >= 200L) {
            lastScan = now
            scanControls(shorts)
        }
        // Use the resting layout coordinate. getLocationInWindow(host) includes
        // its exit scale/translation and would make the controls follow it.
        val safeBottom = parentLocation[1] + host.top - (8f * host.resources.displayMetrics.density).roundToInt()
        shorts.getLocationInWindow(location)
        val controlInset = (location[1] + shorts.height - safeBottom)
            .coerceIn(0, shorts.height / 2)
        for ((view, baseline) in controls.toMap()) {
            if (!view.isAttachedToWindow) {
                controls.remove(view)
                continue
            }
            val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
            when (baseline.mode) {
                Mode.CONTROL_LAYER -> {
                    // Full-size interaction layer, excluding the video/snapshot.
                    // Its native bottom-aligned descendants reflow above the bar.
                    // Pager items move vertically during a swipe. Reserve the
                    // same distance in every item; using each item's window Y
                    // would collapse the offscreen next item as it approaches.
                    val margin = maxOf(baseline.margin, controlInset)
                    if (lp.bottomMargin != margin) {
                        lp.bottomMargin = margin
                        view.layoutParams = lp
                    }
                }
                Mode.BOTTOM_CONTROL -> {
                    val expected = baseline.translation + baseline.appliedShift
                    if (abs(view.translationY - expected) > 0.5f) {
                        // Native progress/seek layout may replace its translation.
                        // Treat that as a fresh base instead of subtracting our
                        // old shift from an already reset native coordinate.
                        baseline.translation = view.translationY
                        baseline.appliedShift = 0f
                    }
                    view.getLocationInWindow(location)
                    val unshiftedBottom = location[1] + view.height - baseline.appliedShift
                    val wanted = -(unshiftedBottom - safeBottom).coerceAtLeast(0f)
                    if (abs(view.translationY - (baseline.translation + wanted)) > 0.5f) {
                        baseline.appliedShift = wanted
                        view.translationY = baseline.translation + wanted
                    }
                }
            }
        }
    }

    // The vertical fade has a solid continuation. Both pieces belong to the
    // overlay, including when it is nested under an already raised control.
    private fun scanControls(root: ViewGroup) {
        val iterator = bottomScrims.iterator()
        while (iterator.hasNext()) {
            val (view, original) = iterator.next()
            if (!view.isAttachedToWindow || ancestors(view).none { it === root }) {
                if (view.background == null) view.background = original
                iterator.remove()
            }
        }
        var remaining = 1536
        fun visit(view: View, depth: Int, raised: Boolean, owner: String?) {
            if (depth > 28 || --remaining < 0) return
            val id = AdapterNavigationSearch.resourceEntryName(view)
            if (view !is ViewGroup && !view.isClickable && !view.isFocusable &&
                view.background != null && isBottomScrim(owner, id)) {
                bottomScrims[view] = view.background
                view.background = null
            }
            // Nested controls already move with the raised interaction layer.
            // Still visit their children for decorative backgrounds.
            val mode = if (raised) null else when (id) {
                "reel_video_interactions", "reel_player_page_content" -> Mode.CONTROL_LAYER
                "reel_progress_bar", "reel_player_footer_container", "time_bar_reference_view",
                "reel_clear_mode_exit_button", "reel_speedmaster_edu_container" -> Mode.BOTTOM_CONTROL
                else -> null
            }
            if (mode != null) {
                val lp = view.layoutParams as? ViewGroup.MarginLayoutParams
                if (lp != null) controls.getOrPut(view) {
                    ControlBaseline(lp.bottomMargin, view.translationY, mode)
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    if (remaining <= 0) break
                    visit(view.getChildAt(index), depth + 1, raised || mode == Mode.CONTROL_LAYER, id)
                }
            }
        }
        visit(root, 0, false, null)
    }

    private fun isBottomScrim(owner: String?, id: String?): Boolean = when (owner) {
        "reel_player_overlay_v2_scrims" -> id == "reel_scrim_bottom"
        "reel_player_overlay_v2_scrims_vertical" ->
            id == "reel_scrim_vertical_bottom_gradient" || id == "reel_scrim_vertical_bottom_static" ||
                id == "reel_scrim_shorts_while_bottom_gradient"
        "reel_player_overlay_container" -> id == "reel_scrim_shorts_while_bottom_gradient"
        else -> false
    }

    fun restore() {
        page?.let { view ->
            (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                if (lp.bottomMargin == pageBaseMargin - extension) {
                    lp.bottomMargin = pageBaseMargin
                    view.layoutParams = lp
                }
            }
        }
        for ((view, baseline) in controls) {
            (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.bottomMargin = baseline.margin
                view.layoutParams = lp
            }
            if (baseline.mode == Mode.BOTTOM_CONTROL) view.translationY = baseline.translation
        }
        for ((view, baseline) in clips) {
            view.clipChildren = baseline.first
            view.clipToPadding = baseline.second
        }
        for ((view, bottom) in paddings) {
            if (view.paddingBottom == 0) view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, bottom)
        }
        for ((view, original) in bottomScrims) {
            if (view.background == null) view.background = original
        }
        bottomScrims.clear()
        page = null
        player = null
        pager = null
        nextProbe = 0L
        extension = 0
        lastScan = 0L
        controls.clear()
        clips.clear()
        paddings.clear()
    }

    private fun ancestors(view: View?): Sequence<ViewGroup> = sequence {
        var current = view
        var depth = 0
        while (current != null && depth++ < 40) {
            if (current is ViewGroup) yield(current)
            current = current.parent as? View
        }
    }

    private enum class Mode { CONTROL_LAYER, BOTTOM_CONTROL }
    private data class ControlBaseline(val margin: Int, var translation: Float, val mode: Mode,
                                       var appliedShift: Float = 0f)
}
