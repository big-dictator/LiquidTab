package io.github.offlineglass.hook.adapters.systemui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Keep the native card and its actions while centering its artwork in a single grid cell. */
internal class SystemUiCompactNetworkCard(loader: ClassLoader) {
    private val cardType = loader.loadClass("miui.systemui.controlcenter.qs.tileview.QSCardItemView")
    private val iconType = loader.loadClass("miui.systemui.controlcenter.qs.tileview.QSCardItemIconView")
    private val getIcon = cardType.getMethod("getIcon").also {
        require(it.returnType == iconType && ViewGroup::class.java.isAssignableFrom(iconType))
    }

    private class Original(content: LinearLayout, labels: View, icon: View, lp: LinearLayout.LayoutParams) {
        val content = WeakReference(content)
        val labels = WeakReference(labels)
        val icon = WeakReference(icon)
        val gravity = content.gravity
        val visibility = labels.visibility
        val width = lp.width
        val height = lp.height
        val start = lp.marginStart
        val end = lp.marginEnd
        val translation = icon.translationX
    }

    private val originals = WeakHashMap<View, Original>()

    fun apply(card: View, size: Int, radius: Float): Boolean {
        if (!cardType.isInstance(card) || card !is LinearLayout || resource(card) != "big_tile") return false
        val original = originals[card]
        val icon = original?.icon?.get() ?: getIcon.invoke(card) as? View ?: return false
        val content = icon.parent as? LinearLayout ?: return false
        if (content.parent !== card || resource(content) != "scale_content") return false
        val labels = original?.labels?.get() ?: (0 until content.childCount).map(content::getChildAt)
            .singleOrNull { resource(it) == "label_container" } ?: return false
        if (labels.parent !== content) return false
        val lp = icon.layoutParams as? LinearLayout.LayoutParams ?: return false
        val stock = original ?: Original(content, labels, icon, lp).also { originals[card] = it }
        val side = minOf(size, stock.width, stock.height)
        if (side <= 0) return false
        if (content.gravity != Gravity.CENTER) content.gravity = Gravity.CENTER
        if (labels.visibility != View.GONE) labels.visibility = View.GONE
        if (icon.translationX != 0f) icon.translationX = 0f
        if (lp.width != side || lp.height != side || lp.marginStart != 0 || lp.marginEnd != 0) {
            lp.width = side
            lp.height = side
            lp.marginStart = 0
            lp.marginEnd = 0
            icon.layoutParams = lp
        }
        SystemUiControlGeometry.setCompactNetwork(card, radius)
        return true
    }

    fun restore(card: View) {
        val stock = originals.remove(card) ?: return
        stock.content.get()?.gravity = stock.gravity
        stock.labels.get()?.visibility = stock.visibility
        stock.icon.get()?.let { icon ->
            val lp = icon.layoutParams as? LinearLayout.LayoutParams ?: return@let
            lp.width = stock.width
            lp.height = stock.height
            lp.marginStart = stock.start
            lp.marginEnd = stock.end
            icon.layoutParams = lp
            icon.translationX = stock.translation
        }
        SystemUiControlGeometry.setCompactNetwork(card, null)
    }

    private fun resource(view: View): String? =
        runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
}
