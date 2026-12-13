package io.github.offlineglass.hook.adapters.mihome

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

internal data class MiHomeTab(val view: ViewGroup, val icon: ImageView, val label: TextView)

internal class MiHomeBar(val source: FrameLayout, private val content: FrameLayout, private val row: LinearLayout, val tabs: List<MiHomeTab>, private val selectedItem: java.lang.reflect.Method) {
    fun selectedIndex(): Int? = runCatching { selectedItem.invoke(source) as Int }
        .getOrNull()?.takeIf { it in tabs.indices }

    fun isCurrent(): Boolean = source.isAttachedToWindow && content.parent === source && row.parent === content &&
        row.childCount == tabs.size && tabs.indices.all { index ->
            val tab = tabs[index]
            row.getChildAt(index) === tab.view && tab.icon.parent === tab.view && tab.label.parent === tab.view
        }

    companion object {
        fun bind(view: ViewGroup): MiHomeBar? {
            val frame = view as? FrameLayout ?: return null
            // Public MIUIX navigation API, checked against the actual child hierarchy.
            val type = frame.javaClass
            val api = runCatching {
                listOf(
                    type.getMethod("getItemContainer"),
                    type.getMethod("getItemCount"),
                    type.getMethod("getItemView", Int::class.javaPrimitiveType!!),
                    type.getMethod("getSelectedItem"),
                )
            }.getOrNull() ?: return null
            val (getRow, getCount, getItem, getSelected) = api
            if (getCount.returnType != Int::class.javaPrimitiveType ||
                getSelected.returnType != Int::class.javaPrimitiveType ||
                !View::class.java.isAssignableFrom(getItem.returnType)) return null
            val row = runCatching { getRow.invoke(frame) as? LinearLayout }.getOrNull() ?: return null
            val content = row.parent as? FrameLayout ?: return null
            if (content.parent !== frame || row.orientation != LinearLayout.HORIZONTAL) return null
            if (row.childCount !in 4..5 || runCatching { getCount.invoke(frame) }.getOrNull() != row.childCount) return null
            val tabs = (0 until row.childCount).map { index ->
                val item = row.getChildAt(index) as? LinearLayout ?: return null
                if (runCatching { getItem.invoke(frame, index) }.getOrNull() !== item) return null
                if (!item.hasOnClickListeners()) return null
                val children = (0 until item.childCount).map(item::getChildAt)
                val icon = children.filterIsInstance<ImageView>().singleOrNull() ?: return null
                val label = children.filterIsInstance<TextView>().singleOrNull() ?: return null
                if (label.text.isNullOrBlank()) return null
                MiHomeTab(item, icon, label)
            }
            if (tabs.map { it.label.text.toString() }.distinct().size != tabs.size) return null
            val binding = MiHomeBar(frame, content, row, tabs, getSelected)
            return binding.takeIf { it.selectedIndex() != null }
        }

        fun find(root: View): MiHomeBar? {
            val window = Rect()
            if (!root.getGlobalVisibleRect(window)) return null
            val stack = ArrayDeque<Pair<View, Int>>()
            stack.add(root to 0)
            var match: MiHomeBar? = null
            var budget = 1200
            val rect = Rect()
            while (stack.isNotEmpty() && budget-- > 0) {
                val (view, depth) = stack.removeLast()
                if (view !is ViewGroup || !view.isShown) continue
                if (view is FrameLayout && view.getGlobalVisibleRect(rect) &&
                    rect.bottom >= window.top + window.height() * .85f &&
                    rect.width() >= window.width() * .5f &&
                    rect.height() < window.height() * .25f
                ) bind(view)?.let {
                    if (match != null) return null
                    match = it
                }
                if (depth < 18) for (i in 0 until view.childCount) stack.add(view.getChildAt(i) to depth + 1)
            }
            return match.takeIf { stack.isEmpty() }
        }
    }
}
