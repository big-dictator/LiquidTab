package io.github.offlineglass.config

internal const val DESKTOP_WIDGET_SETTINGS_PACKAGE = "com.miui.home"

// Full Glasmio field. The native protocol keeps its two curve slots for older peers.
internal const val DESKTOP_GLASMIO_CURVE_PERCENT = 100

/** The assistant owns its lifecycle and header settings, and uses Home's widget appearance. */
internal fun GlassConfig.withDesktopWidgetAppearance(
    desktop: GlassConfig,
    mirrorGlasmio: Boolean = true,
): GlassConfig = copy(
    homeLiquidGlassEnabled = desktop.homeLiquidGlassEnabled,
    homeGlasmioEnabled = false,
    homeGlasmioDiffusion = if (mirrorGlasmio && desktop.homeLiquidGlassEnabled) desktop.homeGlasmioDiffusion else 0f,
    homeLargeFolderRadiusPercent = desktop.homeLargeFolderRadiusPercent,
    homeWidgetTintStrength = desktop.homeWidgetTintStrength,
    homeGlassBlurRadius = desktop.homeGlassBlurRadius,
    homeGlassRefractionPercent = desktop.homeGlassRefractionPercent,
)
