package io.github.offlineglass.hook.adapters.douyin

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Restores the stock card-to-tabs sizing contract for the POI comment sheet. */
internal object DouyinPoiCommentHeader {
    private const val PAGER = "com.ss.android.ugc.aweme.comment.widget.FixedCommentViewPager"
    private const val TABS = "com.ss.android.ugc.aweme.comment.widget.CommentDmtTabLayout"
    private const val TITLE = "com.ss.android.ugc.aweme.comment.ui.CommentPoiHeaderPrimaryLayout"
    private val bindings = WeakHashMap<ViewGroup, Binding>()
    private val reports = WeakHashMap<View, Boolean>()

    private class Binding(column: LinearLayout, pager: View, slot: FrameLayout, tabs: View) {
        val column = WeakReference(column)
        val pager = WeakReference(pager)
        val slot = WeakReference(slot)
        val tabs = WeakReference(tabs)

        fun valid(): Boolean {
            val container = column.get() ?: return false
            val index = container.indexOfChild(tabs.get() ?: return false)
            val pagerIndex = container.indexOfChild(pager.get() ?: return false)
            return index > 0 && pagerIndex > index && container.getChildAt(index - 1) === slot.get()
        }
    }

    fun onNativeLayout(sheet: ViewGroup) {
        val binding = bindings[sheet]?.takeIf(Binding::valid) ?: findBinding(sheet)?.also {
            bindings[sheet] = it
        } ?: return
        val slot = binding.slot.get() ?: return
        val tabs = binding.tabs.get() ?: return
        if (!slot.isShown || !tabs.isShown || slot.height <= 0 || tabs.height <= 0) return
        val title = descendants(slot, TITLE, 5, 40).singleOrNull() ?: return
        if (title !is ViewGroup || title.height <= 0 ||
            (0 until title.childCount).none { index ->
                val text = title.getChildAt(index) as? TextView
                text?.isShown == true && text.height > 0 && !text.text.isNullOrBlank()
            }) return

        val slotParams = slot.layoutParams as? LinearLayout.LayoutParams ?: return
        val tabParams = tabs.layoutParams as? LinearLayout.LayoutParams ?: return
        val density = slot.resources.displayMetrics.density
        val minimumExcess = (64f * density).roundToInt()
        val external = tabs.top - slot.bottom
        val slotMargin = slotParams.bottomMargin
        val tabMargin = tabParams.topMargin
        var changed = false
        if (external > minimumExcess && slotMargin >= 0 && tabMargin >= 0 &&
            kotlin.math.abs(external - slotMargin - tabMargin) <= 1) {
            slotParams.bottomMargin = 0
            tabParams.topMargin = 0
            slot.layoutParams = slotParams
            tabs.layoutParams = tabParams
            changed = true
        }

        // The stock outer slot is a FrameLayout that wraps the inflated card.
        // Restore wrap-content only when every visible child fits well above
        // the bottom of a measured, explicitly inflated slot.
        if (slotParams.height > 0 && slotParams.weight == 0f) {
            val childrenBottom = (0 until slot.childCount).asSequence().map(slot::getChildAt)
                .filter { it.isShown && it.height > 0 }
                .maxOfOrNull { it.bottom + it.translationY.roundToInt() }
            if (childrenBottom != null && slot.height - slot.paddingBottom - childrenBottom > minimumExcess) {
                slotParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                slot.layoutParams = slotParams
                changed = true
            }
        }
        if (changed && reports.put(slot, true) != true) {
            val record = "pid=${android.os.Process.myPid()} poi=true gap=$external " +
                "slotHeight=${slot.height} bottomMargin=$slotMargin tabTopMargin=$tabMargin\n"
            val file = java.io.File(sheet.context.getExternalFilesDir(null), "dy_poi_comment_gap_status.txt")
            Thread { runCatching { file.writeText(record) } }.start()
        }
    }

    private fun findBinding(sheet: ViewGroup): Binding? {
        val candidates = ArrayList<Binding>(2)
        for (pager in descendants(sheet, PAGER, 6, 80)) {
            val column = pager.parent as? LinearLayout ?: continue
            if (column.orientation != LinearLayout.VERTICAL) continue
            val pagerIndex = column.indexOfChild(pager)
            val tabIndex = (1 until pagerIndex).singleOrNull { index ->
                val view = column.getChildAt(index)
                view.javaClass.name == TABS || descendants(view, TABS, 2, 24).size == 1
            } ?: continue
            val slot = column.getChildAt(tabIndex - 1) as? FrameLayout ?: continue
            candidates.add(Binding(column, pager, slot, column.getChildAt(tabIndex)))
        }
        return candidates.singleOrNull()
    }

    private fun descendants(start: View, name: String, maxDepth: Int, limit: Int): List<View> {
        val queue = ArrayDeque<Pair<View, Int>>()
        val result = ArrayList<View>(2)
        queue.add(start to 0)
        var visited = 0
        while (queue.isNotEmpty()) {
            if (visited++ == limit) return emptyList()
            val (view, depth) = queue.removeFirst()
            if (view.visibility == View.GONE) continue
            if (view.javaClass.name == name) {
                result.add(view)
                continue
            }
            if (view is ViewGroup && view.javaClass.name != PAGER && depth < maxDepth) {
                for (index in 0 until view.childCount) queue.add(view.getChildAt(index) to (depth + 1))
            }
        }
        return result
    }
}
