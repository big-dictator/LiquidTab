package io.github.offlineglass.hook.adapters.wechat

import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers
import java.lang.ref.WeakReference

/** Repairs only LauncherUI page FrostedContentView instances. */
internal class WeChatNativeFrostController {
    private var loggedRepair = false
    private var cachedPager = WeakReference<ViewGroup>(null)
    private var cachedTab = WeakReference<ViewGroup>(null)
    private val pages = arrayOfNulls<WeakReference<View>>(4)
    private var lastSelection = -1
    private var lastChildCount = -1
    private var nextProbe = 0L
    private var siblingCount = -1

    private val containerTypes = HashMap<Class<*>, Boolean>()

    private fun isItemContainer(view: View): Boolean = containerTypes.getOrPut(view.javaClass) {
        isListType(view)
    }

    private fun isListType(view: View): Boolean {
        if (view is android.widget.AbsListView) return true
        var type: Class<*>? = view.javaClass
        while (type != null) {
            if (type.name == "androidx.recyclerview.widget.RecyclerView") return true
            type = type.superclass
        }
        return false
    }

    private companion object {
        const val FROSTED_CONTENT_VIEW_CLASS = "com.tencent.mm.ui.FrostedContentView"
        const val BOUNCE_VIEW_CLASS = "com.tencent.mm.ui.widget.pulldown.MMWeUIBounceView"
    }

    fun suppress(source: ViewGroup?, hostRoot: View, selected: Int) {
        source ?: return
        if (source.visibility != View.VISIBLE) source.visibility = View.VISIBLE
        if (source.alpha != 0f) source.alpha = 0f

        var pager = cachedPager.get()
        val replaced = cachedTab.get() !== source
        val siblings = (source.parent as? ViewGroup)?.childCount ?: return
        if (replaced || siblings != siblingCount || pager == null || !pager.isAttachedToWindow || pager.parent !== source.parent) {
            val now = android.os.SystemClock.uptimeMillis()
            if (!replaced && siblings == siblingCount && now < nextProbe) return
            siblingCount = siblings
            cachedTab = WeakReference(source)
            cachedPager.clear()
            nextProbe = now + 300L
            pager = WeChatLauncherPages.pagerFor(source) ?: return
            cachedPager = WeakReference(pager)
            lastChildCount = -1
        }
        var changed = lastChildCount != pager.childCount || (selected in 0..3 && selected != lastSelection)
        lastChildCount = pager.childCount
        if (selected in 0..3) lastSelection = selected
        removeWeChatNativeTabInset(pager, source.height)
        for (index in 0 until pager.childCount) {
            val page = pager.getChildAt(index)
            if (page.javaClass.name != FROSTED_CONTENT_VIEW_CLASS) continue
            if (index < pages.size && pages[index]?.get() !== page) {
                pages[index] = WeakReference(page)
                changed = true
            }
            WeChatContactsLayoutRepair.repair(page)
            val oldHeight = runCatching {
                XposedHelpers.callMethod(page, "getBottomBlurAreaHeight") as? Int
            }.getOrNull()
            val oldColor = runCatching {
                XposedHelpers.callMethod(page, "getFrostedColor") as? Int
            }.getOrNull()
            val wasEnabled = runCatching {
                XposedHelpers.callMethod(page, "getFrostedEnabled") as? Boolean
            }.getOrNull()
            val oldTop = runCatching { XposedHelpers.callMethod(page, "getTopBlurAreaHeight") as? Int }.getOrNull()
            if (oldHeight != 0 || oldColor != 0 || wasEnabled == true || oldTop != 0) {
                clearNativeFrost(page)
                page.invalidate()
                (page.parent as? View)?.invalidate()
                hostRoot.invalidate()
                if (!loggedRepair) {
                    loggedRepair = true
                    XposedBridge.log("[OfflineGlass][WeChatFrost] page=${page.javaClass.name} bottom=$oldHeight -> 0 selected=$selected")
                }
            }
        }
        if (changed) WeChatUiStartup.onNavigationBound(source, pager)
    }

    private fun clearNativeFrost(page: View) {
        runCatching { XposedHelpers.callMethod(page, "setFrostedEnabled", false) }
        runCatching { XposedHelpers.callMethod(page, "setFrostedColor", 0) }
        runCatching { XposedHelpers.callMethod(page, "setBottomBlurAreaHeight", 0) }
        runCatching { XposedHelpers.callMethod(page, "setTopBlurAreaHeight", 0) }
    }

    private fun removeWeChatNativeTabInset(candidate: View, nativeTabHeight: Int, depth: Int = 0) {
        if (nativeTabHeight <= 0) return
        if (candidate.javaClass.name == BOUNCE_VIEW_CLASS) {
            val margins = candidate.layoutParams as? ViewGroup.MarginLayoutParams
            if (margins != null && margins.bottomMargin in 1..(nativeTabHeight + 8)) {
                margins.bottomMargin = 0
                candidate.layoutParams = margins
            }
        }
        if (candidate !is ViewGroup || depth >= 6 || isItemContainer(candidate)) return
        for (index in candidate.childCount - 1 downTo 0) {
            removeWeChatNativeTabInset(candidate.getChildAt(index), nativeTabHeight, depth + 1)
        }
    }
}
