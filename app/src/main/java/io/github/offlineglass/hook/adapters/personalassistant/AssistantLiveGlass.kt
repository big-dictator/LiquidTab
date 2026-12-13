package io.github.offlineglass.hook.adapters.personalassistant

import android.content.res.Configuration
import android.graphics.Color
import android.view.View

/** HyperOS material drawn against the current window's render pass. */
internal object AssistantLiveGlass {
    const val BACKDROP_MODE = 1
    const val MATERIAL_TYPE = 1
    const val TOKEN_SIZE = 42
    const val TINT_ALPHA = 14

    fun isDark(view: View) = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    fun widgetTint(dark: Boolean, percent: Int): Int {
        val rgb = if (dark) 0 else 255
        return Color.argb((percent.coerceIn(0, 100) * 255 + 50) / 100, rgb, rgb, rgb)
    }

    fun tint(token: FloatArray) = Color.argb(token[TINT_ALPHA], token[11], token[12], token[13])

    val supported: Boolean by lazy {
        runCatching {
            val root = Class.forName("android.view.ViewRootImpl", false, null)
            root.getMethod("getSupportedBionicMaterial").invoke(null) == true
        }.getOrDefault(false)
    }
}
