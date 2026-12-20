package io.github.offlineglass.hook.adapters.mi_home

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Local equivalent of home_glasmio::Corner for the manager preview and Android widget outlines.
 * Keep the last quadrant so moving/repainting an unchanged card costs no extra solves or IPC.
 */
internal class DesktopGlasmioCorner {
    internal companion object {
        const val REACH = 1.52866495f
        const val STEPS = 64
    }

    private val x = FloatArray(STEPS + 1)
    private val y = FloatArray(STEPS + 1)
    private var spanX = 0f
    private var spanY = 0f
    private var bendX = 0f
    private var bendY = 0f
    private var strength = -1f

    private fun tangent(bend: Float, span: Float, gap: Float): Float {
        if (span >= REACH) return bend
        val k = (1f - (span-gap)/(REACH-span)).coerceIn(0f,1f)
        return bend + (1f-bend)*k*k*(3f-2f*k)
    }

    private fun distance(dx: Float, dy: Float): Float {
        val qx = maxOf(1f - dx, 0f)
        val qy = maxOf(1f - dy, 0f)
        val round = sqrt(qx*qx + qy*qy) - 1f + minOf(1f - minOf(dx, dy), 0f)
        if (strength == 0f) return round
        val shoulder = (1f - dx/spanX).coerceIn(0f,1f) * (1f - dy/spanY).coerceIn(0f,1f)
        val stretch = 1f + 1.3f * maxOf(strength-1f, 0f) * shoulder * shoulder
        val a = maxOf(1f - dx*stretch/REACH, 0f)
        val b = maxOf(1f - dy*stretch/REACH, 0f)
        val t = minOf(a,b) / maxOf(a,b,1e-6f)
        val d = sqrt(a*a+b*b)
        val p = ((((-.926054f*t+3.15601f)*t-3.64122f)*t+1.26803f)*t+.268531f)*t*t
        val raw = d + 1f - 1f/(1f-p*d.coerceIn(0f,1f))
        val weight = ((if (b > a) 1f else -1f)*(t-1f)+.5f).coerceIn(0f,1f)
        val u = maxOf(1f-dx*stretch,0f)
        val v = maxOf(1f-dy*stretch,0f)
        val alternate = 1f + (sqrt(u*u+v*v)-1f)/REACH
        val base = REACH + (1f-REACH)*maxOf(bendX,bendY)
        val tx = tangent(bendX,spanX,dx*stretch)
        val ty = tangent(bendY,spanY,dy*stretch)
        val field = minOf(base - minOf(dx,dy)*stretch,0f) +
            REACH*(raw-1f+(alternate-raw)*(tx+(ty-tx)*weight))
        return if (strength >= 1f) field else round + (field - round)*strength
    }

    private fun sample(sx: Float, sy: Float, curve: Float) {
        if (sx == spanX && sy == spanY && strength == curve) return
        spanX = sx
        spanY = sy
        strength = curve
        bendX = (2.89155704f*(1f-sx/REACH)).coerceIn(0f,1f)
        bendY = (2.89155704f*(1f-sy/REACH)).coerceIn(0f,1f)
        y[0] = sy
        x[STEPS] = sx
        for (j in 1 until STEPS) {
            val theta = j * (Math.PI * .5 / STEPS)
            val angle = theta + .075 * sin(4 * theta)
            val vx = cos(angle).toFloat()
            val vy = sin(angle).toFloat()
            var lo = 0f
            var hi = 1f/maxOf(vx,vy)
            repeat(16) {
                val k = (lo+hi)*.5f
                if (distance(sx*(1f-k*vx),sy*(1f-k*vy)) > 0f) hi = k else lo = k
            }
            x[j] = sx*(1f-lo*vx)
            y[j] = sy*(1f-lo*vy)
        }
    }

    internal inline fun outline(left: Float, top: Float, width: Float, height: Float, radius: Float,
                curve: Float, vertex: (Float, Float, Boolean) -> Unit) {
        val r = minOf(radius,width*.5f,height*.5f)
        if (r <= 0f) {
            vertex(left,top,true)
            vertex(left+width,top,false)
            vertex(left+width,top+height,false)
            vertex(left,top+height,false)
            return
        }
        sample(minOf(REACH,width*.5f/r), minOf(REACH,height*.5f/r), curve.coerceIn(0f,2f))
        for (corner in 0..3) {
            val right = corner == 1 || corner == 2
            val bottom = corner >= 2
            for (j in 0..STEPS) {
                val step = if (corner % 2 == 0) j else STEPS-j
                val dx = x[step]*r
                val dy = y[step]*r
                vertex(if (right) left+width-dx else left+dx,
                    if (bottom) top+height-dy else top+dy, corner == 0 && j == 0)
            }
        }
    }
}
