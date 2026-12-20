package io.github.offlineglass.hook.adapters.wechat

import io.github.offlineglass.config.GlassConfig

internal object WeChatMenuMaterial {
    const val DARK_HIGHLIGHT = 0xFFC0C0C0.toInt()
    const val BLUR_DP = 1.5f
    const val REFRACTION_DEPTH = 1.25f

    fun apply(settings: GlassConfig, tintOpacity: Float = 0.77f) = settings.copy(
        solidBarEnabled = false,
        lightAlpha = tintOpacity,
        darkBarHighlightStrength = settings.darkBarHighlightStrength * 0.60f,
    )
}
