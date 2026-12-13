package io.github.offlineglass.config

internal object SidebarGlassSettings {
    const val BLUR = "sidebar_glass_blur_dp"
    const val REFRACTION_RANGE = "sidebar_glass_refraction_range_dp"
    const val REFRACTION_STRENGTH = "sidebar_glass_refraction_strength_percent"
    const val DEFAULT_BLUR = 0f
    const val DEFAULT_REFRACTION_RANGE = 18f
    const val DEFAULT_REFRACTION_STRENGTH = 100f
    val blurRange = 0f..16f
    val refractionRange = 0f..32f
    val strengthRange = 0f..GlassConfig.MAX_HOME_GLASS_REFRACTION_PERCENT

    fun blur(value: Float) = value.takeIf(Float::isFinite)?.coerceIn(blurRange) ?: DEFAULT_BLUR
    fun refraction(value: Float) =
        value.takeIf(Float::isFinite)?.coerceIn(refractionRange) ?: DEFAULT_REFRACTION_RANGE
    fun strength(value: Float) =
        value.takeIf(Float::isFinite)?.coerceIn(strengthRange) ?: DEFAULT_REFRACTION_STRENGTH
}
