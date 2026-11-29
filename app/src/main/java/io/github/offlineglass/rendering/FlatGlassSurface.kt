package io.github.offlineglass.rendering

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Reuses the live contour without creating a sampling layer or optical shader. */
internal object FlatGlassSurface {
    fun draw(canvas: Canvas, path: Path, paint: Paint, color: Int, dark: Boolean,
             density: Float, outlined: Boolean, opacity: Int = 255) {
        paint.color = color or 0xff000000.toInt()
        paint.alpha = opacity
        val previousStyle = paint.style
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
        if (outlined) outline(canvas, path, paint, dark, density, opacity)
        paint.style = previousStyle
    }

    fun outline(canvas: Canvas, path: Path, paint: Paint, dark: Boolean,
                density: Float, opacity: Int = 255) {
        val saved = canvas.save()
        val previousColor = paint.color
        val previousWidth = paint.strokeWidth
        val previousStyle = paint.style
        try {
            canvas.clipPath(path)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f * density
            paint.color = if (dark) 0x38ffffff else 0x28000000
            paint.alpha = paint.alpha * opacity / 255
            canvas.drawPath(path, paint)
        } finally {
            paint.style = previousStyle
            paint.strokeWidth = previousWidth
            paint.color = previousColor
            canvas.restoreToCount(saved)
        }
    }
}
