package io.github.offlineglass.hook.adapters.securitycenter

import android.graphics.Color
import android.view.View
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.SidebarGlassSettings
import io.github.offlineglass.config.SidebarMode
import io.github.offlineglass.config.sidebarMode
import io.github.offlineglass.hook.adapters.personalassistant.AssistantDesktopWidgetEffect
import io.github.offlineglass.hook.adapters.personalassistant.AssistantLiveGlass

/** HyperOS BionicsToken layout. PassBlur feeds the refractive shader on the owning
 * node; an ordinary backdrop filter can only sample this overlay's render target. */
internal object SidebarMaterial {
    // Both HyperOS glass shader paths multiply token[31] by 0.85 before
    // sampling about the panel center. Cancel only that intrinsic magnification.
    private const val UNIT_BACKDROP_SCALE = 1f / 0.85f

    data class Appearance(val mode: SidebarMode, val spec: AssistantDesktopWidgetEffect.Spec,
                          val rangeDp: Float = 0f, val tintPercent: Int = 0) {
        fun material(host: View, videoTint: Int?): AssistantDesktopWidgetEffect.Spec {
            val tint = videoTint ?: if (mode == SidebarMode.LEGACY)
                AssistantLiveGlass.widgetTint(AssistantLiveGlass.isDark(host), tintPercent) else Color.TRANSPARENT
            return if (tint == spec.tint) spec else spec.copy(tint = tint)
        }
    }

    // Project before comparing settings. Hidden sliders and Home's material
    // switch must never rebuild the Glasmio layer or re-enable a native panel.
    fun appearance(config: GlassConfig): Appearance? = when (val mode = config.sidebarMode) {
        SidebarMode.NATIVE -> null
        SidebarMode.GLASMIO -> Appearance(mode, AssistantDesktopWidgetEffect.Spec(
            Color.TRANSPARENT, 0f, 0f, 0f, config.outlineEnabled, glasmio = true))
        SidebarMode.LEGACY -> Appearance(mode, AssistantDesktopWidgetEffect.Spec(
            Color.TRANSPARENT, config.sidebarGlassBlurDp, config.sidebarGlassRefractionStrengthPercent / 100f,
            kotlin.math.round(config.sidebarLegacyHighlightPercent * 10f) / 1000f, config.outlineEnabled),
            config.sidebarGlassRefractionRangeDp, config.assistantWidgetTintPercent)
    }

    fun token(spec: AssistantDesktopWidgetEffect.Spec, density: Float, rangeDp: Float, original: FloatArray?): FloatArray {
        val t = original?.clone() ?: FloatArray(AssistantLiveGlass.TOKEN_SIZE)
        // Neutral input grading. Preserve the vendor extension tail, including
        // its shape treatment. The original panel still supplies the outline.
        t[4] = 0f
        t[5] = 1f
        // HWUI adds brightness * alpha to RGB in both sample paths.
        t[6] = 0f
        t[7] = 0f
        // smoothstep(darkerRange.x, darkerRange.y, luma) also runs at darker=0.
        t[8] = 0f
        t[9] = 1f
        t[10] = 0f
        t[11] = Color.red(spec.tint) / 255f
        t[12] = Color.green(spec.tint) / 255f
        t[13] = Color.blue(spec.tint) / 255f
        t[14] = 0f
        t[15] = 0f
        t[16] = 0f
        t[17] = 1f // color power
        t[18] = 1f // composite the sampled image at full opacity
        // HWUI differentiates the height field and flattens it at 85% of the band.
        // Square its residual height so the last bent ray meets the flat interior.
        val refraction = spec.refraction.coerceAtLeast(0f)
        // Keep a positive width for HWUI's edge math even at zero refraction.
        val band = (rangeDp * density).coerceAtLeast(1f)
        t[19] = band
        t[20] = 2f
        // The outer ray uses (thickness - band). Keep its direction at low settings,
        // easing IOR to air instead of letting thickness cross below the band.
        t[21] = band + (20f * maxOf(1f, refraction) - SidebarGlassSettings.DEFAULT_REFRACTION_RANGE) * density
        t[22] = 0f
        t[23] = 0f
        t[24] = 0f
        t[25] = -.6f
        t[26] = .8f
        t[27] = 0f
        // The widget rim composites its own directional light over the live material.
        t[28] = 0f
        t[29] = 0f
        t[30] = 1f
        t[31] = UNIT_BACKDROP_SCALE
        t[32] = if (rangeDp > 0f) 1f + .5f * minOf(1f, refraction) else 1f
        t[33] = 1f
        t[34] = 0f
        t[35] = 0f
        // HWUI applies unShade as the final RGB mix after refraction.
        t[36] = Color.alpha(spec.tint) / 255f
        if (spec.glasmio) {
            // PassBlur only imports the underlying window. The local filter owns
            // both rays, the themed coating and rim. Apply toolbox tint last.
            t[19] = 1f
            t[21] = 1f
            t[32] = 1f
            t[36] = 0f
        }
        return t
    }
}
