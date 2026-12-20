package io.github.offlineglass.hook.adapters.weread

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Home owns the fixed reservation; each vertical list owns its scrollable end inset.
 * Observe layout changes, including lazy pager mounts and native inset redispatch.
 * Never walk a list's items or change the window, a reader, or a detail fragment. */
internal class HomeViewport : ViewTreeObserver.OnGlobalLayoutListener, Runnable {
    private var home: WeReadBinding? = null
    private var observer: ViewTreeObserver? = null
    private var gap = 0
    private var selected: Int? = null
    private var scheduled = false
    private var outer: Reservation? = null

    // Only the bound home wrapper inside the swipe-back page may own this gap.
    private fun extendHome(binding: WeReadBinding) {
        val wrapper = binding.pager.parent as? ViewGroup ?: return
        val page = wrapper.parent as? ViewGroup ?: return
        val missing = page.height - wrapper.bottom
        if (missing <= 0 || wrapper.top != 0 || wrapper.width != page.width ||
            page.height != page.rootView.height || wrapper.parent !== page) return
        val insets = page.rootWindowInsets ?: return
        if (insets.isVisible(WindowInsets.Type.ime())) return
        val nav = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
        if (nav <= 0 || abs(missing - nav) > 1) return
        val lp = wrapper.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val reservation = when {
            lp.bottomMargin == missing -> Reservation(page, wrapper, missing, true)
            page.paddingBottom == missing -> Reservation(page, page, missing, false)
            else -> return
        }
        outer = reservation
        reservation.write(0)
    }
    private val reservations = mutableMapOf<ViewGroup, Reservation>()
    private val ends = mutableMapOf<ViewGroup, EndInset>()

    fun update(binding: WeReadBinding, clearance: Int) {
        val tab = binding.selected()
        if (binding === home && gap == clearance && selected == tab && observer?.isAlive == true) return
        if (binding !== home || observer?.isAlive != true) {
            restore()
            home = binding
            observer = binding.pager.viewTreeObserver.also { it.addOnGlobalLayoutListener(this) }
        }
        extendHome(binding)
        selected = tab
        gap = clearance
        refresh(binding)
    }

    override fun onGlobalLayout() {
        val binding = home ?: return
        if (!binding.active()) return
        extendHome(binding)
        if (scheduled) return
        scheduled = home?.pager?.postDelayed(this, 100L) == true
    }

    override fun run() {
        scheduled = false
        home?.takeIf { it.active() }?.let(::refresh)
    }

    private fun refresh(binding: WeReadBinding) {
        val pager = binding.pager
        val nativeHeight = binding.bar.height
        if (nativeHeight <= 0 || pager.height <= 0 || pager.width <= 0) return
        reservations.entries.removeAll { (view, value) ->
            if (view.isAttachedToWindow && value.page.parent === pager) false
            else { value.restore(); true }
        }
        ends.entries.removeAll { (list, value) ->
            if (list.isAttachedToWindow && value.page.parent === pager) false
            else { value.restore(); true }
        }
        for (i in 0 until pager.childCount) {
            val page = pager.getChildAt(i) as? ViewGroup ?: continue
            if (page.height != pager.height || page.width != pager.width || page.visibility != View.VISIBLE) continue
            val owner = when (page.entry()) {
                "discover_page", "personal_page" -> {
                    // RN refresh wrapper (match_parent) or constrained profile root (0dp).
                    val wrapper = page.uniqueChild<ViewGroup> {
                        val lp = it.layoutParams as? ViewGroup.MarginLayoutParams
                        lp != null && (lp.height == 0 || lp.height == ViewGroup.LayoutParams.MATCH_PARENT) &&
                            it.width == page.width && it.top == 0 &&
                            (reservations.containsKey(it) || lp.bottomMargin == nativeHeight &&
                                abs(page.height - it.bottom - nativeHeight) <= 1)
                    } ?: continue
                    reserve(page, wrapper, nativeHeight, margin = true)
                    wrapper
                }
                "shelf_page" -> {
                    val inner = page.named("shelf_inner_container") ?: continue
                    val scroller = inner.named("shelf_scroller") ?: continue
                    val body = scroller.uniqueChild<ViewGroup> { it.named("shelf_top_toolbar_layout") != null }
                        ?: continue
                    val shelf = body.named("shelf_top_toolbar_layout")?.named("shelf_viewpager") ?: continue
                    reserve(page, shelf, nativeHeight, margin = false)
                    shelf
                }
                else -> {
                    // This page has no id. Its direct pager and native 44dp inset identify it.
                    val browse = page.named("browse_viewpager") ?: continue
                    val inset = (44f * page.resources.displayMetrics.density).roundToInt()
                    if (browse.width != page.width || abs(page.height - browse.bottom - page.paddingBottom) > 1) continue
                    reserve(page, page, inset, margin = false)
                    browse
                }
            }
            // Avoid walking the offscreen RN trees during a scroll.
            if (page.right <= pager.scrollX || page.left >= pager.scrollX + pager.width) continue
            if (reservations.containsKey(owner) || reservations.containsKey(page)) {
                bindLists(page, owner, 0, 96)
            }
        }
    }

