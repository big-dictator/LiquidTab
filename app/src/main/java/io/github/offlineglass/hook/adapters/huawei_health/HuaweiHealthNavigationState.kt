package io.github.offlineglass.hook.adapters.huawei_health

import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AppNavigationState

/**
 * Huawei Health's "今日" text corruption comes from the live backdrop replaying
 * the main layout's RenderNode as a whole: layout_activity_mainui.xml embeds an
 * untagged SurfaceView (the HwBlurEngine render target) plus engine-driven GPU
 * subtrees inside HealthRelativeLayout. Replaying that ancestor paints the
 * engine's compositor artifacts straight over the feed text refracted by the
 * lens.
 *
 * The earlier full-tree split (the YouTube recipe) proved the diagnosis — the
 * text rendered correctly — but its per-frame O(tree) walk caused the scrolling
 * jank. This version keeps the fix while pinning the cost to O(shallow):
 * HealthRelativeLayout is expanded ONE level only (its direct children), the
 * known SurfaceView/TextureView leaves are dropped, and the feed subtree is
 * retained whole. No recursion into feed depth, no per-frame tree walk.
 *
 * Software backdrop capture stays disabled (previous change): the GPU-only
 * card bitmaps software-draw corruptly, and skipping that repaint is free.
 */
internal class HuaweiHealthNavigationState(
    private val host: GlassHostLayout,
) : AppNavigationState {
    // Huawei keeps checked state separately from View.isSelected.
    private var cellType: Class<*>? = null
    private var checked: java.lang.reflect.Method? = null
    private var nativeAccent: Int? = null

    override fun glasmioSelectedAccent(): Int? = nativeAccent ?: targetSpec.glassAccentColor

    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? {
        if (source == null || slotCount !in 2..7 || source.childCount != slotCount) return null
        val type = source.getChildAt(0).javaClass
        if (cellType !== type) {
            cellType = type
            checked = runCatching {
                type.getMethod("getIsChecked").takeIf {
                    it.returnType == java.lang.Boolean.TYPE && !java.lang.reflect.Modifier.isStatic(it.modifiers)
                }
            }.getOrNull()
        }
        val method = checked ?: return null
        var selected = -1
        for (i in 0 until slotCount) {
            val cell = source.getChildAt(i)
            if (cell.javaClass !== type) return null
            if (runCatching { method.invoke(cell) as Boolean }.getOrNull() ?: return null) {
                if (selected >= 0) return null
                selected = i
            }
        }
        if (selected < 0) return null
        val cell = source.getChildAt(selected) as? ViewGroup ?: return selected
        nativeAccent = tabLabel(cell)?.currentTextColor?.takeIf {
            android.graphics.Color.red(it) > android.graphics.Color.green(it) &&
                android.graphics.Color.green(it) > android.graphics.Color.blue(it)
        }
        return selected
    }

    private fun tabLabel(cell: ViewGroup): android.widget.TextView? {
        var found: android.widget.TextView? = null
        for (i in 0 until minOf(cell.childCount, 8)) {
            val group = cell.getChildAt(i) as? ViewGroup ?: continue
            for (j in 0 until minOf(group.childCount, 8)) {
                val text = group.getChildAt(j) as? android.widget.TextView ?: continue
                if (text.visibility != View.VISIBLE || text.text.isNullOrBlank()) continue
                if (found != null) return null
                found = text
            }
        }
        return found
    }

    private val spacing = HealthPageSpacing()
    override fun onHostFrame(host: View) {
        spacing.update(host, this.host.adapterNavigationSource, this.host.config.enabled, host.resources.displayMetrics.density)
    }

    override fun onHostDetached() {
        spacing.clear()
        nativeAccent = null
    }

    override val allowsSoftwareBackdropCapture: Boolean get() = false

    override fun backdropSceneViews(content: ViewGroup, hostIndex: Int): List<View> {
        val safe = ArrayList<View>(hostIndex + 8)
        for (index in 0 until hostIndex) {
            val child = content.getChildAt(index) ?: continue
            if (child === host || child === host.adapterNavigationSource) continue
            if (child is SurfaceView || child is TextureView) continue
            if (child.visibility != View.VISIBLE || child.alpha <= 0.001f) continue
            if (child.javaClass.name == MAIN_LAYOUT && child is ViewGroup) {
                // Expand the main layout one level: skip the blur engine's
                // untagged SurfaceView (first child in layout_activity_mainui)
                // and the native tab strip; keep the feed pager and the rest.
                for (subIndex in 0 until child.childCount) {
                    val sub = child.getChildAt(subIndex) ?: continue
                    if (sub === host.adapterNavigationSource) continue
                    if (sub is SurfaceView || sub is TextureView) continue
                    if (sub.visibility != View.VISIBLE || sub.alpha <= 0.001f) continue
                    safe += sub
                }
            } else {
                safe += child
            }
        }
        return safe
    }

    private companion object {
        /** Root tag of layout_activity_mainui.xml. */
        private const val MAIN_LAYOUT = "com.huawei.ui.commonui.view.HealthRelativeLayout"
    }
}
