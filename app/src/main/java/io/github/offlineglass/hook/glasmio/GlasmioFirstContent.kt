package io.github.offlineglass.hook.glasmio

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup

/**
 * An async list can lay out its first items before its leading header. If those
 * items would be visible through a glass control, allow the pending adapter
 * updates one traversal to settle. Never debounce scrolling or later rebinds.
 */
internal class GlasmioFirstContent {
    private var pending = true
    private val surface = Rect()
    private val item = Rect()

    fun finish() { pending = false }

    fun needsLayout(list: ViewGroup?, glass: View): Boolean {
        if (!pending || list == null || !list.isShown || list.childCount == 0) return false
        if (!glass.isShown || !glass.getGlobalVisibleRect(surface)) return false
        if (list.canScrollVertically(-1)) {
            finish()
            return false
        }
        var measured = false
        for (index in 0 until minOf(list.childCount, 8)) {
            val child = list.getChildAt(index) ?: continue
            if (!child.getGlobalVisibleRect(item)) continue
            measured = true
            if (Rect.intersects(surface, item)) {
                finish()
                return true
            }
        }
        if (measured) finish()
        return false
    }
}
