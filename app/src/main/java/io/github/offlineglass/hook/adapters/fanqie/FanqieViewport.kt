package io.github.offlineglass.hook.adapters.fanqie

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ScrollView
import kotlin.math.abs

/** Only follow viewport-sized branches under the bound fragment container. The fixed
 * reservation can be on a refresh wrapper, shelf coordinator or Compose host. */
internal class FanqieViewport : ViewTreeObserver.OnGlobalLayoutListener, Runnable {
    private var binding: FanqieBinding? = null
    private var observer: ViewTreeObserver? = null
    private var pending = false
    private var clearance = 0
    private var selection: Int? = null
    private val margins = mutableMapOf<ViewGroup, Int>()
    private val padding = mutableMapOf<ViewGroup, Int>()
    private val ends = mutableMapOf<ViewGroup, End>()
    private val controls = FanqieFloatingControls()
    val video = FanqieVideoControls()
    private val channels = mutableSetOf<ViewGroup>()

    // NewBookMallFragment redispatches ViewParams after layout. Only its channel
    // wrappers own this padding, not the pager or the child refresh layout.
    private fun clearChannelInset(channel: ViewGroup, height: Int) {
        if (height > 0 && abs(channel.paddingBottom - height) <= 1) {
            padding[channel] = channel.paddingBottom
            channel.pad(0)
        }
    }

    fun update(home: FanqieBinding, gap: Int) {
        val index = home.selected()
        if (binding === home && observer?.isAlive == true && selection == index && gap == clearance) return
        if (binding !== home || observer?.isAlive != true) {
            restore()
            binding = home
            observer = home.pages.viewTreeObserver.also { it.addOnGlobalLayoutListener(this) }
        }
        selection = index
        clearance = gap
        refresh(home)
    }

    override fun onGlobalLayout() {
        video.invalidate()
        val home = binding ?: return
        for (channel in channels) {
            if (channel.isAttachedToWindow && channel.isShown) clearChannelInset(channel, home.frame.height)
        }
        if (!pending) pending = binding?.pages?.postDelayed(this, 100L) == true
    }

    override fun run() {
        pending = false
        binding?.takeIf { it.active() }?.let(::refresh)
    }

