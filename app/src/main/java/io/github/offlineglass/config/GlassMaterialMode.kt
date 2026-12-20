package io.github.offlineglass.config

/** Material only: this never owns native view binding, layout or navigation. */
internal enum class GlassMaterialMode {
    LIQUID, FROSTED, SOLID, CLEAR;

    companion object {
        fun resolve(solid: Boolean, liquid: Boolean, blurRadius: Float): GlassMaterialMode = when {
            solid -> SOLID
            liquid -> LIQUID
            blurRadius > 0f -> FROSTED
            else -> CLEAR
        }

        fun usesIndependentSettings(packageName: String): Boolean =
            packageName == "com.miui.home" || packageName == "com.android.systemui"

        /** Do not change adapter-owned calibration while in liquid mode. */
        fun forHost(raw: GlassConfig, adapted: GlassConfig, packageName: String): GlassConfig {
            val policy = if (usesIndependentSettings(packageName)) adapted.materialMode else raw.materialMode
            val solid = policy == SOLID || (policy == LIQUID && adapted.solidBarEnabled)
            val liquid = policy == LIQUID && adapted.liquidGlassEnabled && !solid
            val blur = when (policy) {
                SOLID, CLEAR -> 0f
                FROSTED -> if (usesIndependentSettings(packageName)) adapted.blurRadius else raw.blurRadius
                LIQUID -> adapted.blurRadius
            }
            return adapted.copy(
                solidBarEnabled = solid,
                liquidGlassEnabled = liquid,
                glassmioEnabled = raw.glassmioEnabled && liquid && !usesIndependentSettings(packageName),
                outlineEnabled = adapted.outlineEnabled ||
                    (raw.glassmioEnabled && liquid && !usesIndependentSettings(packageName)),
                glasmioBarHeight = raw.glasmioBarHeight,
                glasmioTransparency = raw.glasmioTransparency,
                glasmioDiffusionFill = raw.glasmioDiffusionFill,
                glasmioBlendWeight = raw.glasmioBlendWeight,
                glasmioDarkRollOff = raw.glasmioDarkRollOff,
                glasmioBlurRadius = raw.glasmioBlurRadius,
                blurRadius = blur,
                backdropCapture = adapted.backdropCapture && !solid && (liquid || blur > 0f),
                nativeBlur = false,
                topGradientBlurEnabled = raw.topGradientBlurEnabled,
                bottomGradientBlurEnabled = raw.bottomGradientBlurEnabled,
            )
        }
    }
}

internal val GlassConfig.materialMode: GlassMaterialMode
    get() = GlassMaterialMode.resolve(solidBarEnabled, liquidGlassEnabled, blurRadius)

/** App-specific modes for the two system surfaces do not inherit the manager's switches. */
internal fun GlassConfig.materialDefaultsFor(packageName: String): GlassConfig {
    if (!GlassMaterialMode.usesIndependentSettings(packageName)) return this
    val independent = GlassConfig()
    return copy(
        liquidGlassEnabled = independent.liquidGlassEnabled,
        solidBarEnabled = independent.solidBarEnabled,
        blurRadius = independent.blurRadius,
        systemUiExtraBlurRadius = independent.systemUiExtraBlurRadius,
    )
}

/** The registry resolves package aliases to the same navigation adapter key. */
internal fun supportsBottomEdgeBlur(adapterKey: String?): Boolean = when (adapterKey) {
    null, "douyin", "tiktok", "hongguo" -> false
    else -> true
}
