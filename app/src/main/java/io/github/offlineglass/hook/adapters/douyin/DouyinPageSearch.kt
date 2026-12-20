package io.github.offlineglass.hook.adapters.douyin

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay

/** Resolve only on a shortcut tap. A retained page or a chat row cannot own the action. */
internal object DouyinPageSearch {
    fun open(root: View, messages: Boolean): Boolean {
        val bounds = Rect()
        if (!root.getGlobalVisibleRect(bounds)) return false
        val headerBottom = bounds.top + minOf(bounds.height() / 3,
            (root.resources.displayMetrics.density * 220).toInt())
        var remaining = 512
        var match: View? = null
        var ambiguous = false

        fun inspect(view: View, depth: Int) {
            if (ambiguous || remaining-- <= 0 || depth > 28 || view is GlassHostLayout ||
                view is AdapterOwnedOverlay || view.visibility != View.VISIBLE || view.alpha <= .01f ||
                !view.getGlobalVisibleRect(bounds) || bounds.top >= headerBottom) return
            val label = view as? TextView
            if (bounds.bottom <= headerBottom && (searchLabel(view.contentDescription) ||
                    searchLabel(label?.hint) || searchLabel(label?.text) ||
                    view.javaClass.simpleName.endsWith("SearchBar"))) {
                var action: View? = view
                while (action != null && action !== root && !action.hasOnClickListeners()) {
                    action = action.parent as? View
                }
                if (action != null && action !== root && action.isEnabled &&
                    action.height <= headerBottom && action.getGlobalVisibleRect(bounds) &&
                    bounds.bottom <= headerBottom && bounds.width() >= action.width * .85f &&
                    (messages || bounds.centerX() > root.width / 2)) {
                    if (match != null && match !== action) ambiguous = true
                    match = action
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    if (remaining <= 0 || ambiguous) {
                        ambiguous = true
                        return
                    }
                    inspect(view.getChildAt(index), depth + 1)
                }
            }
        }
        inspect(root, 0)
        return !ambiguous && match?.performClick() == true
    }

    private fun searchLabel(label: CharSequence?): Boolean {
        if (label == null || label.length !in 2..24) return false
        val value = label.toString().trim()
        return value == "搜索" || value == "搜索按钮" || value == "搜索框" ||
            value.startsWith("搜索消息") || value.startsWith("搜索联系人") ||
            value.startsWith("搜索好友") || value.equals("Search", ignoreCase = true)
    }
}
