package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Path
import android.graphics.PathIterator
import android.graphics.RectF
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.asAndroidPath
import io.github.offlineglass.hook.setBottomBarSquircle
import top.yukonga.miuix.kmp.squircle.addSquircleRect

internal object SystemUiGlassCurve {
    private const val MAX_ERROR_PX = 0.05
    private const val MAX_SPLITS = 8
    private const val CORNER_SAMPLES = 17

    fun stackDetail(width: Float, height: Float, radius: Float, continuous: Boolean): Path =
        if (continuous) contour(width, height, radius, slider = true)
        else Path().apply { addRoundRect(0f, 0f, width, height, radius, radius, Path.Direction.CW) }

    // Sample the same corner the editor draws. Each ray is parameterized by
    // y / (x + y) in corner coordinates, so the lens needs no trigonometry.
    fun cornerRim(path: Path, width: Float, height: Float, extentX: Float, extentY: Float): FloatArray {
        val points = path.approximate(.12f)
        val cornerX = width - extentX
        val cornerY = minOf(extentY, height * .5f)
        return FloatArray(CORNER_SAMPLES) { sample ->
            val y = sample.toFloat() / (CORNER_SAMPLES - 1)
            val x = 1f - y
            var boundary = Float.POSITIVE_INFINITY
            for (i in 3 until points.size step 3) {
                val ax = (points[i - 2] - cornerX) / extentX
                val ay = (cornerY - points[i - 1]) / extentY
                val bx = (points[i + 1] - cornerX) / extentX
                val by = (cornerY - points[i + 2]) / extentY
                val sideA = ax * y - ay * x
                val sideB = bx * y - by * x
                if ((sideA >= 0f) == (sideB >= 0f)) continue
                val fraction = sideA / (sideA - sideB)
                val distance = ax + ay + (bx + by - ax - ay) * fraction
                if (distance > 0f) boundary = minOf(boundary, distance)
            }
            if (boundary.isFinite()) boundary else 1f
        }
    }

    fun contour(width: Float, height: Float, radius: Float, bottomRadius: Float = radius,
        slider: Boolean = false, preserveRadiusExtent: Boolean = false): Path {
        if (slider) return Path().apply { setBottomBarSquircle(RectF(0f, 0f, width, height), radius, -1f) }
        if (radius != bottomRadius) {
            // Compose two MIUIX contours in geometry space. Both have straight
            // sides at the midline, including when either end has square corners.
            fun end(r: Float, from: Float, to: Float): Path {
                val half = Path().apply { addRect(0f, from, width, to, Path.Direction.CW) }
                return contour(width, height, r, preserveRadiusExtent = preserveRadiusExtent)
                    .apply { check(op(half, Path.Op.INTERSECT)) }
            }
            val mid = height * .5f
            return end(radius, 0f, mid).apply { check(op(end(bottomRadius, mid, height), Path.Op.UNION)) }
        }
        if (radius <= 0f) return Path().apply { addRect(0f, 0f, width, height, Path.Direction.CW) }
        return ComposePath().apply {
            if (preserveRadiusExtent) addSquircleRect(width, height, radius, 1f, true)
            else addSquircleRect(width = width, height = height, cornerRadius = radius)
        }.asAndroidPath()
    }

    @JvmOverloads
    fun build(width: Float, height: Float, radius: Float, bottomRadius: Float = radius,
        slider: Boolean = false, preserveRadiusExtent: Boolean = false): Path {
        val squircle = contour(width, height, radius, bottomRadius, slider, preserveRadiusExtent)
        val native = Path().apply { fillType = squircle.fillType }
        val points = FloatArray(8)
        val iterator = squircle.pathIterator
        while (iterator.hasNext()) when (iterator.next(points, 0)) {
            PathIterator.VERB_MOVE -> native.moveTo(points[0], points[1])
            PathIterator.VERB_LINE -> native.lineTo(points[2], points[3])
            PathIterator.VERB_QUAD -> native.quadTo(points[2], points[3], points[4], points[5])
            PathIterator.VERB_CUBIC -> cubic(native, points[0].toDouble(), points[1].toDouble(),
                points[2].toDouble(), points[3].toDouble(), points[4].toDouble(), points[5].toDouble(),
                points[6].toDouble(), points[7].toDouble(), 0)
            PathIterator.VERB_CLOSE -> native.close()
            PathIterator.VERB_DONE -> break
            else -> error("Unsupported native glass path segment")
        }
        // Skia's convexity classifier rejects these subdivided quadratic contours.
        // The native glass prepass accepts them. Verify the extent and use the
        // per-segment error bound above to constrain the approximation.
        val bounds = RectF()
        native.computeBounds(bounds, true)
        check(!native.isEmpty && kotlin.math.abs(bounds.left) <= MAX_ERROR_PX &&
            kotlin.math.abs(bounds.top) <= MAX_ERROR_PX &&
            kotlin.math.abs(bounds.right - width) <= MAX_ERROR_PX &&
            kotlin.math.abs(bounds.bottom - height) <= MAX_ERROR_PX) {
            "Native glass curve bounds changed"
        }
        return native
    }

    // MiDrawGlassPath accepts lines and quadratics. The maximum difference
    // of degree-elevated control points bounds the whole curve's error.
    private fun cubic(out: Path, ax: Double, ay: Double, bx: Double, by: Double,
        cx: Double, cy: Double, dx: Double, dy: Double, depth: Int) {
        val qx = (3 * (bx + cx) - ax - dx) * .25
        val qy = (3 * (by + cy) - ay - dy) * .25
        val e1 = kotlin.math.hypot(bx - (ax + 2 * qx) / 3, by - (ay + 2 * qy) / 3)
        val e2 = kotlin.math.hypot(cx - (dx + 2 * qx) / 3, cy - (dy + 2 * qy) / 3)
        if (maxOf(e1, e2) <= MAX_ERROR_PX) {
            out.quadTo(qx.toFloat(), qy.toFloat(), dx.toFloat(), dy.toFloat())
            return
        }
        check(depth < MAX_SPLITS) { "Glass curve exceeds approximation bound" }
        val x1 = (ax + bx) / 2; val y1 = (ay + by) / 2
        val x2 = (bx + cx) / 2; val y2 = (by + cy) / 2
        val x3 = (cx + dx) / 2; val y3 = (cy + dy) / 2
        val x4 = (x1 + x2) / 2; val y4 = (y1 + y2) / 2
        val x5 = (x2 + x3) / 2; val y5 = (y2 + y3) / 2
        val x6 = (x4 + x5) / 2; val y6 = (y4 + y5) / 2
        cubic(out, ax, ay, x1, y1, x4, y4, x6, y6, depth + 1)
        cubic(out, x6, y6, x5, y5, x3, y3, dx, dy, depth + 1)
    }
}
