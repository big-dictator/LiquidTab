package io.github.offlineglass.rendering

import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import kotlin.math.min

/** Distance to the real symmetric panel contour, limited to the feather's reach. */
internal class AnimatedPanelEdgeFalloff(private val groupedSearch: Boolean = true) {
    private val bounds = RectF()
    private val segments = FloatArray(MAX_SEGMENTS * 4)
    private val groupBounds = FloatArray(MAX_SEGMENTS / SEGMENTS_PER_GROUP * 4)
    private var generation = -1
    private var lastReach = Float.NaN
    private var wasCircle = false
    private var valid = false

    fun bind(shader: RuntimeShader, path: Path, reach: Float, circle: Boolean): Boolean {
        if (path.isEmpty || reach <= 0f) return false
        val currentGeneration = path.generationId
        if (generation == currentGeneration && lastReach == reach && wasCircle == circle) return valid
        generation = currentGeneration
        lastReach = reach
        wasCircle = circle
        valid = false
        path.computeBounds(bounds, true)
        if (bounds.isEmpty) return false
        if (!circle) {
            val fineCount = sampleQuadrant(path, .12f)
            // Only more detailed curves need the second, still subpixel, approximation.
            val count = if (fineCount < 0) sampleQuadrant(path, .25f) else fineCount
            if (count <= 0) return false
            shader.setFloatUniform("edgeContour", segments)
            shader.setIntUniform("edgeSegmentCount", count)
            if (groupedSearch) {
                collectGroupBounds(count)
                shader.setFloatUniform("edgeContourGroups", groupBounds)
            }
        }
        shader.setFloatUniform("edgeCenter", bounds.centerX(), bounds.centerY())
        shader.setFloatUniform("edgeFeatherReach", reach)
        shader.setFloatUniform("edgeCircleRadius", if (circle) min(bounds.width(), bounds.height()) * .5f else 0f)
        valid = true
        return true
    }

    private fun sampleQuadrant(path: Path, tolerance: Float): Int {
        // Work in the top-left quadrant. The supplied panel shape is
        // symmetric, and the original Path remains the actual paint clip.
        val samples = path.approximate(tolerance)
        val cx = bounds.centerX()
        val cy = bounds.centerY()
        var count = 0
        for (index in 3 until samples.size step 3) {
            val ax = samples[index - 2] - cx
            val ay = samples[index - 1] - cy
            val dx = samples[index + 1] - cx - ax
            val dy = samples[index + 2] - cy - ay
            var start = 0f
            var end = 1f
            if (dx > 0f) end = minOf(end, -ax / dx)
            else if (dx < 0f) start = maxOf(start, -ax / dx)
            else if (ax > 0f) continue
            if (dy > 0f) end = minOf(end, -ay / dy)
            else if (dy < 0f) start = maxOf(start, -ay / dy)
            else if (ay > 0f) continue
            if (end <= start || (dx == 0f && dy == 0f)) continue
            if (count == MAX_SEGMENTS) return -1
            val offset = count++ * 4
            segments[offset] = ax + start * dx
            segments[offset + 1] = ay + start * dy
            segments[offset + 2] = (end - start) * dx
            segments[offset + 3] = (end - start) * dy
        }
        return count
    }

    private fun collectGroupBounds(count: Int) {
        for (first in 0 until count step SEGMENTS_PER_GROUP) {
            var left = Float.POSITIVE_INFINITY
            var top = Float.POSITIVE_INFINITY
            var right = Float.NEGATIVE_INFINITY
            var bottom = Float.NEGATIVE_INFINITY
            for (index in first until minOf(first + SEGMENTS_PER_GROUP, count)) {
                val i = index * 4
                val x = segments[i]
                val y = segments[i + 1]
                val endX = x + segments[i + 2]
                val endY = y + segments[i + 3]
                left = minOf(left, x, endX); top = minOf(top, y, endY)
                right = maxOf(right, x, endX); bottom = maxOf(bottom, y, endY)
            }
            val i = first / SEGMENTS_PER_GROUP * 4
            // Round outwards so the broad-phase test cannot cut off a segment.
            groupBounds[i] = Math.nextDown(left); groupBounds[i + 1] = Math.nextDown(top)
            groupBounds[i + 2] = Math.nextUp(right); groupBounds[i + 3] = Math.nextUp(bottom)
        }
    }

