@file:Suppress("DEPRECATION")

package io.github.offlineglass.hook

import android.graphics.Color
import android.view.View
import android.view.Window
import android.view.WindowInsets
import java.util.WeakHashMap

/** Visible video accessories can overlap during a page swipe. Only the last
 * owner restores the navigation inset. Leave IME, status bar and clipping alone. */
internal class VideoWindowEdge(private val window: Window) {
    private class Saved(w: Window) {
        var owners = 0
        val flags = w.decorView.systemUiVisibility
        val fit = w.attributes.fitInsetsTypes
        val color = w.navigationBarColor
        val divider = w.navigationBarDividerColor
        val contrast = w.isNavigationBarContrastEnforced
    }

    private companion object {
        val states = WeakHashMap<Window, Saved>()
        const val layout = View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        val nav = WindowInsets.Type.navigationBars()
    }

    private var held: Saved? = null

    fun extend() {
        val decor = window.decorView
        val insets = decor.rootWindowInsets ?: return
        if (insets.isVisible(WindowInsets.Type.ime())) return
        if (held == null) {
            if (insets.getInsets(nav).bottom == 0) return
            held = states.getOrPut(window) { Saved(window) }.also { it.owners++ }
        }
        if (decor.systemUiVisibility and layout == 0)
            decor.systemUiVisibility = decor.systemUiVisibility or layout
        val attrs = window.attributes
        if (attrs.fitInsetsTypes and nav != 0) {
            attrs.setFitInsetsTypes(attrs.fitInsetsTypes and nav.inv())
            window.attributes = attrs
        }
        if (window.navigationBarColor != Color.TRANSPARENT) window.navigationBarColor = Color.TRANSPARENT
        if (window.navigationBarDividerColor != Color.TRANSPARENT) window.navigationBarDividerColor = Color.TRANSPARENT
        if (window.isNavigationBarContrastEnforced) window.isNavigationBarContrastEnforced = false
    }

    fun release() {
        val saved = held ?: return
        held = null
        if (--saved.owners != 0) return
        states.remove(window)
        val decor = window.decorView
        val attrs = window.attributes
        if ((attrs.fitInsetsTypes and nav) != (saved.fit and nav)) {
            attrs.setFitInsetsTypes((attrs.fitInsetsTypes and nav.inv()) or (saved.fit and nav))
            window.attributes = attrs
        }
        decor.systemUiVisibility = (decor.systemUiVisibility and layout.inv()) or (saved.flags and layout)
        if (window.navigationBarColor == Color.TRANSPARENT) window.navigationBarColor = saved.color
        if (window.navigationBarDividerColor == Color.TRANSPARENT) window.navigationBarDividerColor = saved.divider
        if (!window.isNavigationBarContrastEnforced) window.isNavigationBarContrastEnforced = saved.contrast
    }
}
