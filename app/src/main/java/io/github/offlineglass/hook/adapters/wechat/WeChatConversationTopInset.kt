package io.github.offlineglass.hook.adapters.wechat

import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AbsListView
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** Preserve the native collapsed taskbar's bottom edge when the launcher goes edge to edge. */
internal class WeChatConversationTopInset {
    private var viewport = WeakReference<ViewGroup>(null)
    private var deadline = 0L
    private var viewportShortfall = 0
    private var collapsed: Anchor? = null
    private val position = IntArray(2)

    private class Anchor(view: View, val top: Int, val height: Int) {
        val taskbar = WeakReference(view)
    }

    fun alignInitialAnchor(list: ViewGroup, toolbar: View, pager: ViewGroup) {
        if (viewport.get() !== list) {
            viewport = WeakReference(list)
            deadline = SystemClock.uptimeMillis() + 4000L
            viewportShortfall = 0
            collapsed = null
        }
        if (SystemClock.uptimeMillis() >= deadline || !list.isShown || !toolbar.isShown ||
            toolbar.height <= 0 || list.childCount < 2) return

        val decor = list.rootView
        val heightDelta = decor.height - list.height
        if (heightDelta > 0) viewportShortfall = heightDelta
        if (viewportShortfall <= 0 || WeChatLauncherPages.selectedPage(pager) != 0) return
        if (decor.rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom?.let { it > 0 } == true) return

        val first = list.getChildAt(0)
        val taskbar = WeChatLauncherPages.taskbarHeader(first) ?: return
        if (taskbar.height <= toolbar.height || first.top >= 0) return
        val toolbarTranslation = toolbar.translationY.roundToInt()
        val toolbarBottom = bottomInWindow(toolbar) - toolbarTranslation
        val taskbarBottom = bottomInWindow(taskbar)
        val excess = taskbarBottom - toolbarBottom
        if (excess == 0 && toolbarTranslation == 0) {
            if (collapsed?.height != taskbar.height || collapsed?.taskbar?.get() !== taskbar) {
                collapsed = Anchor(taskbar, first.top, taskbar.height)
            }
            return
        }

        // Last layout left the collapsed row's top fixed while measuring a
        // taller taskbar. Only that exact growth can trigger the correction.
        val anchor = collapsed ?: return
        if (list.height != decor.height || anchor.taskbar.get() !== taskbar || anchor.top != first.top ||
            excess != viewportShortfall || taskbar.height - anchor.height != excess ||
            list.getChildAt(1).top != first.bottom) return
        deadline = 0L
        collapsed = null
        if (list is AbsListView) list.scrollListBy(excess) else list.scrollBy(0, excess)
        Log.i("LiquidTabWeChatTop", "conversation anchor $taskbarBottom -> ${bottomInWindow(taskbar)}, toolbar=$toolbarBottom")
    }

    private fun bottomInWindow(view: View): Int {
        view.getLocationInWindow(position)
        return position[1] + view.height
    }
}
