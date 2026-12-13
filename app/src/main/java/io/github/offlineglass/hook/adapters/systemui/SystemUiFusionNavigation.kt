package io.github.offlineglass.hook.adapters.systemui

import android.view.View
import android.widget.FrameLayout
import java.util.WeakHashMap

internal object SystemUiFusionNavigation {
    private val panels = WeakHashMap<Class<*>, SystemUiStackRoute>()

    fun install(loader: ClassLoader) {
        val window = loader.loadClass("miui.systemui.controlcenter.windowview.ControlCenterWindowViewImpl")
        panels[window] = SystemUiStackRoute(loader, window)
    }

    fun forget(loader: ClassLoader) { panels.keys.removeAll { it.classLoader === loader } }

    data class Anchor(val root: FrameLayout, val content: List<View>)

    fun anchored(source: View): Anchor? {
        var view: View? = source
        while (view != null) {
            val route = panels[view.javaClass]
            if (route != null && view is FrameLayout && view.isAttachedToWindow) {
                val content = route.visibleMainContent(view)
                return if (content.isEmpty()) null else Anchor(view, content)
            }
            view = view.parent as? View
        }
        return null
    }

    fun trace(message: String) { android.util.Log.i("LiquidTab-Fusion", message) }
}
