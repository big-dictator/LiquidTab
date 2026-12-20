package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RuntimeShader
import kotlin.math.cos
import kotlin.math.sin

/** Subpixel alpha for the outer edge of the already shaped material. The glass
 * shader continues to receive the actual path for normals, lighting and refraction. */
internal class SystemUiEdgeCoverage(private val paddedMaterial: Boolean = false) {
    private val coverage by lazy { runCatching { RuntimeShader(SOURCE) }
        .onFailure { SystemUiGlass.diagnostic("edge coverage shader: ${it.message}") }.getOrNull() }
    private val planes = FloatArray(COUNT * 4)
    private var generation = -1
    private var clipGeneration = -1
    private var extent = 0f
    private var opaqueInset = FEATHER
    private var lastWidth = -1
    private var lastHeight = -1

    fun clip(canvas: Canvas, path: Path, width: Int, height: Int): Boolean {
        if (!canvas.isHardwareAccelerated || width <= 0 || height <= 0 || path.isEmpty) return false
        val shader = coverage ?: return false
        project(path, width, height)
        if (clipGeneration != path.generationId) {
            shader.setFloatUniform("size", width.toFloat(), height.toFloat())
            shader.setFloatUniform("limits", extent, opaqueInset)
            shader.setFloatUniform("planes", planes)
            shader.setFloatUniform("padded", if (paddedMaterial) 1f else 0f)
            clipGeneration = path.generationId
        }
        canvas.clipShader(shader)
        return true
    }

    // Share the same projections with the highlight on non-analytic curves.
    fun project(path: Path, width: Int, height: Int): FloatArray {
        if (generation != path.generationId || width != lastWidth || height != lastHeight) {
            // A rounded rectangle is convex and horizontally symmetric. Project
            // the actual contour onto corner normals, keeping the two ends separate.
            val points = path.approximate(.08f)
            extent = 0f
            opaqueInset = FEATHER
            for (i in 0 until COUNT) {
                val nx = normals[i * 2]
                val ny = normals[i * 2 + 1]
                var top = Float.POSITIVE_INFINITY
                var bottom = Float.POSITIVE_INFINITY
                var j = 0
                while (j < points.size) {
                    val x = points[j + 1]
                    val y = points[j + 2]
                    val dx = minOf(x, width - x) * nx
                    top = minOf(top, dx + y * ny)
                    bottom = minOf(bottom, dx + (height - y) * ny)
                    j += 3
                }
                planes[i * 4] = nx
                planes[i * 4 + 1] = ny
                planes[i * 4 + 2] = top
                planes[i * 4 + 3] = bottom
                // Beyond this distance only the straight edge can affect coverage.
                val limit = maxOf(top, bottom) + FEATHER
                extent = maxOf(extent, limit / minOf(nx, ny))
                opaqueInset = maxOf(opaqueInset, limit / (nx + ny))
            }
            clipGeneration = -1
            generation = path.generationId
            lastWidth = width
            lastHeight = height
        }
        return planes
    }

    companion object {
        const val COUNT = 24
        private const val FEATHER = 1.5f
        private val normals = FloatArray(COUNT * 2).apply {
            for (i in 0 until COUNT) {
                val angle = (i + .5) * Math.PI / (2 * COUNT)
                this[2 * i] = cos(angle).toFloat()
                this[2 * i + 1] = sin(angle).toFloat()
            }
        }
        private const val SOURCE = """
            uniform float2 size;
            uniform float2 limits;
            uniform float padded;
            uniform float4 planes[$COUNT];
            half4 main(float2 xy) {
                float2 p = min(xy, size - xy);
                float d = min(p.x, p.y);
                if (d >= limits.y) return half4(1.0);
                if (max(p.x, p.y) < limits.x) {
                    for (int i = 0; i < $COUNT; ++i) {
                        float4 plane = planes[i];
                        float offset = xy.y < size.y * 0.5 ? plane.z : plane.w;
                        d = min(d, dot(p, plane.xy) - offset);
                    }
                }
                // The padded native source has valid color on both sides of
                // the boundary. A pixel centered on the boundary is half covered.
                if (padded > 0.5) return half4(clamp(d + 0.5, 0.0, 1.0));
                return half4(smoothstep(0.0, $FEATHER, d));
            }
        """
    }
}
