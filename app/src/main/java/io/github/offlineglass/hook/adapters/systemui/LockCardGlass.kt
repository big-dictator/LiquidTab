package io.github.offlineglass.hook.adapters.systemui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import io.github.offlineglass.hook.adapters.mi_home.DESKTOP_GLASMIO_OPTICS
import kotlin.math.ceil

/** The desktop optics are a compile-time string. No launcher hooks or settings
 * are loaded in SystemUI. Each plate reuses its program across frame updates. */
internal class LockCardGlass {
    private val program = RuntimeShader(LOCK_CARD_SHADER)
    var baseColor = 0
        private set
    var edge = 0f
        private set
    var hairline = false
        private set
    var continuous = false
        private set
    var density = 0f
        private set

    fun effect(width: Int, height: Int, scale: Float, inset: Int, top: Float, bottom: Float,
        fill: Int, lightGain: Float, smooth: Boolean, drawRim: Boolean): RenderEffect {
        program.setFloatUniform("extent", width * .5f, height * .5f)
        program.setFloatUniform("pad", inset.toFloat())
        program.setFloatUniform("density", scale)
        program.setFloatUniform("radii", top, bottom)
        program.setFloatUniform("curve", if (smooth) 1f else 0f)
        program.setFloatUniform("edge", lightGain, if (drawRim) 1f else 0f)
        program.setColorUniform("baseColor", fill)
        val effect = RenderEffect.createRuntimeShaderEffect(program, "content")
        baseColor = fill
        edge = lightGain
        hairline = drawRim
        continuous = smooth
        density = scale
        return effect
    }

    companion object {
        // Inner rays point into the card. Only the outermost dp needs exterior
        // pixels. Bound the guard even on tall expanded groups and media panels.
        fun inset(width: Int, height: Int, density: Float) =
            ceil((minOf(width, height) * .25f).coerceIn(16f * density, 24f * density) + 2f).toInt()
    }
}

private const val LOCK_CARD_SHADER = """
    uniform shader content;
    uniform float2 extent;
    uniform float2 radii;
    uniform float pad;
    uniform float density;
    uniform float curve;
    uniform float2 edge;
    layout(color) uniform half4 baseColor;

    $DESKTOP_GLASMIO_OPTICS
    $SYSTEM_UI_GLASMIO_LIGHT

    float4 lockCardTap(float2 p) {
        return float4(content.eval(clamp(p, float2(0.5), (extent + pad) * 2.0 - 0.5)));
    }

    // Like the AGSL desktop widget, approximate the footprint only along
    // stretched rays. RuntimeShader has no dFdx/dFdy.
    float4 lockCardRay(float2 p, float2 normal, float sd, float sizeDp, bool outer) {
        float shift = glasmioDisplacement(sd, sizeDp, outer);
        float2 pos = p + normal * (shift * density);
        float4 ray = lockCardTap(pos);
        if (shift == 0.0) return ray;
        float halfPixel = 0.5 / density;
        float span = density * abs(glasmioDisplacement(sd + halfPixel, sizeDp, outer)
                               - glasmioDisplacement(sd - halfPixel, sizeDp, outer));
        if (span <= 1.05) return ray;
        float2 d = normal * (0.2 * min(span, 24.0));
        float4 taps = lockCardTap(pos + d) + lockCardTap(pos - d)
                    + lockCardTap(pos + 2.0*d) + lockCardTap(pos - 2.0*d);
        return mix(ray, (ray + taps) * 0.2, smoothstep(1.05, 1.85, span));
    }

    half4 main(float2 p) {
        float2 center = extent + pad;
        float2 local = p - center;
        float2 gap = extent - abs(local);
        if (min(gap.x, gap.y) <= 0.0) return half4(0.0);
        float radius = local.y < 0.0 ? radii.x : radii.y;
        float3 shape = desktopG2(local, extent, float2(radius), curve);
        if (shape.z >= 0.0) return half4(0.0);
        float sizeDp = 2.0 * min(extent.x, extent.y) / density;
        float sd = shape.z / density;
        float4 ray = lockCardRay(p, shape.xy, sd, sizeDp, false);
        float weight = glasmioOuterWeight(sd);
        if (weight > 0.0) {
            float4 second = lockCardRay(p, shape.xy, sd, sizeDp, true);
            // A ray leaving the display can hit transparent padding.
            // Keep the incident light instead of punching a hole in the rim.
            ray = mix(ray, second + ray * (1.0 - second.a), weight);
        }
        // Keep wallpaper radiance and the native notification fill. The lock
        // screen must not switch tint recipes as the wallpaper animates.
        float2 ink = desktopInk(shape.z, 1.0, 0.53333333 * density);
        // Archived desktop rim: if (edge > 0.5) color = glasmioRim(color, ink.y, shape.x, darkWeight);
        float4 base = float4(baseColor);
        float alpha = (ray.a + base.a * (1.0 - ray.a)) * ink.x;
        float3 rgb = mix(ray.rgb, base.rgb, base.a);
        // desktopCoverage centers the visible edge one pixel inside the clip.
        float4 light = edge.y > 0.0
            ? systemUiGlassRim(float3(shape.z + 1.0, shape.xy), density, 1.0, edge.x, 1.0)
            : float4(0.0);
        return half4(rgb * ink.x * (1.0 - light.a) + light.rgb * alpha, alpha);
    }
"""
