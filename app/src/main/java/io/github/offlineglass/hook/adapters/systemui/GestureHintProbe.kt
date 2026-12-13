package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import io.github.offlineglass.config.LocalSettings
import kotlin.math.abs

/** Debug-only fixture, independent of live windows and user preferences. */
internal object GestureHintProbe {
    fun run(context: Context): Bundle {
        val cases = LocalSettings.verifyGestureHintStorage(context)
        val frame = Rect(41, 120, 1261, 204)
        val pill = RectF(451.4f, 42.75f, 768.6f, 56.25f)
        val crop = Rect(frame)
        SystemUiCardBars.cropPill(crop, pill)
        check(frame.contains(crop) && crop.width() < frame.width() && crop.height() < frame.height())
        val invalid = Rect(frame)
        SystemUiCardBars.cropPill(invalid, RectF())
        SystemUiCardBars.cropPill(invalid, RectF(0f, Float.NaN, 20f, 20f))
        check(invalid == frame)
        val full = Bitmap.createBitmap(frame.width(), frame.height(), Bitmap.Config.ARGB_8888)
        val small = Bitmap.createBitmap(crop.width(), crop.height(), Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var pixels = 0
        try {
            val reference = Canvas(full)
            val actual = Canvas(small)
            actual.translate((frame.left - crop.left).toFloat(), (frame.top - crop.top).toFloat())
            for (alpha in listOf(110, 255)) for (opacity in listOf(0, 64, 128, 220, 255)) {
                full.eraseColor(Color.TRANSPARENT)
                small.eraseColor(Color.TRANSPARENT)
                paint.alpha = alpha
                val save = reference.saveLayerAlpha(0f, 0f, frame.width().toFloat(), frame.height().toFloat(), opacity)
                reference.drawRoundRect(pill, 7f, 7f, paint)
                reference.restoreToCount(save)
                paint.alpha = SystemUiGestureHint.fadedAlpha(alpha, opacity)
                actual.drawRoundRect(pill, 7f, 7f, paint)
                for (y in 0 until full.height) for (x in 0 until full.width) {
                    val u = x + frame.left - crop.left
                    val v = y + frame.top - crop.top
                    val value = if (u in 0 until small.width && v in 0 until small.height) small.getPixel(u, v) else 0
                    check(abs(Color.alpha(full.getPixel(x, y)) - Color.alpha(value)) <= 2)
                    pixels++
                }
            }
        } finally {
            full.recycle()
            small.recycle()
        }
        return Bundle().apply {
            putInt("settingsCases", cases)
            putInt("alphaPixels", pixels)
            putInt("sourceArea", frame.width() * frame.height())
            putInt("croppedArea", crop.width() * crop.height())
        }
    }
}
