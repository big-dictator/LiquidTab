package io.github.offlineglass.hook.adapters.xhs

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.roundToInt

/** Positions the native name and its optional metadata as one piece of artwork.
 * Called on layout changes, never from the press animation. */
internal class XhsNoteAuthorLayout(private val group: ViewGroup, private val name: TextView) {
    private val originalX = group.translationX
    private val originalY = group.translationY
    private val originalScaleX = group.scaleX
    private val originalScaleY = group.scaleY
    private val originalClip = group.clipBounds
    private var budget = 0

    // The music row and its TextView can both be match_parent. Measure ink and
    // icons inside the bound author group, not the reserved space before Follow.
    private fun contentRight(view: View, depth: Int): Float {
        if (view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) return 0f
        if (--budget < 0 || depth == 0) return view.width.toFloat()
        if (view is TextView) {
            val lines = view.layout ?: return view.width.toFloat()
            if (lines.lineCount !in 1..4) return view.width.toFloat()
            var end = 0f
            for (i in 0 until lines.lineCount) end = maxOf(end, lines.getLineRight(i))
            return minOf(view.width.toFloat(), view.compoundPaddingLeft + end + view.compoundPaddingRight)
        }
        if (view !is ViewGroup || view.childCount == 0) return view.width.toFloat()
        var right = 0f
        for (i in 0 until view.childCount) {
            if (budget <= 0) return view.width.toFloat()
            val child = view.getChildAt(i)
            val extent = contentRight(child, depth - 1)
            if (extent > 0f) right = maxOf(right, child.left - view.scrollX + extent)
        }
        return minOf(view.width.toFloat(), right)
    }

    /** Returns the right edge shared by the glass and the native action target. */
    fun place(start: Float, end: Int, centerY: Float, height: Int, inset: Int, trailing: Int): Int {
        var nameLeft = name.compoundPaddingLeft + (name.layout?.takeIf { it.lineCount > 0 }?.getLineLeft(0) ?: 0f) - name.scrollX
        var nameCenter = if (name.baseline >= 0)
            name.baseline + (name.paint.ascent() + name.paint.descent()) / 2f - name.scrollY
        else name.height / 2f
        var row: View = name
        while (row !== group) {
            nameLeft += row.left
            nameCenter += row.top
            if (row.parent === group) break
            row = row.parent as? View ?: return end
        }
        val stacked = group.height > row.height && (0 until group.childCount).any {
            val child = group.getChildAt(it)
            child !== row && child.visibility == View.VISIBLE && child.height > 0
        }
        val left = if (stacked) 0f else nameLeft
        val middle = if (stacked) group.height / 2f else nameCenter
        budget = 48
        val width = (contentRight(group, 6) - left).coerceAtLeast(1f)
        val available = (end - start - trailing).coerceAtLeast(1f)
        val vertical = (height - 2 * inset).coerceAtLeast(1).toFloat() / group.height.coerceAtLeast(1)
        val scale = minOf(1f, vertical, available / width)
        val right = minOf(end, (start + width * scale + trailing).roundToInt())

        // Keep the native pivot. The spring multiplies this fitted scale and
        // returns to it when released, including after a subtitle is rebound.
        group.scaleX = scale
        group.scaleY = scale
        group.translationX = start - group.left - left * scale - group.pivotX * (1f - scale)
        group.translationY = centerY - group.top - middle * scale - group.pivotY * (1f - scale)
        val clipRight = (left + (right - start - trailing * .5f) / scale).roundToInt().coerceIn(0, group.width)
        val clip = Rect(0, 0, clipRight, group.height)
        if (group.clipBounds != clip) group.clipBounds = clip
        return right
    }

    fun restore() {
        group.translationX = originalX
        group.translationY = originalY
        group.scaleX = originalScaleX
        group.scaleY = originalScaleY
        group.clipBounds = originalClip
    }
}
