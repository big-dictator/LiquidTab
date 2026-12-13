package io.github.offlineglass.hook.adapters.securitycenter

import android.graphics.Color
import io.github.offlineglass.config.SidebarGlassSettings
import io.github.offlineglass.hook.adapters.personalassistant.AssistantDesktopWidgetEffect
import io.github.offlineglass.hook.adapters.personalassistant.AssistantLiveGlass

/** HyperOS BionicsToken layout. PassBlur feeds the refractive shader on the owning
 * node; an ordinary backdrop filter can only sample this overlay's render target. */
internal object SidebarMaterial {
    // Both HyperOS glass shader paths multiply token[31] by 0.85 before
    // sampling about the panel center. Cancel only that intrinsic magnification.
    private const val UNIT_BACKDROP_SCALE = 1f / 0.85f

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
        return t
    }
}
