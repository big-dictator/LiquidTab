package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.util.LruCache
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Equal-radius Impeller geometry used by the launcher's liquid widget and folder material. */
internal object AssistantDesktopWidgetCurve {
    // Octant fit data from Flutter's RoundSuperellipseParam (BSD-3-Clause, Flutter Authors).
    // The Xiaomi renderer has the same eleven pairs and extrapolation coefficients.
    private val exponents = doubleArrayOf(2.0, 2.18349805, 2.33888662, 2.48660575,
        2.62226596, 2.75148990, 3.36298265, 4.08649929, 4.85481134, 5.62945551, 6.43023796)
    private val joinFactors = doubleArrayOf(1.13276676, 1.20311921, 1.28698796, 1.36351941,
        1.44717976, 1.53385819, 1.98288283, 2.23811846, 2.47563463, 2.72948597, 2.98020421)
    private const val CIRCLE_GAP = .2928932309150696
    private val fourthGap = 1.0 - .5.pow(.25)

    private data class Point(val x: Double, val y: Double)
    private data class Dimensions(val width: Float, val height: Float, val radius: Float)
    private class Geometry(val top: Octant, val right: Octant)
    private val geometries = LruCache<Dimensions, Geometry>(16)

    private class Octant(val a: Double, val inset: Double, val radius: Double) {
        val exponent: Double
        val joinX: Double
        val joinY: Double
        val circleX: Double
        val circleY: Double
        val arcRadius: Double

        init {
            val ratio = (2.0 * a / radius).coerceAtLeast(2.0)
            val factor: Double
            if (ratio > 5.0) {
                exponent = exponents.last() + 1.559599389 * (ratio - 5.0)
                factor = joinFactors.last() + .522807185 * (ratio - 5.0)
            } else {
                val index = if (ratio < 2.5) (ratio - 2.0) * 10.0 else 5.0 + (ratio - 2.5) * 2.0
                val i = min(index.toInt(), exponents.lastIndex - 1)
                val t = index - i
                exponent = exponents[i] + (exponents[i + 1] - exponents[i]) * t
                factor = joinFactors[i] + (joinFactors[i + 1] - joinFactors[i]) * t
            }
            val x = 1.0 - 1.0 / factor
            joinX = a * x
            joinY = a * (1.0 - x.pow(exponent)).pow(1.0 / exponent)
            val tangent = (joinX / joinY).pow(exponent - 1.0)
            val d = (joinX - tangent * joinY) / (1.0 - tangent)
            val diagonal = a - CIRCLE_GAP * radius
            val r = (diagonal - d) * sqrt(2.0)
            val dx = diagonal - joinX
            val dy = diagonal - joinY
            val chord = hypot(dx, dy)
            val normalScale = if (chord > 0) sqrt((r*r - chord*chord*.25).coerceAtLeast(0.0)) / chord else 0.0
            circleX = (joinX + diagonal) * .5 + dy * normalScale
            circleY = (joinY + diagonal) * .5 - dx * normalScale
            arcRadius = hypot(joinX - circleX, joinY - circleY)
        }

        fun bind(shader: RuntimeShader, octantName: String, arcName: String, top: Boolean) {
            shader.setFloatUniform(octantName, if (top) 0f else inset.toFloat(),
                if (top) inset.toFloat() else 0f, a.toFloat(), exponent.toFloat())
            shader.setFloatUniform(arcName, joinX.toFloat(), joinY.toFloat(), circleX.toFloat(), circleY.toFloat())
        }

        private fun nativeY(x: Double): Double = if (x <= joinX) {
            a * (1.0 - (x/a).pow(exponent)).coerceAtLeast(0.0).pow(1.0/exponent)
        } else {
            circleY + sqrt((arcRadius*arcRadius - (x-circleX)*(x-circleX)).coerceAtLeast(0.0))
        }

        private fun nativeDistance(x: Double, y: Double): Double {
            if (x > joinX) return hypot(x-circleX, y-circleY) - arcRadius
            val qx = (x/a).coerceAtLeast(.000001)
            val qy = (y/a).coerceAtLeast(.000001)
            val px = qx.pow(exponent)
            val py = qy.pow(exponent)
            val sum = (px + py).coerceAtLeast(1e-12)
            val norm = sum.pow(1.0/exponent)
            val gradient = hypot(px/qx, py/qy) * norm / (sum*a)
            return if (gradient < .000001) -a else (norm-1.0) / gradient
        }

        // Evaluate the launcher's rounded/fourth-power signed-distance approximations.
        // Blending these distances (not boundary points) keeps the content clip on the
        // zero crossing used by the actual liquid shader at intermediate slider positions.
        private fun otherDistance(x: Double, y: Double, fourth: Boolean): Double {
            val dx = x - a + radius
            val dy = y - a + radius
            if (!fourth || dx <= 0 || dy <= 0) {
                return hypot(dx.coerceAtLeast(0.0), dy.coerceAtLeast(0.0)) -
                    radius + min(maxOf(dx, dy), 0.0)
            }
            val scale = maxOf(dx, dy)
            val u = dx / scale
            val v = dy / scale
            val q = sqrt(sqrt(u*u*u*u + v*v*v*v))
            return (scale*q - radius) * q*q*q / hypot(u*u*u, v*v*v)
        }

