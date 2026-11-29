package io.github.offlineglass.hook.adapters.xhs

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Both bars observe the native drawer, including drag and interrupted transitions. */
internal object XhsSidebar {
    private data class Binding(val panel: WeakReference<View>?, val checkedAt: Long)
    private val bindings = WeakHashMap<View, Binding>()

    fun progress(root: View?): Float {
        val decor = root?.rootView ?: return 0f
        val cached = bindings[decor]
        var panel = cached?.panel?.get()?.takeIf { it.isAttachedToWindow && it.rootView === decor }
        if (panel == null) {
            val now = SystemClock.uptimeMillis()
            if (cached != null && now - cached.checkedAt < 350L) return 0f
            val drawer = XhsTopBinding.find(decor) {
                it.javaClass.name == "com.xingin.xhs.homepage.index.v2.IndexView"
            } as? ViewGroup
            panel = drawer?.let { owner ->
                (0 until owner.childCount).map(owner::getChildAt).singleOrNull {
                    it.javaClass.name == "com.xingin.xhs.homepage.sidebar.HomeNavigationView"
                }
            }
            bindings[decor] = Binding(panel?.let { WeakReference(it) }, now)
        }
        val view = panel?.takeIf { it.isShown && it.width > 0 } ?: return 0f
        val drawer = view.parent as? ViewGroup ?: return 0f
        val exposedWidth = minOf(drawer.width.toFloat(), view.x + view.width) - maxOf(0f, view.x)
        return (exposedWidth / view.width).coerceIn(0f, 1f)
    }
}
