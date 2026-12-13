package io.github.offlineglass.hook.adapters.wechat

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView
import kotlin.math.roundToInt

/** Put the native preference content inside the painted card. Keep child layout and clipping native. */
internal class WeChatPreferenceRowSpacing(private val alignText: Boolean) {
    private val rows = HashMap<View, Padding>()
    private val glyph = Rect()
    private val point = Rect()

    private class Padding(view: View) : View.OnLayoutChangeListener {
        var left = view.paddingLeft
        var right = view.paddingRight
        var extraLeft = 0
        var extraRight = 0
        var dirty = true
        var seen = false
        var inset = -1
        var item: Any? = null

        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
            dirty = true
        }

        fun readNative(view: View) {
            if (view.paddingLeft != left + extraLeft) {
                left = view.paddingLeft
                extraLeft = 0
                dirty = true
            }
            if (view.paddingRight != right + extraRight) {
                right = view.paddingRight
                extraRight = 0
                dirty = true
            }
        }

        fun apply(view: View, start: Int, end: Int) {
            extraLeft = start
            extraRight = end
            if (view.paddingLeft != left + start || view.paddingRight != right + end) {
                view.setPadding(left + start, view.paddingTop, right + end, view.paddingBottom)
            }
        }

        fun restore(view: View) {
            view.removeOnLayoutChangeListener(this)
            readNative(view)
            apply(view, 0, 0)
        }
    }

    fun update(list: ListView, inset: Int, isPreference: (Int, Any?) -> Boolean) {
        val adapter = list.adapter ?: return clear()
        val count = adapter.count
        val first = list.firstVisiblePosition
        for (binding in rows.values) binding.seen = false
        for (index in 0 until list.childCount) {
            val row = list.getChildAt(index) as? ViewGroup ?: continue
            val position = first + index
            if (position !in 0 until count) continue
            val item = adapter.getItem(position)
            if (!isPreference(position, item)) continue
            val binding = rows.getOrPut(row) { Padding(row).also(row::addOnLayoutChangeListener) }
            binding.seen = true
            binding.readNative(row)
            if (!binding.dirty && binding.item === item && binding.inset == inset) continue
            if (!row.isLaidOut || row.isLayoutRequested) continue
            val leftCrop = (inset - row.left).coerceAtLeast(0)
            val rightCrop = (row.right - (list.width - inset)).coerceAtLeast(0)
            // Native home rows already center their icon slot with equal insets.
            // Restoring the strip cropped by the mask includes custom and late-loaded icons.
            val adjustment = if (alignText) labelAdjustment(row, binding.extraLeft) else 0
            binding.dirty = false
            binding.item = item
            binding.inset = inset
            binding.apply(row, (leftCrop + adjustment).coerceAtLeast(0), (rightCrop + adjustment).coerceAtLeast(0))
        }
        val iterator = rows.iterator()
        while (iterator.hasNext()) {
            val (row, binding) = iterator.next()
            if (!binding.seen) {
                binding.restore(row)
                iterator.remove()
            }
        }
    }

    fun clear() {
        for ((row, binding) in rows) binding.restore(row)
        rows.clear()
    }

    private fun labelAdjustment(row: ViewGroup, extra: Int): Int {
        // Match the leading title's native ink inset. Its description, previews and trailing action
        // reflow in the same native row instead of translating text across nested clip bounds.
        val maxLead = (32f * row.resources.displayMetrics.density).roundToInt()
        var top = Int.MAX_VALUE
        var adjustment = 0
        fun visit(view: View) {
            if (view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) return
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) visit(view.getChildAt(index))
            } else if (view is TextView) {
                val layout = view.layout ?: return
                val text = layout.text
                if (text.isNullOrEmpty() || layout.lineCount == 0) return
                val end = layout.getLineVisibleEnd(0)
                if (end <= 0) return
                view.paint.getTextBounds(text.toString(), 0, end, glyph)
                if (glyph.isEmpty) return
                point.setEmpty()
                row.offsetDescendantRectToMyCoords(view, point)
                val left = point.left + view.compoundPaddingLeft + layout.getLineLeft(0).roundToInt() + glyph.left - extra
                val y = point.top + view.baseline + glyph.top
                if (left in 0..maxLead && y in 0 until top && y <= maxLead) {
                    top = y
                    adjustment = y - left
                }
            }
        }
        visit(row)
        return adjustment
    }
}
