package io.github.offlineglass.hook.adapters.xhs

import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import kotlin.math.roundToInt

/** Inline actions belong to one feed item. Keep the native row and its touch targets intact. */
internal class XhsVideoActionRow private constructor(
    val player: View,
    private val item: ViewGroup,
    private val content: ViewGroup,
    private val layer: ViewGroup,
    private val host: FrameLayout,
    private val row: ViewGroup,
    val comment: ViewGroup,
    private val actions: LinearLayout,
    private val buttons: List<ViewGroup>,
    private val labels: List<TextView>,
) {
    private val capsule = RectF()
    private val artwork = ArrayList<XhsVerticalButtonSkin>(3)
    private val originals = LinkedHashMap<View, Rect>()
    private var stacked = false
    private val lastCount get() = labels.last()
    private class Plates(host: View) : FrameLayout(host.context), AdapterOwnedOverlay {
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            clipChildren = false
            clipToPadding = false
        }
        override fun dispatchTouchEvent(event: android.view.MotionEvent) = false
    }
    private val plates by lazy(LazyThreadSafetyMode.NONE) { Plates(host) }
    val left by lazy(LazyThreadSafetyMode.NONE) { View(host.context) }
    val right by lazy(LazyThreadSafetyMode.NONE) { View(host.context) }
    private val backgrounds = HashMap<View, Drawable>()
    private val clipping by lazy(LazyThreadSafetyMode.NONE) {
        listOf(item, content, layer, host, row, actions).associateWith { it.clipChildren }
    }
    private val paddingClips = HashSet<ViewGroup>()
    private var mounted = false

    private fun clear(view: View) {
        val background = view.background ?: return
        backgrounds[view] = background
        view.background = null
    }

    private fun mount() {
        mounted = true
        clipping.keys.forEach { it.clipChildren = false }
        plates.addView(left, FrameLayout.LayoutParams(0, 0))
        plates.addView(right, FrameLayout.LayoutParams(0, 0))
        host.addView(plates, 0, FrameLayout.LayoutParams(-1, -1))
        buttons.forEachIndexed { i, target ->
            XhsVerticalButtonSkin.create(target, capsule, i)?.let(artwork::add)
        }
        if (artwork.size != buttons.size) artwork.clear()
        // Only the paired, non-interactive edge gradients in this item's chrome.
        for (chrome in content.visibleGroups()) {
            if (chrome === layer || chrome.height != content.height || chrome.width != content.width) continue
            val masks = chrome.visibleChildren().filter {
                it.javaClass == View::class.java && !it.isClickable && it.width == chrome.width &&
                    it.height in 1..chrome.height / 2 && it.background is GradientDrawable
            }
            val top = masks.singleOrNull { it.top == 0 } ?: continue
            val bottom = masks.singleOrNull { it.bottom == chrome.height } ?: continue
            clear(top)
            clear(bottom)
        }
    }

    // Change touch bounds and visual bounds together. Preserve the native icon's
    // measured animation canvas even when its new hit target is much narrower.
    private fun bounds(view: View, x: Int, y: Int, end: Int, bottom: Int) {
        if (view.left == x && view.top == y && view.right == end && view.bottom == bottom) return
        originals.getOrPut(view) { Rect(view.left, view.top, view.right, view.bottom) }
        view.left = x
        view.right = end
        view.top = y
        view.bottom = bottom
    }

    private fun stack(slot: View): Boolean {
        if (artwork.isEmpty()) return false
        val now = SystemClock.uptimeMillis()
        artwork.forEach { it.refresh(now) }
        if (artwork.any { !it.hasGlyph }) return false
        val density = item.resources.displayMetrics.density
        val side = xhsDefaultSidePx(density)
        val available = item.height - host.top
        val height = minOf((48f * density).roundToInt(), available)
        val y = minOf((4f * density).roundToInt(), (available - height) / 2)
        val end = row.width - side
        val gap = (16f * density).roundToInt()
        val width = minOf((140f * density).roundToInt(), (end - side - gap) / 2)
        val start = end - width
        val inputWidth = start - gap - side
        if (width < height * 2 || inputWidth <= 0 || height <= 0) return false
        val outerHeight = maxOf(host.measuredHeight, y + height)
        bounds(host, host.left, host.top, host.right, host.top + outerHeight)
        bounds(row, 0, 0, host.width, outerHeight)
        bounds(slot, side, y, side + inputWidth, y + height)
        val inset = minOf((8f * density).roundToInt(), inputWidth / 8)
        val top = (height - comment.height) / 2
        bounds(comment, inset, top, inputWidth - inset, top + comment.height)
        bounds(actions, start, y, end, y + height)
        if (capsule.width() != width.toFloat() || capsule.height() != height.toFloat()) {
            capsule.set(0f, 0f, width.toFloat(), height.toFloat())
            artwork.forEach { it.invalidateSelf() }
        }
        for (i in buttons.indices) {
            bounds(buttons[i], width * i / 3, 0, width * (i + 1) / 3, height)
            artwork[i].activate()
        }
        place(left, side, y, side + inputWidth, height)
        place(right, start, y, end, height)
        return true
    }

    fun sync(): Boolean {
        if (!row.isShown || !comment.isShown || !actions.isShown || !lastCount.isShown ||
            player.parent !== layer || layer.parent !== content || content.parent !== item ||
            host.parent !== item || row.parent !== host || actions.parent !== row ||
            comment.parent?.parent !== row || lastCount.parent?.parent !== actions ||
            artwork.any { !it.isBound } || buttons.any { it.parent !== actions || !it.isShown }) return false
        val slot = comment.parent as View
        if (comment.height <= 0) return false
        if (!mounted) mount()
        if (stack(slot)) stacked = true
        else {
            if (stacked) return false
            // Keep the original horizontal arrangement until all three glyphs are available.
            val end = actions.left + (lastCount.parent as View).left + lastCount.right
            val gap = actions.left - slot.left - comment.right
            val pad = minOf((row.width - end) / 2, gap * 2 / 3, slot.left + comment.left)
            val y = row.top + slot.top + comment.top
            if (pad <= 0 || y < 0 || y + comment.height > host.height) return false
            place(left, row.left + pad, y, row.left + slot.left + comment.right, comment.height)
            place(right, row.left + actions.left - pad, y, row.left + end + pad, comment.height)
        }
        // Android clips padded parents separately from clipChildren. Keep the native
        // navigation inset for touch/layout, allow the video to paint through it.
        allowBottomInset(item)
        allowBottomInset(content)
        allowBottomInset(layer)
        // The content parent also positions the seek bar and metadata. Never resize it.
        // Re-measure just the native player when the app resets its shorter viewport.
        if (player.height != item.height || player.top != 0) {
            player.measure(exact(player.width), exact(item.height))
            player.layout(player.left, 0, player.right, item.height)
        }
        clear(host)
        clear(row)
        clear(comment)
        plates.alpha = row.alpha
        plates.translationX = row.translationX
        plates.translationY = row.translationY
        if (plates.width != host.width || plates.height != host.height) {
            plates.measure(exact(host.width), exact(host.height))
            plates.layout(0, 0, host.width, host.height)
        }
        return true
    }

    private fun allowBottomInset(parent: ViewGroup) {
        if (parent.paddingBottom > 0 && parent.clipToPadding) {
            paddingClips.add(parent)
            parent.clipToPadding = false
        }
    }

    private fun place(view: View, x: Int, y: Int, end: Int, height: Int) {
        if (view.left == x && view.top == y && view.right == end && view.height == height) return
        val params = view.layoutParams as FrameLayout.LayoutParams
        params.leftMargin = x
        params.topMargin = y
        params.width = end - x
        params.height = height
        view.measure(exact(params.width), exact(params.height))
        view.layout(x, y, end, y + params.height)
    }

    fun release() {
        if (!mounted) return
        artwork.forEach { it.restore() }
        artwork.clear()
        originals.forEach { (target, rect) ->
            target.left = rect.left
            target.top = rect.top
            target.right = rect.right
            target.bottom = rect.bottom
        }
        originals.clear()
        stacked = false
        host.removeView(plates)
        plates.removeView(left)
        plates.removeView(right)
        clipping.forEach { (view, clip) -> view.clipChildren = clip }
        paddingClips.forEach { it.clipToPadding = true }
        paddingClips.clear()
        backgrounds.forEach { (view, drawable) -> if (view.background == null) view.background = drawable }
        backgrounds.clear()
        player.requestLayout()
        mounted = false
    }

    companion object {
        private fun exact(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        private fun ViewGroup.visibleChildren(): List<View> =
            if (childCount > 32) emptyList() else List(childCount, ::getChildAt).filter {
                it.visibility == View.VISIBLE && it !is AdapterOwnedOverlay && it.width > 0 && it.height > 0
            }
        private fun ViewGroup.visibleGroups() = visibleChildren().filterIsInstance<ViewGroup>()
        private fun iconAndLabel(group: ViewGroup): TextView? {
            val children = group.visibleChildren()
            if (children.filterIsInstance<ImageView>().size != 1) return null
            return children.filterIsInstance<TextView>().singleOrNull()
        }

        fun find(player: View, item: ViewGroup, content: ViewGroup, layer: ViewGroup,
                 current: XhsVideoActionRow?): XhsVideoActionRow? {
            if (content.top != 0 || layer.top != 0 || player.width < item.width * .9f ||
                content.height < item.height * .7f || content.height >= item.height) return null
            val host = item.visibleGroups().filterIsInstance<FrameLayout>().singleOrNull {
                it.top == content.bottom && it.width == item.width && it.bottom <= item.height
            } ?: return null
            val row = host.visibleGroups().singleOrNull { it.width == host.width && it.height == host.height }
                ?: return null
            val groups = row.visibleGroups()
            val actions = groups.filterIsInstance<LinearLayout>().singleOrNull {
                it.orientation == LinearLayout.HORIZONTAL && it.visibleChildren().size == 3
            } ?: return null
            val buttons = actions.visibleGroups()
            if (buttons.size != 3 || buttons.any { !it.isClickable }) return null
            val labels = buttons.map { iconAndLabel(it) ?: return null }
            val slot = groups.singleOrNull { it.isClickable && it.right <= actions.left } ?: return null
            val comment = slot.visibleGroups().singleOrNull { iconAndLabel(it) != null } ?: return null
            if (current != null && current.player === player && current.item === item &&
                current.content === content && current.layer === layer && current.host === host &&
                current.row === row && current.comment === comment && current.actions === actions &&
                current.buttons == buttons && current.labels == labels && current.artwork.all { it.isBound }) return current
            return XhsVideoActionRow(player, item, content, layer, host, row, comment, actions, buttons, labels)
        }
    }
}