        private fun boundaryY(x: Double, curve: Double): Double {
            val otherWeight = abs(curve-1.0)
            val dx = (x-a+radius).coerceAtLeast(0.0) / radius
            val power = if (curve > 1.0) 4.0 else 2.0
            val otherY = a-radius + radius*(1.0-dx.pow(power)).coerceAtLeast(0.0).pow(1.0/power)
            if (otherWeight == 1.0) return otherY
            val vendorY = nativeY(x)
            if (otherWeight == 0.0) return vendorY
            var lo = min(vendorY, otherY)
            var hi = maxOf(vendorY, otherY)
            while (hi-lo > .005) {
                val mid = (lo+hi)*.5
                val distance = (1.0-otherWeight)*nativeDistance(x, mid) +
                    otherWeight*otherDistance(x, mid, curve > 1.0)
                if (distance > 0) hi = mid else lo = mid
            }
            return (hi+lo)*.5
        }

        fun points(curve: Double): List<Point> {
            val points = ArrayList<Point>()
            val gap = CIRCLE_GAP + (fourthGap-CIRCLE_GAP)*(curve-1.0).coerceAtLeast(0.0)
            val end = a-radius*gap
            points.add(Point(0.0, a+inset))
            fun append(x0: Double, y0: Double, x1: Double, y1: Double, depth: Int) {
                val xm = (x0+x1)*.5
                val ym = boundaryY(xm, curve)
                // Octant slope is at most one. This vertical tolerance bounds the
                // chord error without tessellating the flat spans of a wide card.
                if (depth < 14 && abs(ym-(y0+y1)*.5) > .025) {
                    append(x0, y0, xm, ym, depth+1)
                    append(xm, ym, x1, y1, depth+1)
                } else {
                    points.add(Point(x1, y1+inset))
                }
            }
            append(0.0, a, end, end, 0)
            return points
        }
    }

    private fun geometry(width: Float, height: Float, radius: Float): Geometry {
        val key = Dimensions(width, height, radius)
        geometries.get(key)?.let { return it }
        val w = key.width*.5
        val h = key.height*.5
        val top = Octant(w, h-w, radius.toDouble())
        return Geometry(top, if (w == h) top else Octant(h, w-h, radius.toDouble()))
            .also { geometries.put(key, it) }
    }

    fun bind(shader: RuntimeShader, rect: RectF, radius: Float, curve: Float, density: Float) {
        if (curve <= 0f || radius <= 0f || rect.isEmpty) return
        // Impeller computes the original quadrant parameters before physical scaling. Preserve
        // that coordinate order even at the diagonal where the two optical octants meet.
        val width = rect.width() / density
        val height = rect.height() / density
        val shape = geometry(width, height, minOf(radius / density, width*.5f, height*.5f))
        shader.setFloatUniform("shapeOrigin", rect.left, rect.top)
        shader.setFloatUniform("logicalCenter", width*.5f, height*.5f)
        shape.top.bind(shader, "topOctant", "topArc", true)
        shape.right.bind(shader, "rightOctant", "rightArc", false)
        shader.setFloatUniform("arcRadii", shape.top.arcRadius.toFloat(), shape.right.arcRadius.toFloat())
    }

    fun setPath(path: Path, rect: RectF, radius: Float, curve: Float) {
        path.rewind()
        if (rect.isEmpty) return
        val r = radius.coerceIn(0f, min(rect.width(),rect.height())*.5f)
        if (r == 0f || curve <= 0f) {
            path.addRoundRect(rect, r, r, Path.Direction.CW)
            return
        }
        val shape = geometry(rect.width(), rect.height(), r)
        val strength = curve.coerceIn(0f,2f).toDouble()
        val top = shape.top.points(strength)
        val right = if (shape.right === shape.top) top else shape.right.points(strength)
        val quadrant = ArrayList<Point>(top.size + right.size - 1)
        quadrant.addAll(top)
        for (i in right.size-2 downTo 0) quadrant.add(Point(right[i].y, right[i].x))
        val cx = rect.centerX()
        val cy = rect.centerY()
        path.moveTo(cx, rect.top)
        for (corner in 0..3) {
            val sx = if (corner < 2) 1 else -1
            val sy = if (corner == 0 || corner == 3) -1 else 1
            for (j in 1 until quadrant.size) {
                val p = quadrant[if (corner%2 == 0) j else quadrant.lastIndex-j]
                path.lineTo(cx + sx*p.x.toFloat(), cy + sy*p.y.toFloat())
            }
        }
        path.close()
    }
}
