package io.github.offlineglass.hook.adapters.telegram

import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.offlineglass.hook.adapters.NavigationColors
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Read the resolved theme on this main row. Native alpha identifies the fill
 * and selector, while the module supplies opacity for the projected colors. */
internal class TelegramPalette private constructor(
    private val row: LinearLayout,
    private val background: Drawable,
    private val panel: Field?,
    private val toggle: Method,
    private val selector: Paint,
) {
    var colors: NavigationColors? = null
        private set
    private var tabFilter: Any? = null
    private var tabColor = 0
    private var applied = false

    fun current() = row.background === background

    fun refresh(tab: TelegramTab): Boolean {
        val fill = when (background) {
            is ColorDrawable -> background.color
            else -> panel?.getInt(background) ?: return false
        }
        val filter = (tab.icon as? ImageView)?.colorFilter
        val text = tab.label.currentTextColor
        if (colors?.panel == fill && filter === tabFilter && text == tabColor) return true
        // The native drag selector refreshes its Paint from the same theme key
        // as the individual tabs. Text tint is only a change notification.
        applied = true
        toggle.invoke(row, true)
        val tint = selector.color
        if (tint ushr 24 !in 1..63) return false
        colors = NavigationColors(fill, tint)
        tabFilter = filter
        tabColor = text
        return true
    }

    fun restore() {
        if (applied) runCatching { toggle.invoke(row, false) }
        applied = false
    }

    companion object {
        fun bind(row: LinearLayout): TelegramPalette? = runCatching {
            val background = row.background ?: return null
            val panel = if (background is ColorDrawable) null else panelField(background) ?: return null
            val type = row.javaClass
            val toggle = type.getDeclaredMethod("setSkipDrawSelector", Boolean::class.javaPrimitiveType)
            if (toggle.returnType != Void.TYPE || Modifier.isStatic(toggle.modifiers)) return null
            toggle.isAccessible = true
            val paint = type.declaredFields.singleOrNull {
                it.type == Paint::class.java && !Modifier.isStatic(it.modifiers)
            }?.apply { isAccessible = true }?.get(row) as? Paint ?: return null
            TelegramPalette(row, background, panel, toggle, paint)
        }.getOrNull()

        private fun panelField(background: Drawable): Field? {
            val type = background.javaClass
            val update = type.getMethod("updateColors")
            if (update.returnType != Void.TYPE || Modifier.isStatic(update.modifiers) ||
                type.getMethod("addColorKeys", HashSet::class.java).returnType != Void.TYPE) return null
            val fields = type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
            // Main glass style exposes six color channels and three metrics.
            // Validate the installed provider before reading the drawable's cache.
            val style = fields.singleOrNull { field ->
                if (!field.type.isInterface) return@singleOrNull false
                val getters = field.type.declaredMethods.filter {
                    it.parameterCount == 0 && Modifier.isAbstract(it.modifiers)
                }
                getters.count { it.returnType == Int::class.javaPrimitiveType } == 6 &&
                    getters.count { it.returnType == Float::class.javaPrimitiveType } == 3
            } ?: return null
            style.isAccessible = true
            if (style.get(background) == null) return null
            update.invoke(background)
            // The main tint is the only high-alpha translucent channel.
            // Edges, highlights and shadows have low alpha. Reject ties.
            return fields.singleOrNull {
                if (it.type != Int::class.javaPrimitiveType) return@singleOrNull false
                it.isAccessible = true
                it.getInt(background) ushr 24 in 128..240
            }
        }
    }
}