    private fun ViewGroup.named(name: String) = uniqueChild<ViewGroup> { it.entry() == name }

    private fun reserve(page: ViewGroup, view: ViewGroup, expected: Int, margin: Boolean) {
        val value = if (margin) (view.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin
            ?: return else view.paddingBottom
        if (value == 0 || abs(value - expected) > 1) return
        reservations[view] = Reservation(page, view, value, margin).also { it.write(0) }
    }

    // Follow only large viewport branches, stopping at the first vertical scroller.
    // The audiobook feed has two independent half-width columns, each with its own end.
    private fun bindLists(page: ViewGroup, parent: ViewGroup, depth: Int, remaining: Int): Int {
        if (depth > 12 || remaining <= 0) return remaining
        var budget = remaining
        for (i in 0 until parent.childCount) {
            if (--budget <= 0) break
            val child = parent.getChildAt(i) as? ViewGroup ?: continue
            if (child.visibility != View.VISIBLE || child.height < page.height / 2 ||
                child.width < page.width * .4f || child.bottom < parent.height - 1) continue
            if (child is ScrollView || child.isRecycler()) {
                // ViewPager2 also uses RecyclerView, but scrolls horizontally.
                if (child !is ScrollView && !child.canScrollVertically(1) && !child.canScrollVertically(-1) &&
                    (child.canScrollHorizontally(1) || child.canScrollHorizontally(-1))) {
                    budget = bindLists(page, child, depth + 1, budget)
                    continue
                }
                ends.getOrPut(child) { EndInset(page, child) }.applyGap(gap)
            } else budget = bindLists(page, child, depth + 1, budget)
        }
        return budget
    }

    private fun ViewGroup.isRecycler(): Boolean {
        var type: Class<*>? = javaClass
        while (type != null) {
            if (type.name == "androidx.recyclerview.widget.RecyclerView") return true
            type = type.superclass
        }
        return false
    }

    fun restore() {
        observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
        home?.pager?.removeCallbacks(this)
        scheduled = false
        observer = null
        home = null
        outer?.restore()
        outer = null
        ends.values.forEach { it.restore() }
        reservations.values.forEach { it.restore() }
        ends.clear()
        reservations.clear()
    }

    private class Reservation(val page: ViewGroup, val view: ViewGroup, val original: Int, val margin: Boolean) {
        fun write(value: Int) {
            if (margin) {
                val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
                lp.bottomMargin = value
                view.layoutParams = lp
            } else view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, value)
        }
        fun restore() {
            val current = if (margin) (view.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin
                else view.paddingBottom
            if (current == 0) write(original)
        }
    }

    private class EndInset(val page: ViewGroup, val list: ViewGroup) {
        private val originalClip = list.clipToPadding
        private var original = list.paddingBottom
        private var applied = original
        fun applyGap(gap: Int) {
            if (list.paddingBottom != applied) original = list.paddingBottom
            applied = maxOf(original, gap)
            if (list.clipToPadding) list.clipToPadding = false
            if (list.paddingBottom != applied) list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, applied)
        }
        fun restore() {
            if (list.paddingBottom == applied) list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, original)
            if (!list.clipToPadding) list.clipToPadding = originalClip
        }
    }
}
