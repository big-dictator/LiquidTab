@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import io.github.neoruaa.glasmio.glass.render.highlight.NativeCasdfHighlightMaskFunctions
import io.github.neoruaa.glasmio.glass.render.highlight.NativeGlassEdgeFunctions
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.mi_home.DESKTOP_GLASMIO_OPTICS

internal fun GlassConfig.systemUiLightGain() = if (!outlineEnabled) 0f else
    2f * darkBarHighlightStrength * (1f - highlightTransparency)

// Regular glass, vertical key/fill. Use the library masks directly, including
// the diffuse lobe. Inset the exterior stroke since SystemUI clips at the face.
// The compositor owns the backdrop, so emit premultiplied light for SrcOver.
internal const val SYSTEM_UI_GLASMIO_LIGHT = NativeGlassEdgeFunctions + NativeCasdfHighlightMaskFunctions + """
    float systemUiKeyFill(float3 field, float dp, float gain) {
        return min(1.0, nativeCasdfHighlightCoverage(field.x, field.yz, dp, 0.0, 0.75) * 0.25 * gain);
    }
    // Match GlasmioHairlineFactory inside the clipped face. Its outer AA
    // comes from the canvas clip or the lock lens, exactly once.
    float4 systemUiGlassRim(float3 field, float dp, float night, float gain, float progress) {
        float3 inner = float3(field.x + 0.30 * dp, field.yz);
        if (inner.x <= -8.0 * dp) return float4(0.0);
        float outerAlpha = nativeGlassShapeCoverage(field, 1.0);
        float innerAlpha = nativeGlassShapeCoverage(inner, 1.0);
        float band = clamp((outerAlpha - innerAlpha) / max(outerAlpha, 0.000001), 0.0, 1.0);
        float ink = band * mix(70.0, 78.0, night) / 255.0 * progress;
        float spec = systemUiKeyFill(inner, dp, gain) * (1.0 - band);
        return float4(float3(spec), spec + ink);
    }
    float4 systemUiGlasmioHighlight(float3 field, float dp, float night, float gain) {
        if (gain <= 0.0 || field.x >= 0.71 || field.x <= -8.0 * dp) return float4(0.0);
        float spec = systemUiKeyFill(field, dp, gain);
        float threshold = mix(-0.27563736, 0.25881905, night);
        float3 insetField = float3(field.x + 0.5333333333 * dp, field.yz);
        float side = min(1.0, nativeGlassStrokeKeyFill(insetField, dp, 1.0, threshold) * 0.3 * gain);
        return float4(float3(spec), spec + (1.0 - spec) * side);
    }
"""

/** One program per drawable. The regular G2, round rect and circular paths
 * need no path sampling, distance bitmap or backdrop read during a resize. */
internal class SystemUiGlasmioLight(private val coverage: SystemUiEdgeCoverage = SystemUiEdgeCoverage()) {
    private val program = runCatching { RuntimeShader(SOURCE) }
        .onFailure { SystemUiGlass.diagnostic("Glasmio highlight shader: ${it.message}") }.getOrNull()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private var generation = -1
    private var lastGain = -1f
    private var lastHairline = 0f
    private var lastDensity = 0f
    private var lastDark = false
    private var lastKind = -1
    private var lastTop = -1f
    private var lastBottom = -1f
    private var lastWidth = 0
    private var lastHeight = 0

    fun draw(canvas: Canvas, path: Path, width: Int, height: Int, radius: Float, bottom: Float,
        smoothing: Float, circle: Boolean, density: Float, dark: Boolean, gain: Float,
        hairline: Float = 0f) {
        val shader = program ?: return
        if ((gain <= 0f && hairline <= 0f) || density <= 0f || path.isEmpty) return
        val kind = when {
            circle -> 2
            smoothing == SystemUiGlass.GLASMIO_CURVE -> 1
            smoothing == 0f -> 0
            else -> 3
        }
        if (kind != lastKind || width != lastWidth || height != lastHeight || radius != lastTop ||
            bottom != lastBottom || kind == 3 && generation != path.generationId) {
            shader.setFloatUniform("extent", width * .5f, height * .5f)
            shader.setFloatUniform("geometry", radius, bottom, kind.toFloat())
            if (kind == 3) shader.setFloatUniform("planes", coverage.project(path, width, height))
            lastWidth = width
            lastHeight = height
            lastTop = radius
            lastBottom = bottom
            lastKind = kind
            generation = path.generationId
        }
        if (lastDensity != density || lastDark != dark || lastGain != gain || lastHairline != hairline) {
            shader.setFloatUniform("light", density, if (dark) 1f else 0f, gain, hairline)
            paint.strokeWidth = 2f * ((if (hairline > 0f) 8.3f else 8f) * density + 1f)
            lastDensity = density
            lastDark = dark
            lastGain = gain
            lastHairline = hairline
        }
        paint.shader = shader
        val save = canvas.save()
        try {
            canvas.clipPath(path)
            canvas.drawPath(path, paint)
        } finally { canvas.restoreToCount(save) }
    }

    private companion object {
        const val SOURCE = DESKTOP_GLASMIO_OPTICS + SYSTEM_UI_GLASMIO_LIGHT + """
            uniform float2 extent;
            uniform float3 geometry;
            uniform float4 light;
            uniform float4 planes[${SystemUiEdgeCoverage.COUNT}];

            float3 lightField(float2 p) {
                float radius = p.y < 0.0 ? geometry.x : geometry.y;
                if (geometry.z < 1.5) return desktopG2(p, extent, float2(radius), geometry.z).zxy;
                if (geometry.z < 2.5) {
                    float r = length(p);
                    return float3(r - min(extent.x, extent.y), r > 0.0001 ? p / r : float2(0.0, 1.0));
                }
                float2 gap = extent - abs(p);
                float3 best = gap.x < gap.y ? float3(-gap.x, 1.0, 0.0) : float3(-gap.y, 0.0, 1.0);
                for (int i = 0; i < ${SystemUiEdgeCoverage.COUNT}; ++i) {
                    float4 plane = planes[i];
                    float d = (p.y < 0.0 ? plane.z : plane.w) - dot(gap, plane.xy);
                    if (d > best.x) best = float3(d, plane.xy);
                }
                return float3(best.x, best.yz * float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0));
            }
            half4 main(float2 xy) {
                float3 field = lightField(xy - extent);
                if (light.w > 0.0) return half4(systemUiGlassRim(field, light.x, light.y, light.z, light.w));
                return half4(systemUiGlasmioHighlight(field, light.x, light.y, light.z));
            }
        """
    }
}
