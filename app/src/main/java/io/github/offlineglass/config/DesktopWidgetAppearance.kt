package io.github.offlineglass.config

internal const val DESKTOP_WIDGET_SETTINGS_PACKAGE = "com.miui.home"

/** The assistant owns its lifecycle and header settings, and uses Home's widget appearance. */
internal fun GlassConfig.withDesktopWidgetAppearance(desktop: GlassConfig): GlassConfig = copy(
    homeLiquidGlassEnabled = desktop.homeLiquidGlassEnabled,
    homeLargeFolderRadiusPercent = desktop.homeLargeFolderRadiusPercent,
    homeLargeFolderCurvePercent = desktop.homeLargeFolderCurvePercent,
    homeWidgetTintStrength = desktop.homeWidgetTintStrength,
    homeGlassHighlightStrength = desktop.homeGlassHighlightStrength,
    homeGlassBlurRadius = desktop.homeGlassBlurRadius,
    homeGlassRefractionPercent = desktop.homeGlassRefractionPercent,
)
