package io.github.offlineglass.rendering

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.os.Bundle
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.setBottomBarSquircle

/** Debug-only synthetic surfaces. Never reads an application's window or backdrop. */
internal object GlassEdgeColorProbe {
    private enum class Edge {
        CACHED, FALLBACK, ANIMATED_PILL, ANIMATED_CIRCLE
    }

    fun run(): Bundle = runCatching {
        val base = GlassHostLayout.BLOOM_STROKE_DUAL_SHADER
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var samples = 0
        for (edge in Edge.entries) {
            val circle = edge == Edge.ANIMATED_CIRCLE
            val width = if (circle) 48f else 96f
            val shape = Path().apply {
                when (edge) {
                    Edge.ANIMATED_CIRCLE -> addCircle(24f, 24f, 24f, Path.Direction.CW)
                    Edge.ANIMATED_PILL -> setBottomBarSquircle(RectF(0f, 0f, width, 48f), 24f, .65f)
                    else -> addRoundRect(0f, 0f, width, 48f, 24f, 24f, Path.Direction.CW)
                }
            }
            val animated = edge == Edge.ANIMATED_PILL || circle
            val shader = when (edge) {
                Edge.CACHED -> GlassEdgeHighlight.shader()
                Edge.FALLBACK -> RuntimeShader(base)
                else -> GlassEdgeHighlight.animatedPanelShader()
            }
            configure(shader, width)
            if (animated) check(GlassEdgeHighlight.prepareAnimatedPanelEdge(shader, shape, 6f, circle))

            fun render(background: Int, transparency: Float, dark: Boolean = false): IntArray {
                val bitmap = BoundedContourGpuProbe.renderNode(120, 72) { canvas ->
                    canvas.drawColor(background)
                    canvas.translate(12f, 12f)
                    paint.shader = shader
                    paint.alpha = 255
                    if (edge != Edge.FALLBACK) {
                        check(GlassEdgeHighlight.drawContinuousLight(canvas, shape, paint, shader,
                            reach = 6f, dark = dark, transparency = transparency, circle = circle))
                    } else {
                        shader.setFloatUniform("whiteLight", 1f)
                        shader.setFloatUniform("featherBand", 1f)
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 3f
                        paint.alpha = GlassEdgeHighlight.fallbackLightAlpha(255, false, transparency)
                        canvas.drawPath(shape, paint)
                    }
                }
                return try {
                    IntArray(120 * 72).also { bitmap.getPixels(it, 0, 120, 0, 0, 120, 72) }
                } finally { bitmap.recycle() }
            }
            for (background in listOf(Color.WHITE, 0xffd6e2ed.toInt(), 0xff8293a3.toInt())) {
                val full = render(background, 0f)
                val faded = render(background, .5f)
                val disabled = render(background, 1f)
                check(disabled.all { it == background }) { "100% transparency must emit no light" }
                var addedLight = false
                for (i in full.indices) for (shift in intArrayOf(0, 8, 16)) {
                    val bg = background ushr shift and 255
                    val bright = full[i] ushr shift and 255
                    val dim = faded[i] ushr shift and 255
                    check(bright >= dim && dim >= bg) { "Light mode must not darken the underlying color" }
                    if (bright > bg) addedLight = true
                    samples++
                }
                if (background != Color.WHITE) check(addedLight) { "Non-white backgrounds should show the highlight" }
            }
            if (animated) {
                val background = 0xff262628.toInt()
                val lit = render(background, 0f, dark = true)
                check(lit.any { it != background }) { "Animated dark edge must remain visible" }
                check(lit[36 * 120 + 12 + (width / 2f).toInt()] == background) {
                    "Animated feather must stay at the edge"
                }
                check(render(background, 1f, dark = true).all { it == background })
            }
        }
        Bundle().apply { putBoolean("passed", true); putInt("channelSamples", samples) }
    }.getOrElse { error -> Bundle().apply { putBoolean("passed", false); putString("error", error.stackTraceToString()) } }

    internal fun configure(shader: RuntimeShader, width: Float) {
        shader.setFloatUniform("halfView", width / 2f, 24f)
        shader.setFloatUniform("highlightAlpha", .8f)
        shader.setColorUniform("strokeColor", Color.WHITE)
        shader.setFloatUniform("strokeAlphaMul", .12f)
        shader.setFloatUniform("lightDir1", 1f, 0f, 0f)
        shader.setFloatUniform("lightDir2", 0f, 1f, 0f)
        shader.setColorUniform("lightColor1", Color.WHITE)
        shader.setColorUniform("lightColor2", Color.WHITE)
        shader.setFloatUniform("lightIntensity1", 1f)
        shader.setFloatUniform("lightIntensity2", .4f)
        shader.setFloatUniform("featherBand", 0f)
    }
}
