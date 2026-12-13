package io.github.offlineglass.rendering

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import io.github.offlineglass.hook.SpringFloat

/** Expansion and touch-local illumination for a standalone glass surface. */
internal class GlassButtonPressFeedback(private val surface: View) {
    private val edgeBounds = RectF()
    private val matrix = Matrix()
    private val screen = IntArray(2)
    private val light = RadialGradient(0f, 0f, 1f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = light }
    private var progress = 0f
    private var x = 0f
    private var y = 0f
    private var downAt = 0L
    private val spring = SpringFloat(0f, 300f, .55f, .001f) { value, _ ->
        progress = value
        val scale = 1f + (4f / 48f) * value.coerceIn(-.2f, 1.2f)
        surface.scaleX = scale
        surface.scaleY = scale
        surface.invalidate()
    }
    private val finish = Runnable { spring.animateTo(0f) }

    fun pressAtScreen(x: Float, y: Float): Boolean {
        if (!surface.isShown || surface.width <= 0 || surface.height <= 0) return false
        surface.getLocationOnScreen(screen)
        val localX = (x - screen[0]) / surface.width
        val localY = (y - screen[1]) / surface.height
        if (localX !in 0f..1f || localY !in 0f..1f) return false
        press(localX, localY)
        return true
    }

    fun press(relativeX: Float, relativeY: Float) {
        surface.removeCallbacks(finish)
        x = relativeX.coerceIn(0f, 1f)
        y = relativeY.coerceIn(0f, 1f)
        downAt = SystemClock.uptimeMillis()
        if (progress < .2f) spring.snapTo(.2f)
        spring.animateTo(1f)
    }

    fun release(completeTap: Boolean) {
        surface.removeCallbacks(finish)
        val delay = if (completeTap) downAt + 65L - SystemClock.uptimeMillis() else 0L
        if (delay > 0L) surface.postDelayed(finish, delay) else finish.run()
    }

    fun reset() {
        surface.removeCallbacks(finish)
        spring.snapTo(0f)
    }

    fun drawLight(canvas: Canvas, edge: Path) {
        if (progress <= 0f) return
        edge.computeBounds(edgeBounds, true)
        val radius = maxOf(edgeBounds.width() * .65f, edgeBounds.height())
        if (radius <= 0f) return
        matrix.setScale(radius, radius)
        matrix.postTranslate(edgeBounds.left + x * edgeBounds.width(), edgeBounds.top + y * edgeBounds.height())
        light.setLocalMatrix(matrix)
        paint.alpha = (progress.coerceIn(0f, 1f) * 255f).toInt()
        val save = canvas.save()
        canvas.clipPath(edge)
        canvas.drawRect(edgeBounds, paint)
        canvas.restoreToCount(save)
    }
}