    private fun refresh(home: FanqieBinding) {
        val root = home.pages
        val h = home.frame.height
        if (h <= 0 || root.height < h * 4) return
        fun ViewGroup.stale() = !isAttachedToWindow ||
            generateSequence(parent) { it.parent }.take(22).none { it === root }
        margins.entries.removeAll { (v, n) -> v.stale().also { if (it) v.restoreMargin(n) } }
        padding.entries.removeAll { (v, n) -> v.stale().also { if (it && v.paddingBottom == 0) v.pad(n) } }
        ends.entries.removeAll { (v, end) -> v.stale().also { if (it) end.restore() } }

        controls.begin(root, clearance)
        channels.clear()
        if (selection?.let { home.tabs.getOrNull(it)?.title?.text?.toString() } == "短剧") {
            controls.finish()
            return
        }
        var budget = 192
        fun visit(parent: ViewGroup, depth: Int, expanded: Boolean, bookChannel: Boolean = false) {
            if (depth > 19 || budget <= 0) return
            if (parent.javaClass.name == "com.dragon.read.component.shortvideo.impl.feedtab.PullToRefreshDetectLayout") return
            controls.inspect(parent)
            if (parent.javaClass.name == "com.dragon.read.component.biz.impl.ui.global.InterceptSelectViewPager" &&
                (parent.parent?.parent as? View)?.javaClass?.name ==
                    "com.dragon.read.component.biz.impl.bookmall.widge.BookMallCoordinatorLayout") {
                for (index in 0 until minOf(parent.childCount, 12)) {
                    val channel = parent.getChildAt(index) as? ViewGroup ?: continue
                    if (channel.width != parent.width || channel.height != parent.height ||
                        channel.childCount !in 1..20) continue
                    val refresh = (0 until channel.childCount).map(channel::getChildAt).singleOrNull {
                        it.javaClass.name == "com.dragon.read.widget.refresh.SuperSwipeRefreshLayout"
                    } ?: continue
                    if (refresh.width != channel.width || refresh.height < channel.height / 2) continue
                    channels.add(channel)
                    clearChannelInset(channel, h)
                }
            }
            for (i in 0 until parent.childCount) {
                if (--budget < 0) return
                val child = parent.getChildAt(i) as? ViewGroup ?: continue
                if (child.visibility != View.VISIBLE || child.width != root.width ||
                    child.height < root.height / 2 || child.right <= parent.scrollX ||
                    child.left >= parent.scrollX + parent.width) continue
                val gap = parent.height - child.bottom
                val lp = child.layoutParams as? ViewGroup.MarginLayoutParams
                if (parent in channels && padding.containsKey(parent) && abs(gap - h) <= 1) {
                    // Allow one layout for the new channel bounds to reach its child.
                    continue
                } else if (!expanded && abs(gap - h) <= 1) {
                    when {
                        lp != null && abs(lp.bottomMargin - h) <= 1 -> {
                            margins[child] = lp.bottomMargin
                            lp.bottomMargin = 0
                            child.layoutParams = lp
                        }
                        parent !== root && abs(parent.paddingBottom - h) <= 1 -> {
                            padding[parent] = parent.paddingBottom
                            parent.pad(0)
                        }
                        else -> continue
                    }
                } else if (gap > 1) continue
                val reserved = expanded || margins.containsKey(child) || padding.containsKey(parent)
                val book = bookChannel || parent in channels
                val list = child is ScrollView || generateSequence<Class<*>>(child.javaClass) { it.superclass }
                    .any { it.name == "androidx.recyclerview.widget.RecyclerView" ||
                        it.name == "androidx.core.widget.NestedScrollView" }
                if (book && child.javaClass.name == "com.dragon.read.widget.nestedrecycler.ChildRecyclerView") {
                    ends.getOrPut(child) { End(child) }.apply(clearance)
                } else if (book && list && parent.javaClass.name != "androidx.viewpager2.widget.ViewPager2") {
                    // The outer RecyclerView hands off vertical scrolling to a full-height
                    // nested page. Padding it scrolls the entire page up by `clearance`.
                    // Even before that page mounts, never install an end inset here.
                    if (child.childCount !in 1..32) continue
                    val page = (0 until child.childCount).asSequence().map(child::getChildAt)
                        .filterIsInstance<ViewGroup>().singleOrNull {
                            it.javaClass.name == "com.dragon.read.widget.nestedrecycler.NestedChildLayout" &&
                                it.visibility == View.VISIBLE && it.width == child.width && it.height == child.height
                        } ?: continue
                    visit(page, depth + 2, reserved, true)
                } else if (book) {
                    visit(child, depth + 1, reserved, true)
                } else if (list && (child.canScrollVertically(1) || child.canScrollVertically(-1))) {
                    if (reserved || child.paddingBottom == h || ends.containsKey(child)) {
                        ends.getOrPut(child) { End(child) }.apply(clearance)
                    }
                } else if (!list || child.canScrollHorizontally(1) || child.canScrollHorizontally(-1) ||
                    parent.javaClass.name == "androidx.viewpager2.widget.ViewPager2") {
                    visit(child, depth + 1, reserved)
                }
            }
        }
        visit(root, 0, false)
        controls.finish()
    }

    fun restore() {
        video.restore()
        observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
        binding?.pages?.removeCallbacks(this)
        observer = null
        binding = null
        pending = false
        channels.clear()
        controls.finish()
        margins.forEach { (v, n) -> v.restoreMargin(n) }
        padding.forEach { (v, n) -> if (v.paddingBottom == 0) v.pad(n) }
        ends.values.forEach { it.restore() }
        margins.clear()
        padding.clear()
        ends.clear()
    }

    private fun ViewGroup.restoreMargin(value: Int) {
        val lp = layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (lp.bottomMargin != 0) return
        lp.bottomMargin = value
        layoutParams = lp
    }

    private inner class End(val list: ViewGroup) {
        private var original = list.paddingBottom
        private val clip = list.clipToPadding
        private var applied = original
        fun apply(gap: Int) {
            if (list.paddingBottom != applied) original = list.paddingBottom
            applied = maxOf(original, gap)
            if (list.clipToPadding) list.clipToPadding = false
            if (list.paddingBottom != applied) list.pad(applied)
        }
        fun restore() {
            if (list.paddingBottom == applied) list.pad(original)
            if (!list.clipToPadding) list.clipToPadding = clip
        }
    }

    private fun ViewGroup.pad(bottom: Int) = setPadding(paddingLeft, paddingTop, paddingRight, bottom)
}
