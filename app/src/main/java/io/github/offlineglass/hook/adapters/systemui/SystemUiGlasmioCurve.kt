package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Path
import io.github.offlineglass.hook.adapters.mi_home.DesktopGlasmioCorner

/** Shared by panel clips, MiDrawGlassPath, shadows and the layout editors. */
internal object SystemUiGlasmioCurve {
    private const val STEPS = DesktopGlasmioCorner.STEPS
    private const val REACH = DesktopGlasmioCorner.REACH

    // The field is scale invariant. Most rows share one full shoulder, even
    // when the radius changes. Keep a bounded set for truncated ends as well.
    private class Quadrant {
        var sx = 0f
        var sy = 0f
        val x = FloatArray(STEPS + 1)
        val y = FloatArray(STEPS + 1)
    }

    private class Cache {
        private val solver = DesktopGlasmioCorner()
        private val entries = Array(6) { Quadrant() }
        private var next = 0

        fun quadrant(width: Float, height: Float, r: Float): Quadrant {
            val sx = minOf(REACH, width * .5f / r)
            val sy = minOf(REACH, height * .5f / r)
            for (entry in entries) if (entry.sx == sx && entry.sy == sy) return entry
            val entry = entries[next]
            next = (next + 1) % entries.size
            var i = 0
            solver.outline(0f, 0f, sx * 2f, sy * 2f, 1f, 1f) { x, y, _ ->
                if (i <= STEPS) {
                    entry.x[i] = x
                    entry.y[i++] = y
                }
            }
            entry.sx = sx
            entry.sy = sy
            return entry
        }
    }

    private val cache = ThreadLocal.withInitial { Cache() }

    // Native glass accepts lines and quadratics. Interpolate the desktop
    // samples directly so every consumer gets the very same closed path.
    private fun corner(path: Path, index: Int, width: Float, height: Float, radius: Float) {
        val right = index == 1 || index == 2
        val bottom = index >= 2
        val ox = if (right) width else 0f
        val oy = if (bottom) height else 0f
        if (radius <= 0f) {
            if (index == 0) path.moveTo(ox, oy) else path.lineTo(ox, oy)
            return
        }
        val q = cache.get()!!.quadrant(width, height, radius)
        val rx = if (right) -radius else radius
        val ry = if (bottom) -radius else radius
        val step = if (radius <= 128f) 4 else 2
        val stride = if (right == bottom) step else -step
        var i = if (stride > 0) 0 else STEPS
        var x = ox + rx * q.x[i]
        var y = oy + ry * q.y[i]
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        repeat(STEPS / step) {
            val mid = i + stride / 2
            i += stride
            val endX = ox + rx * q.x[i]
            val endY = oy + ry * q.y[i]
            val cx = 2f * (ox + rx * q.x[mid]) - .5f * (x + endX)
            val cy = 2f * (oy + ry * q.y[mid]) - .5f * (y + endY)
            path.quadTo(cx.coerceIn(minOf(x, endX), maxOf(x, endX)),
                cy.coerceIn(minOf(y, endY), maxOf(y, endY)), endX, endY)
            x = endX
            y = endY
        }
    }

    fun setContour(out: Path, width: Float, height: Float, radius: Float, bottomRadius: Float = radius) {
        out.rewind()
        if (width <= 0f || height <= 0f) return
        val top = SystemUiMaterial.fittedRadius(width, height, radius)
        val bottom = SystemUiMaterial.fittedRadius(width, height, bottomRadius)
        for (i in 0..3) corner(out, i, width, height, if (i < 2) top else bottom)
        out.close()
    }

    fun contour(width: Float, height: Float, radius: Float, bottomRadius: Float = radius): Path =
        Path().also { setContour(it, width, height, radius, bottomRadius) }
}
