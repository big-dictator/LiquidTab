package io.github.offlineglass.hook.adapters.apple_classical

import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.OvershootInterpolator
import kotlin.math.abs
import kotlin.math.roundToInt

/** The player keeps its height. Reverse gestures retarget the current spring position. */
internal class ClassicalPlayerMotion(private val host: View, private val changed: () -> Unit) {
    private val position = IntArray(2)
    private var animator: ValueAnimator? = null
    private var target = 0f
    private var initialX = 0f
    private var initialY = 0f
    private var lastY = 0f
    private var travel = 0f
    private var tracking = false
    private var vertical = false
    var progress = 0f
        private set

    fun observe(event: MotionEvent, playerTopOnScreen: Int) {
        val density = host.resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                host.rootView.getLocationOnScreen(position)
                val inset = host.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0
                tracking = event.rawY >= position[1] + inset + 72f * density && event.rawY < playerTopOnScreen
                initialX = event.rawX
                initialY = event.rawY
                lastY = initialY
                travel = 0f
                vertical = false
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                if (!vertical) {
                    val x = abs(event.rawX - initialX)
                    val y = abs(event.rawY - initialY)
                    val slop = ViewConfiguration.get(host.context).scaledTouchSlop
                    if (x > slop && x >= y) tracking = false
                    if (y <= slop || y <= x) return
                    vertical = true
                }
                val delta = lastY - event.rawY
                lastY = event.rawY
                if (delta * travel < 0f) travel = 0f
                travel += delta
                if (abs(travel) >= 12f * density) {
                    animate(if (travel > 0f) 1f else 0f)
                    travel = 0f
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> tracking = false
        }
    }

    private fun animate(value: Float) {
        if (value == target) return
        target = value
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, value).apply {
            duration = (440f * abs(value - progress)).roundToInt().coerceIn(240, 460).toLong()
            interpolator = OvershootInterpolator(1.1f)
            addUpdateListener {
                progress = it.animatedValue as Float
                changed()
            }
            start()
        }
    }

    fun expand() = animate(0f)

    fun reset() {
        animator?.cancel()
        animator = null
        tracking = false
        progress = 0f
        target = 0f
    }
}

