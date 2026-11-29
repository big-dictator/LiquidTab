package io.github.offlineglass.rendering

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Bundle
import io.github.offlineglass.hook.setBottomBarSquircle
import kotlin.math.abs

/** Compares both variants in one hardware frame using only synthetic backgrounds. */
internal object FeedCollapsePerfProbe {
    fun run(): Bundle = runCatching {
        val edge = compare(340, 74, 20) { canvas, i, optimized ->
            val widths = floatArrayOf(313.5f, 167f, 97.75f, 52f, 48f)
            val width = widths[i % widths.size]
            val radius = 24f
            val shape = RectF(9.25f, 11.75f, 9.25f + width, 59.75f)
            val smoothing = if (i / 5 % 2 == 0) .65f else -.85f
            val circle = i % widths.size == widths.lastIndex
            val path = Path().apply {
                if (circle) addCircle(shape.centerX(), shape.centerY(), radius, Path.Direction.CW)
                else setBottomBarSquircle(shape, radius, smoothing)
            }
            val shader = if (optimized) GlassEdgeHighlight.animatedPanelShader()
                else GlassEdgeHighlight.animatedPanelReferenceShader()
            GlassEdgeColorProbe.configure(shader, width)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
            val dark = i / 10 > 0
            canvas.drawColor(if (dark) 0xff262628.toInt() else 0xffafb7bf.toInt())
            canvas.clipPath(path)
            check(GlassEdgeHighlight.drawContinuousLight(canvas, path, paint, shader,
                reach = if (i % 2 == 0) 6f else 2.75f, dark = dark,
                transparency = if (i % 3 == 0) .45f else 0f, circle = circle))
        }
        var cropWidth = 0
        val light = compare(512, 144, 12) { canvas, i, optimized ->
            val left = floatArrayOf(-4.25f, 4.25f, 215.25f, 464.25f)[i % 4]
            val rect = RectF(left, 11.75f, left + 56f + (i / 4) * 16f, 129.75f)
            val radius = 26f
            val smoothing = if (i % 2 == 0) .65f else -.85f
            val blur = floatArrayOf(1f, 2.6f, 3.35f)[i / 4]
            val shift = 3.125f
            val path = Path().apply { setBottomBarSquircle(rect, radius, smoothing) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            canvas.drawColor(0xff929dac.toInt())
            canvas.clipPath(path)
            for (slot in 0..1) {
                val node = RenderNode("CollapsePerfProbe")
                val recording = if (optimized) {
                    CollapsedSyntheticLighting.begin(node, 512, 144, rect.left - shift, rect.right + shift, blur)
                } else {
                    node.setPosition(0, 0, 512, 144)
                    node.beginRecording(512, 144)
                }
                if (slot == 0) {
                    paint.blendMode = BlendMode.SRC_OVER
                    paint.color = Color.argb(82, 0, 0, 0)
                    recording.drawPath(path, paint)
                } else {
                    paint.blendMode = BlendMode.PLUS
                    val copy = Path()
                    path.offset(-shift, -1.25f, copy)
                    paint.color = Color.argb(53, 0x64, 0xc8, 0xff)
                    recording.drawPath(copy, paint)
                    path.offset(shift * .9f, -.625f, copy)
                    paint.color = Color.argb(37, 0xff, 0xa0, 0xd8)
                    recording.drawPath(copy, paint)
                }
                node.endRecording()
                node.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
                canvas.drawRenderNode(node)
                if (optimized) cropWidth += node.width
            }
        }
        val movingLight = RenderNode("CollapsePerfProbeMovingLight")
        for (index in 0..60) {
            val left = index * .45f
            val right = left + 170f + index * .45f
            CollapsedSyntheticLighting.begin(movingLight, 1084, 174, left, right, 2.8f)
            movingLight.endRecording()
            check(movingLight.width == 256 && movingLight.left == 0) { "The animated layer was resized or moved unnecessarily" }
        }
        movingLight.discardDisplayList()
        Bundle().apply {
            putBoolean("passed", true)
            putInt("edgePixels", edge.pixels)
            putInt("edgeRoundedPixels", edge.roundedPixels)
            putInt("lightingPixels", light.pixels)
            putInt("lightingRoundedPixels", light.roundedPixels)
            putInt("lightingWidthPercent", cropWidth * 100 / (512 * 12 * 2))
        }
    }.getOrElse { error -> Bundle().apply { putBoolean("passed", false); putString("error", error.stackTraceToString()) } }

    private data class Comparison(val pixels: Int, val roundedPixels: Int)

    private fun compare(width: Int, height: Int, cases: Int, draw: (Canvas, Int, Boolean) -> Unit): Comparison {
        val bitmap = BoundedContourGpuProbe.renderNode(width * 2, height * cases) { canvas ->
            for (i in 0 until cases) for (side in 0..1) {
                val state = canvas.save()
                canvas.translate((side * width).toFloat(), (i * height).toFloat())
                canvas.clipRect(0, 0, width, height)
                draw(canvas, i, side != 0)
                canvas.restoreToCount(state)
            }
        }
        try {
            val before = IntArray(width * height * cases)
            val after = IntArray(before.size)
            bitmap.getPixels(before, 0, width, 0, 0, width, height * cases)
            bitmap.getPixels(after, 0, width, width, 0, width, height * cases)
            var roundedPixels = 0
            for (index in before.indices) {
                if (before[index] == after[index]) continue
                roundedPixels++
                for (shift in 0..24 step 8) {
                    val delta = abs((before[index] ushr shift and 255) - (after[index] ushr shift and 255))
                    check(delta <= 1) {
                        "${width}x$height case ${index / (width * height)}, (${index % width}, ${index / width % height}): " +
                            "${before[index].toUInt().toString(16)} != ${after[index].toUInt().toString(16)}"
                    }
                }
            }
            check(roundedPixels <= before.size / 1000) { "Too many rounded pixels: $roundedPixels / ${before.size}" }
            return Comparison(before.size, roundedPixels)
        } finally { bitmap.recycle() }
    }
}
