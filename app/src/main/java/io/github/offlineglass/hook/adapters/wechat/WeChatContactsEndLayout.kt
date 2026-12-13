package io.github.offlineglass.hook.adapters.wechat

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** Keep the native contact count row above the floating bar at the end of the list. */
internal class WeChatContactsEndLayout {
    private var pager = WeakReference<ViewGroup>(null)
    private var viewport = WeakReference<ViewGroup>(null)
    private var footer: Footer? = null
    private var nativeTail = 0
    private var measuredDensity = 0f

    fun update(host: View, source: ViewGroup?, enabled: Boolean, density: Float) {
        if (!enabled) {
            clear()
            return
        }
        val sourceParent = source?.parent as? ViewGroup
        val currentPager = pager.get()?.takeIf { it.parent === sourceParent }
            ?: sourceParent?.let(::findPager)?.also { pager = WeakReference(it) }
        val list = currentPager?.let { WeChatMainPageTopContent.viewport(it, contacts = true) } as? ViewGroup
        if (viewport.get() !== list) {
            clear()
            viewport = WeakReference(list)
        }
        if (list == null) return
        if (density != measuredDensity) {
            nativeTail = 0
            measuredDensity = density
        }
        updateFooter(list)
        val hostParent = host.parent as? ViewGroup ?: return
        if (host.height <= 0 || list.height <= 0) return
        val viewportTop = layoutTopIn(list, hostParent) ?: return
        // MMWeUIBounceView translates the viewport during overscroll. Use
        // untransformed layout bounds so pulling at the bottom keeps the gap.
        val viewportBottom = viewportTop + list.height
        val barTop = host.top
        if (barTop <= viewportTop) return
        val gap = (8f * density).roundToInt()
        WeChatMainPageTopContent.setContactsEndPadding(list, (viewportBottom - barTop + gap - nativeTail).coerceAtLeast(0))
    }

    private fun layoutTopIn(view: View, ancestor: ViewGroup): Int? {
        var child = view
        var top = 0
        repeat(16) {
            if (child === ancestor) return top
            top += child.top
            child = child.parent as? View ?: return null
        }
        return null
    }

    private fun updateFooter(list: ViewGroup) {
        val row = list.getChildAt(list.childCount - 1) as? FrameLayout
        val count = row?.getChildAt(0) as? FrameLayout
        if (row?.javaClass?.name != "com.tencent.mm.ui.contact.ContactCountView" ||
            row.childCount != 1 || count?.childCount != 1 || count.getChildAt(0) !is TextView
        ) {
            footer?.restore()
            footer = null
            return
        }
        val state = footer?.takeIf { it.row === row && it.count === count } ?: run {
            footer?.restore()
            Footer(row, count).also { footer = it }
        }
        state.clearBackgrounds()
        if (count.isLaidOut && count.bottom > 0) nativeTail = (row.height - count.bottom).coerceAtLeast(0)
    }

    fun clear() {
        footer?.restore()
        footer = null
        viewport.get()?.let { WeChatMainPageTopContent.setContactsEndPadding(it, 0) }
        viewport.clear()
        nativeTail = 0
    }

    private fun findPager(parent: ViewGroup): ViewGroup? {
        var result: ViewGroup? = null
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index) as? ViewGroup ?: continue
            if (!WeChatLauncherPages.isMainPager(child)) continue
            if (result != null) return null
            result = child
        }
        return result
    }

    private class Footer(val row: FrameLayout, val count: FrameLayout) {
        private var rowBackground: Drawable? = null
        private var countBackground: Drawable? = null

        fun clearBackgrounds() {
            row.background?.let {
                rowBackground = it
                row.background = null
            }
            count.background?.let {
                countBackground = it
                count.background = null
            }
        }

        fun restore() {
            if (row.background == null) rowBackground?.let { row.background = it }
            if (count.background == null) countBackground?.let { count.background = it }
        }
    }
}
