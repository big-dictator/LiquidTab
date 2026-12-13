package io.github.offlineglass.hook.adapters.telegram

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.View
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame

/** Preserve native multicolor pixels in the lens input, before refraction. */
internal class TelegramArtwork {
    private val tint = Paint().apply { blendMode = BlendMode.SRC_ATOP }
    private var lastAccent: Int? = null

    fun draw(canvas: Canvas, frame: AdapterNavigationFrame, tabs: List<TelegramTab>) {
        if (!frame.hideSelectedForOptics) {
            drawRow(canvas, frame, tabs, coverageOnly = false)
            return
        }

        val accent = frame.accentColor
        if (lastAccent != accent) {
            // Zero coverage -> accent. Any native badge/avatar coverage,
            // including antialiased edges -> transparent. SRC_ATOP keeps the
            // original artwork alpha and never paints the transparent gaps.
            tint.colorFilter = ColorMatrixColorFilter(floatArrayOf(
                0f, 0f, 0f, 0f, Color.red(accent).toFloat(),
                0f, 0f, 0f, 0f, Color.green(accent).toFloat(),
                0f, 0f, 0f, 0f, Color.blue(accent).toFloat(),
                0f, 0f, 0f, -255f, 255f,
            ))
            lastAccent = accent
        }
        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        // Isolate the row from the glass backdrop. Both passes use identical
        // transforms, including icon-only mode and hidden entries.
        val row = canvas.saveLayer(0f, 0f, w, h, null)
        try {
            drawRow(canvas, frame, tabs, coverageOnly = false)
            canvas.saveLayer(0f, 0f, w, h, tint)
            drawRow(canvas, frame, tabs, coverageOnly = true)
        } finally {
            canvas.restoreToCount(row)
        }
    }

    private fun drawRow(
        canvas: Canvas, frame: AdapterNavigationFrame, tabs: List<TelegramTab>, coverageOnly: Boolean,
    ) {
        frame.enabledIndices.forEachIndexed { visual, index ->
            val tab = tabs.getOrNull(index) ?: return@forEachIndexed
            val cell = tab.cell
            val centerY = if (frame.iconOnly) tab.icon.top + tab.icon.height / 2f else cell.height / 2f
            val centerX = 4f * frame.density + (visual + .5f) * frame.slotWidth
            val scale = if (frame.glasmio && tab.icon.height > 0) frame.glasmioIconPx / tab.icon.height
                else minOf(frame.height.toFloat() / cell.height, frame.slotWidth / cell.width) *
                frame.extraScale * frame.iconScale
            val saved = canvas.save()
            try {
                canvas.translate(centerX, frame.height / 2f)
                canvas.scale(scale, scale)
                canvas.translate(-cell.width / 2f, -centerY)
                if (coverageOnly) drawCoverage(canvas, tab)
                else if (frame.glasmio && frame.iconOnly) {
                    val visibility = tab.label.visibility
                    try {
                        tab.label.setTransitionVisibility(View.INVISIBLE)
                        cell.draw(canvas)
                    } finally { tab.label.setTransitionVisibility(visibility) }
                } else cell.draw(canvas)
            } finally {
                canvas.restoreToCount(saved)
            }
        }
    }

    private fun drawCoverage(canvas: Canvas, tab: TelegramTab) {
        // Telegram draws counters itself after dispatching its children. Skip
        // only the animation and text for this synchronous recording. This
        // preserves the exact native counter shape, count, scale and avatar.
        val textVisibility = tab.label.visibility
        val animationVisibility = tab.animation.visibility
        try {
            if (!tab.isAvatar) tab.animation.setTransitionVisibility(View.INVISIBLE)
            tab.label.setTransitionVisibility(View.INVISIBLE)
            tab.cell.draw(canvas)
        } finally {
            tab.label.setTransitionVisibility(textVisibility)
            if (!tab.isAvatar) tab.animation.setTransitionVisibility(animationVisibility)
        }
    }
}
