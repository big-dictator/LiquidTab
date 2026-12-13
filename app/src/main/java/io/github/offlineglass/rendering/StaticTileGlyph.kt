package io.github.offlineglass.rendering

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable

/** Resolve the end frame of a fresh animated glyph for the static preview. */
internal object StaticTileGlyph {
    // Measure actual ink once per artwork. Theme PNGs and vectors use different
    // transparent margins, sometimes with an off-centre viewport.
    fun visibleBounds(bitmap: Bitmap): RectF? {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        var left = w
        var top = h
        var right = -1
        var bottom = -1
        for (index in pixels.indices) {
            if (pixels[index] ushr 24 < 32) continue
            val x = index % w
            val y = index / w
            left = minOf(left, x)
            top = minOf(top, y)
            right = maxOf(right, x)
            bottom = maxOf(bottom, y)
        }
        if (right < left || bottom < top) return null
        return RectF(left.toFloat() / w, top.toFloat() / h, (right + 1f) / w, (bottom + 1f) / h)
    }

    fun measureBounds(drawable: Drawable): RectF? {
        val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val saved = Rect(drawable.bounds)
        return try {
            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
            drawable.draw(Canvas(bitmap))
            visibleBounds(bitmap)
        } finally {
            drawable.bounds = saved
            bitmap.recycle()
        }
    }

    fun paintedShare(drawable: AnimatedVectorDrawable): Float {
        val copy = drawable.constantState?.newDrawable()?.mutate() as? AnimatedVectorDrawable ?: return 1f
        val side = 48
        val target = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        try {
            copy.setBounds(0, 0, side, side)
            val canvas = Canvas(target)
            val pixels = IntArray(side * side)
            var extent = 0
            fun measure() {
                target.getPixels(pixels, 0, side, 0, 0, side, side)
                var left = side
                var top = side
                var right = -1
                var bottom = -1
                for (index in pixels.indices) {
                    if (Color.alpha(pixels[index]) <= 16) continue
                    val x = index % side
                    val y = index / side
                    left = minOf(left, x)
                    top = minOf(top, y)
                    right = maxOf(right, x)
                    bottom = maxOf(bottom, y)
                }
                extent = maxOf(extent, right - left + 1, bottom - top + 1)
            }
            copy.draw(canvas)
            measure()
            copy.start()
            copy.draw(canvas)
            copy.stop()
            target.eraseColor(Color.TRANSPARENT)
            copy.draw(canvas)
            measure()
            return if (extent > 0) extent.toFloat() / side else 1f
        } finally {
            target.recycle()
        }
    }

    fun finish(drawable: AnimatedVectorDrawable) {
        val original = Rect(drawable.bounds)
        val target = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            drawable.setBounds(0, 0, target.width, target.height)
            val canvas = Canvas(target)
            drawable.start()
            drawable.draw(canvas)
            drawable.stop()
            drawable.draw(canvas)
        } finally {
            drawable.bounds = original
            target.recycle()
        }
    }
}