    companion object {
        private const val MAX_SEGMENTS = 32
        private const val SEGMENTS_PER_GROUP = 8
        fun source(bloom: String, groupedSearch: Boolean = true): String {
            val scan = if (!groupedSearch) segmentScan(0, MAX_SEGMENTS) else buildString {
                // Each loop has literal endpoints so AGSL can unroll uniform array reads.
                for (group in 0 until MAX_SEGMENTS / SEGMENTS_PER_GROUP) {
                    val first = group * SEGMENTS_PER_GROUP
                    appendLine("""
                        if (edgeSegmentCount > $first) {
                            float4 box = edgeContourGroups[$group];
                            float2 gap = max(max(box.xy - p, p - box.zw), float2(0.0));
                            if (dot(gap, gap) <= best + max(0.0001, best * 0.00001)) {
                                ${segmentScan(first, first + SEGMENTS_PER_GROUP)}
                            }
                        }
                    """.trimIndent())
                }
            }
            val groupUniform = if (groupedSearch) {
                "uniform float4 edgeContourGroups[${MAX_SEGMENTS / SEGMENTS_PER_GROUP}];"
            } else ""
            val source = ContinuousEdgeFalloff.source(bloom).replace("uniform shader edgeDistanceMask;", """
                uniform float2 edgeCenter;
                uniform float edgeFeatherReach;
                uniform float edgeCircleRadius;
                uniform int edgeSegmentCount;
                uniform float4 edgeContour[$MAX_SEGMENTS];
                $groupUniform
                float animatedEdgeDistance(float2 coord) {
                    float2 centered = coord - edgeCenter;
                    if (edgeCircleRadius > 0.0) {
                        return clamp(abs(length(centered) - edgeCircleRadius) / edgeFeatherReach, 0.0, 1.0);
                    }
                    float2 p = -abs(centered);
                    float best = edgeFeatherReach * edgeFeatherReach;
                    $scan
                    return sqrt(best) / edgeFeatherReach;
                }
            """.trimIndent())
            .replace("1.0 - float(edgeDistanceMask.eval(fragCoord).a)", "animatedEdgeDistance(fragCoord)")
            if (!groupedSearch) return source
            // Groups are visited in the old order. Only a strict lower-bound
            // miss skips work; projection, distance and all light math are unchanged.
            return source.replace("float normalizedDistance = animatedEdgeDistance(fragCoord);", "")
                .replace("half4 main(float2 fragCoord) {", """
                    half4 main(float2 fragCoord) {
                        float normalizedDistance = animatedEdgeDistance(fragCoord);
                        // At or beyond the feather reach the original
                        // smoothstep is exactly zero, regardless of light angle.
                        if (normalizedDistance >= 1.0) return half4(0.0);
                """.trimIndent())
        }

        private fun segmentScan(first: Int, end: Int): String = """
            for (int index = $first; index < $end; ++index) {
                if (index >= edgeSegmentCount) break;
                float4 segment = edgeContour[index];
                float2 v = p - segment.xy;
                float2 outside = max(max(min(float2(0.0), segment.zw) - v,
                    v - max(float2(0.0), segment.zw)), float2(0.0));
                if (dot(outside, outside) >= best) continue;
                float projection = clamp(dot(v, segment.zw) / max(dot(segment.zw, segment.zw), 0.000001), 0.0, 1.0);
                float2 delta = v - projection * segment.zw;
                best = min(best, dot(delta, delta));
            }
        """.trimIndent()
    }
}
