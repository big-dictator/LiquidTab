package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import kotlin.math.roundToInt

/** Visible drawable bounds in ImageView coordinates, before any optical offset. */
internal class MediaIconBounds(val view: ImageView) {
    val box = RectF()
    private val iconInk = RectF()
    private var measured: Drawable? = null
    var visible = false
        private set

    fun read(): RectF? {
        val drawable = view.drawable
        visible = view.visibility == View.VISIBLE && drawable != null && !drawable.bounds.isEmpty && view.width > 0
        if (!visible || drawable == null) return null
        if (drawable !== measured) {
            measureIcon(drawable)
            measured = drawable
        }
        val b = drawable.bounds
        box.set(b.left + b.width() * iconInk.left, b.top + b.height() * iconInk.top,
            b.left + b.width() * iconInk.right, b.top + b.height() * iconInk.bottom)
        view.imageMatrix.mapRect(box)
        box.offset(view.paddingLeft.toFloat(), view.paddingTop.toFloat())
        visible = box.intersect(0f, 0f, view.width.toFloat(), view.height.toFloat()) && !box.isEmpty
        return if (visible) box else null
    }

    private fun measureIcon(source: Drawable) {
        iconInk.set(0f, 0f, 1f, 1f)
        val bounds = source.bounds
        val scale = minOf(1f, 128f / maxOf(bounds.width(), bounds.height()))
        val width = (bounds.width() * scale).roundToInt().coerceAtLeast(1)
        val height = (bounds.height() * scale).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val sample = source.constantState?.newDrawable(view.resources)?.mutate()?.apply {
                state = source.state
                level = source.level
                layoutDirection = source.layoutDirection
                setBounds(bounds)
            } ?: source
            val canvas = Canvas(bitmap)
            canvas.scale(width.toFloat() / bounds.width(), height.toFloat() / bounds.height())
            canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            sample.draw(canvas)
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val boundsPx = Rect(width, height, 0, 0)
            for (y in 0 until height) for (x in 0 until width) {
                if ((pixels[y * width + x] ushr 24) < 16) continue
                boundsPx.left = minOf(boundsPx.left, x)
                boundsPx.right = maxOf(boundsPx.right, x + 1)
                boundsPx.top = minOf(boundsPx.top, y)
                boundsPx.bottom = maxOf(boundsPx.bottom, y + 1)
            }
            if (boundsPx.isEmpty) iconInk.setEmpty() else iconInk.set(boundsPx.left.toFloat() / width, boundsPx.top.toFloat() / height,
                boundsPx.right.toFloat() / width, boundsPx.bottom.toFloat() / height)
        } catch (_: RuntimeException) {
            // Remote output devices may supply artwork that only supports hardware drawing.
        } finally {
            bitmap.recycle()
        }
    }
}
