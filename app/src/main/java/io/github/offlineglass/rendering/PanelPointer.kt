package io.github.offlineglass.rendering

import android.graphics.Path
import android.graphics.RuntimeShader
import io.github.offlineglass.hook.GlassHostLayout
import kotlin.math.abs

/** Host-local shoulders and tip. Negative depth points above the body. */
internal data class PanelPointer(val left: Float, val tip: Float, val right: Float, val depth: Float) {
    fun appendTo(outline: Path, pointer: Path, edgeY: Float) {
        if (depth == 0f || tip <= left || tip >= right) return
        val tipY = edgeY + depth
        val insideY = edgeY + if (depth < 0f) 1f else -1f
        // Equally spaced x controls make each cubic a smoothstep height profile.
        pointer.rewind()
        pointer.moveTo(left, edgeY)
        val rise = (tip - left) / 3f
        pointer.cubicTo(left + rise, edgeY, tip - rise, tipY, tip, tipY)
        val fall = (right - tip) / 3f
        pointer.cubicTo(tip + fall, tipY, right - fall, edgeY, right, edgeY)
        pointer.lineTo(right, insideY)
        pointer.lineTo(left, insideY)
        pointer.close()
        outline.op(pointer, Path.Op.UNION)
    }

    fun bind(shader: RuntimeShader, width: Int, height: Int, padding: Float) {
        // The ordinary button occupies the body only. Backdrop sampling still
        // uses the complete popup, including the protrusion and its padding.
        shader.setFloatUniform("size", width.toFloat(), height - abs(depth))
        shader.setFloatUniform("offset", -padding, -padding + minOf(depth, 0f))
        shader.setFloatUniform("pointerGeometry", left, tip, right, depth)
        shader.setFloatUniform("continuousShape", 1f)
    }

    companion object {
        val source: String by lazy {
            val shape = GlassHostLayout.ROUNDED_RECT_SDF
            val roundedRect = shape.substring(shape.indexOf("float radiusAt("))
            val geometry = """
                uniform float continuousShape;
                uniform float4 pointerGeometry;
                float3 continuousContour(float2 p) {
                    float2 halfSize = size * 0.5;
                    float2 q = p - halfSize;
                    float radius = radiusAt(q, cornerRadii);
                    float sd = sdRoundedRect(q, halfSize, radius);
                    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
                    float2 normal = gradSdRoundedRect(q, halfSize, gradRadius);
                    float4 g = pointerGeometry;
                    float side = sign(g.w);
                    float edgeDistance = side * q.y - halfSize.y;
                    if (p.x > g.x && p.x < g.z && side * q.y > 0.0 && g.y > g.x && g.z > g.y) {
                        float span = p.x < g.y ? g.y - g.x : g.y - g.z;
                        float t = clamp(1.0 + (p.x - g.y) / span, 0.0, 1.0);
                        float height = abs(g.w) * t * t * (3.0 - 2.0 * t);
                        float slope = abs(g.w) * 6.0 * t * (1.0 - t) / span;
                        float band = max(min(refractionHeight, halfSize.y), 1.0);
                        float weight = smoothstep(-band, 0.0, edgeDistance);
                        // Limit lateral convergence of rays at the tiny tip.
                        // The body uses the original button lens, including its depth curve.
                        float narrow = min(g.y - g.x, g.z - g.y);
                        float gain = narrow * narrow /
                            max(narrow * narrow + 6.0 * abs(g.w * refractionAmount), 1.0);
                        sd -= height * weight;
                        normal.x -= slope * gain * weight;
                    }
                    return float3(sd, normal);
                }
            """.trimIndent()
            GlassHostLayout.ROUNDED_RECT_REFRACTION_SHADER.replace(shape, roundedRect + geometry)
        }
    }
}
