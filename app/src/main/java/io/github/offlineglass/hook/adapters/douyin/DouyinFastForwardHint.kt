package io.github.offlineglass.hook.adapters.douyin

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** The speed hint is a native full-width footer inside an inset video overlay. */
internal class DouyinFastForwardHint {
    private data class Clipping(val children: Boolean, val padding: Boolean, val outline: Boolean)
    private data class Binding(
        val footer: ViewGroup,
        var nativeFooterY: Float,
        var appliedFooterY: Float,
    )

    private val clipping = LinkedHashMap<ViewGroup, Clipping>()
    private val visible = Rect()
    private val position = IntArray(2)
    private var binding: Binding? = null

    fun match(view: View, root: View): ViewGroup? {
        val footer = view as? ViewGroup ?: return null
        if (!footer.isShown || footer.alpha <= .01f || footer.width < root.width * .9f ||
            footer.height !in 1..(root.height / 5)
        ) return null
        val row = row(footer) ?: return null
        if (row.height <= 0 || !footer.getGlobalVisibleRect(visible) ||
            visible.width() < root.width * .9f || visible.bottom < root.height / 2
        ) return null
        return footer
    }

    private fun row(footer: ViewGroup): LinearLayout? {
        var candidate: View? = null
        for (index in 0 until footer.childCount) {
            val child = footer.getChildAt(index)
            if (!child.isShown || child.width <= 0) continue
            if (candidate != null) return null
            candidate = child
        }
        val row = candidate as? LinearLayout ?: return null
        if (row.orientation != LinearLayout.HORIZONTAL) return null
        var icon: ImageView? = null
        var caption: TextView? = null
        for (index in 0 until row.childCount) {
            val child = row.getChildAt(index)
            if (!child.isShown || child.width <= 0 || child.height <= 0) continue
            when {
                child is ImageView && icon == null -> icon = child
                child is TextView && caption == null -> caption = child
                else -> return null
            }
        }
        if (icon == null || caption == null || icon.right > caption.left) return null
        val text = caption.text
        val description = caption.contentDescription
        val saysPlaybackSpeed = text.contains("倍速") || description?.contains("倍速") == true
        val saysHold = text.contains("松手") || text.contains("锁定") || text.contains("快进") || text.contains("播放中")
        return row.takeIf { saysPlaybackSpeed && saysHold }
    }

    fun update(footer: ViewGroup?, root: ViewGroup) {
        if (footer == null) {
            restore()
            return
        }
        if (row(footer) == null) return restore()
        val old = binding
        val active = if (old?.footer === footer) old else {
            restore()
            Binding(footer, footer.translationY, footer.translationY)
                .also { binding = it }
        }

        if (footer.translationY != active.appliedFooterY) active.nativeFooterY = footer.translationY
        root.getLocationOnScreen(position)
        val screenBottom = position[1] + root.height
        footer.getLocationOnScreen(position)
        val nativeBottom = position[1] + footer.height + active.nativeFooterY - footer.translationY
        val offset = screenBottom - nativeBottom
        if (abs(offset) > root.height / 3f) return restore()

        if (offset > 0f) {
            // Release clipping only inside the inset overlay. The full-height
            // video page continues to clip adjacent pages while swiping.
            var parent = footer.parent as? ViewGroup
            while (parent != null && parent !== root) {
                parent.getLocationOnScreen(position)
                clipping.putIfAbsent(parent, Clipping(parent.clipChildren, parent.clipToPadding, parent.clipToOutline))
                if (parent.clipChildren) parent.clipChildren = false
                if (parent.clipToPadding) parent.clipToPadding = false
                if (parent.clipToOutline) parent.clipToOutline = false
                if (position[1] + parent.height >= screenBottom - 1) break
                parent = parent.parent as? ViewGroup
            }
        }
        active.appliedFooterY = active.nativeFooterY + offset
        if (footer.translationY != active.appliedFooterY) footer.translationY = active.appliedFooterY

    }

    fun restore() {
        binding?.let {
            if (it.footer.translationY == it.appliedFooterY) it.footer.translationY = it.nativeFooterY
        }
        binding = null
        clipping.forEach { (group, original) ->
            if (!group.clipChildren) group.clipChildren = original.children
            if (!group.clipToPadding) group.clipToPadding = original.padding
            if (!group.clipToOutline) group.clipToOutline = original.outline
        }
        clipping.clear()
    }
}
