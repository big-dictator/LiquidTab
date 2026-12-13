package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap

/** The native drawer listener fits the common content_layout before any tab is measured. */
internal object BilibiliMainInsets {
    private class Window(decor: View) {
        private val resources = decor.resources
        val drawerId = resources.getIdentifier("drawer", "id", "tv.danmaku.bili")
        val contentId = resources.getIdentifier("content_layout", "id", "tv.danmaku.bili")
        private val mode = resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
        var warned = false

        fun gesture(insets: WindowInsets): Boolean {
            val interaction = if (mode == 0) -1 else runCatching { resources.getInteger(mode) }.getOrDefault(-1)
            return BilibiliMainEdgePolicy.gesture(interaction,
                insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom,
                insets.getInsetsIgnoringVisibility(WindowInsets.Type.tappableElement()).bottom)
        }
    }

    private val windows = WeakHashMap<View, Window>()
    private val children = object : BilibiliMainEdgePolicy.Children<ViewGroup> {
        override fun count(parent: ViewGroup) = parent.childCount
        override fun id(parent: ViewGroup, index: Int) = parent.getChildAt(index).id
    }

    // Called on host attachment, rebind and pre-draw. Do no tree work on the hot path.
    fun configure(decor: View, enabled: Boolean) {
        if (enabled) {
            if (windows.containsKey(decor)) return
            val window = Window(decor)
            windows[decor] = window
            if (window.drawerId == 0 || window.contentId == 0) {
                XposedBridge.log("[LiquidTab/BilibiliMainInsets] missing drawer/content_layout resources")
                return
            }
        } else if (windows.remove(decor) == null) return
        decor.requestApplyInsets()
    }

    fun applies(decor: View, view: View, insets: WindowInsets): Boolean {
        val window = windows[decor] ?: return false
        if (view !is ViewGroup || view.id != window.drawerId || view.id == 0 ||
            (view.parent as? View)?.id != android.R.id.content || !window.gesture(insets)) return false
        val activity = activity(view.context) ?: return false
        if (activity.window.decorView !== decor || activity.packageName != "tv.danmaku.bili" ||
            BilibiliDetailWindowMode.windowed(activity)) return false
        val valid = BilibiliMainEdgePolicy.uniqueChild(view.parent as ViewGroup, window.drawerId, children) &&
            BilibiliMainEdgePolicy.uniqueChild(view, window.contentId, children)
        if (!valid && !window.warned) {
            window.warned = true
            XposedBridge.log("[LiquidTab/BilibiliMainInsets] missing or ambiguous drawer -> content_layout")
        }
        return valid
    }

    private fun activity(context: Context): Activity? {
        var current = context
        repeat(12) {
            val owner = current
            if (owner is Activity) return owner
            current = (owner as? ContextWrapper)?.baseContext ?: return null
        }
        return null
    }
}
