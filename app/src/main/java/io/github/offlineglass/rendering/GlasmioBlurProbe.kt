@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.rendering

import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import io.github.neoruaa.glasmio.glass.nativeNavigationGlassFilter
import io.github.neoruaa.glasmio.glass.navigationGlassGeometryProfile
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScopeImpl
import io.github.offlineglass.config.GlasmioFace
import io.github.offlineglass.hook.adapters.xhs.XhsGlassFace

/** Debug-only contrast test. Use synthetic stripes and the standalone Glasmio
 * mip passes so a RenderNode can run them without a window or atlas producer. */
internal object GlasmioBlurProbe {
    fun run(): Bundle = runCatching {
        val scope = object : BackdropEffectScopeImpl() {
            override val shape: Shape = CircleShape
        }
        val result = Bundle()
        try {
            for (height in listOf(50, 58, 64)) {
                scope.size = Size(320f, height.toFloat())
                val profile = navigationGlassGeometryProfile(height.toFloat())
                fun contrast(radius: Float, fog: Float, stripe: Int = 40): Int {
                    val config = GlasmioFace(transparency = 100f, diffusionFill = fog,
                        blendWeight = 0f, blurRadius = radius)
                    val effect = XhsGlassFace.probeFace(config) {
                        scope.apply {
                            nativeNavigationGlassFilter(profile, isDark = true,
                                blurRadius = profile.blurRadius, refractionEnabled = true, clear = false,
                                sourceOrigin = Offset(96f, 128f - height / 2f),
                                sourceSize = Size(512f, 256f), useAtlas = false)
                        }
                        checkNotNull(scope.renderEffect).asAndroidRenderEffect()
                    }
                    val image = BoundedContourGpuProbe.renderNode(512, 256, effect) { canvas ->
                        canvas.drawColor(Color.BLACK)
                        val white = Paint().apply { color = Color.WHITE }
                        // At an 8 px stripe width the 5 dp sample already averages
                        // a full black/white period. Use wider bars to measure the slope.
                        for (x in 0 until 512 step (2 * stripe))
                            canvas.drawRect(x.toFloat(), 0f, x + stripe.toFloat(), 256f, white)
                    }
                    try {
                        val row = IntArray(160)
                        image.getPixels(row, 0, row.size, 176, 128, row.size, 1)
                        check(row.all { Color.alpha(it) > 240 })
                        return row.maxOf { Color.red(it) } - row.minOf { Color.red(it) }
                    } finally {
                        image.recycle()
                    }
                }
                val sharp = contrast(0f, 0f)
                val medium = contrast(5f, 0f)
                val strong = contrast(30f, 0f)
                result.putString("height$height", "$sharp/$medium/$strong")
                result.putBoolean("pass$height", sharp > 200 && sharp - medium >= 10 && medium - strong >= 10)
                if (height == 58) {
                    val fine = contrast(5f, 0f, stripe = 8)
                    result.putInt("fine", fine)
                    result.putBoolean("passFine", fine < 10)
                    val start = contrast(0f, 100f)
                    val end = contrast(30f, 100f)
                    result.putString("withFog", "$start/$end")
                    result.putBoolean("passFog", start > end)
                }
            }
        } finally {
            scope.reset()
        }
        result
    }.getOrElse { error -> Bundle().apply { putString("error", error.stackTraceToString()) } }
}
