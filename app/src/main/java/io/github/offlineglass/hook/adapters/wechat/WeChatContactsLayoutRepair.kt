package io.github.offlineglass.hook.adapters.wechat

import android.view.View
import android.view.ViewTreeObserver
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.Collections
import java.util.WeakHashMap

/** BaseAddressUIFragment owns an independent native-tab padding, separate from frost. */
internal object WeChatContactsLayoutRepair {
    private val pages = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun bind(page: View) {
        observe(page)
        repair(page)
    }

    private fun observe(page: View) {
        if (!pages.add(page)) return
        val listener = object : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
            private var observer: ViewTreeObserver? = null

            fun bind() {
                val next = page.viewTreeObserver
                if (observer === next) return
                observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                observer = next
                next.addOnPreDrawListener(this)
            }

            override fun onPreDraw(): Boolean = !repair(page)
            override fun onViewAttachedToWindow(v: View) = bind()
            override fun onViewDetachedFromWindow(v: View) {
                observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                observer = null
            }
        }
        page.addOnAttachStateChangeListener(listener)
        listener.bind()
    }

    fun repair(page: View): Boolean {
        if (!pages.contains(page) || !WeChatLauncherPages.owns(page) || page.paddingBottom == 0) return false
        val bottom = page.paddingBottom
        page.setPadding(page.paddingLeft, WeChatMainPageTopContent.nativeTopPadding(page), page.paddingRight, 0)
        page.invalidate()
        XposedBridge.log("[OfflineGlass][WeChatContactsLayout] root bottom padding $bottom -> 0; top=${page.paddingTop}")
        return true
    }
}
