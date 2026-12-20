package io.github.offlineglass.hook.adapters.securitycenter

import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.SidebarGlassSettings
import io.github.offlineglass.config.SidebarMode
import io.github.offlineglass.config.sidebarMode
import io.github.offlineglass.hook.adapters.personalassistant.AssistantDesktopWidgetEffect as Optics
import io.github.offlineglass.rendering.BoundedContourGpuProbe

/** Debug-only synthetic inputs. No edits to real settings and no window readback. */
internal object SidebarMaterialProbe {
    // Move one bright tile over the former center probe. Its own pixels must
    // change, but the untouched face must not flash when the tile moves or
    // when the spring takes the shorter dimension across 128 dp.
    private fun verifyMotion(spec: Optics.Spec, dark: Boolean): Int {
        val shape = Optics.Geometry(0, 0, 320, 320, 36f, 0f)
        val program = checkNotNull(Optics.prepare(spec, shape, 2f, dark, panel = true))
        val paint = Paint().apply { color = Color.WHITE }
        var reference = -1
        var tileDelta = 0
        var lastHeight = shape.bottom
        for ((height, x) in listOf(320 to 114, 320 to 150, 240 to 150, 320 to 180)) {
            if (height != lastHeight) program.resize(shape.copy(bottom = height))
            lastHeight = height
            val effect = checkNotNull(program.effect(Optics.Mapping(0f, 0f, 1f, 1f, 320, height)))
            val frame = BoundedContourGpuProbe.renderNode(320, height, effect) { canvas ->
                canvas.drawColor(Color.rgb(82, 82, 82))
                canvas.drawRect(x.toFloat(), 150f, x + 20f, 170f, paint)
            }
            try {
                val fixed = Color.red(frame.getPixel(160, 100))
                if (reference < 0) reference = fixed
                check(kotlin.math.abs(fixed - reference) <= 1) { "Panel brightness changed: $reference -> $fixed" }
                val tile = Color.red(frame.getPixel(160, 160))
                if (x == 150) tileDelta = maxOf(tileDelta, tile - fixed)
                else check(kotlin.math.abs(tile - fixed) <= 1)
            } finally { frame.recycle() }
        }
        check(tileDelta > 0) { "Live input lost" }
        return reference
    }

    fun run(): Bundle = runCatching {
        val legacy = GlassConfig(homeLiquidGlassEnabled = false, outlineEnabled = true,
            sidebarGlassBlurDp = 3.5f, sidebarGlassRefractionRangeDp = 19f, sidebarGlassRefractionStrengthPercent = 231f)
        val old = legacy.toBundle(SECURITY_PACKAGE).apply { remove(SidebarGlassSettings.GLASMIO) }
        check(GlassConfig.fromBundle(old).sidebarMode == SidebarMode.LEGACY)
        var cases = 0
        for (enabled in listOf(true, false)) for (glasmio in listOf(false, true)) {
            val cfg = legacy.copy(enabled = enabled, sidebarGlasmio = glasmio)
            val copy = GlassConfig.fromBundle(cfg.toBundle(SECURITY_PACKAGE))
            check(copy.enabled == enabled && copy.sidebarGlasmio == glasmio)
            check(copy.sidebarGlassBlurDp == 3.5f && copy.sidebarGlassRefractionRangeDp == 19f &&
                copy.sidebarGlassRefractionStrengthPercent == 231f)
            val recipe = SidebarMaterial.appearance(copy)
            check((recipe == null) == !enabled)
            for (other in listOf(copy.copy(sidebarGlassBlurDp = 16f), copy.copy(sidebarGlassRefractionRangeDp = 0f),
                copy.copy(sidebarGlassRefractionStrengthPercent = 500f))) {
                check((recipe != SidebarMaterial.appearance(other)) == (enabled && !glasmio))
                cases++
            }
        }
        val glass = checkNotNull(SidebarMaterial.appearance(legacy.copy(sidebarGlasmio = true)))
        val day = verifyMotion(glass.spec, false)
        val night = verifyMotion(glass.spec, true)
        check(day > night)
        val token = SidebarMaterial.token(glass.spec, 2f, glass.rangeDp, null)
        check(glass.spec.glasmio && glass.spec.blurDp == 0f && token[32] == 1f && token[36] == 0f)
        val shape = Optics.Geometry(0, 0, 160, 320, 36f, 0f)
        val map = Optics.Mapping(0f, 0f, 1f, 1f, 160, 320)
        val program = checkNotNull(Optics.prepare(glass.spec, shape, 2f, false, panel = true))
        val effect = checkNotNull(program.effect(map))
        check(program.effect(map) === effect)
        program.resize(shape.copy(bottom = 280))
        check(program.effect(map) !== effect)
        check(Optics.prepare(glass.spec, shape, 2f, false)?.effect(map) != null)
        val plain = checkNotNull(Optics.prepare(glass.spec.copy(edgesEnabled = false), shape, 2f, false,
            panel = true)?.effect(map))
        var ink = 0
        var light = 0
        for (tone in listOf(28, 146)) {
            val color = Color.rgb(tone, tone, tone)
            val a = BoundedContourGpuProbe.renderNode(160, 320, plain) { it.drawColor(color) }
            val b = BoundedContourGpuProbe.renderNode(160, 320, effect) { it.drawColor(color) }
            try {
                check(a.getPixel(80, 160) == b.getPixel(80, 160))
                check(Color.alpha(b.getPixel(80, 160)) == 255 && b.getPixel(80, 160) != color)
                for (i in 0..16) {
                    ink = maxOf(ink, Color.red(a.getPixel(i, 160)) - Color.red(b.getPixel(i, 160)))
                    light = maxOf(light, Color.red(b.getPixel(80, i)) - Color.red(a.getPixel(80, i)))
                }
            } finally { a.recycle(); b.recycle() }
        }
        Bundle().apply {
            putBoolean("passed", ink > 0 && light > 0)
            putInt("sliderCases", cases)
            putInt("stableDay", day)
            putInt("stableNight", night)
            putInt("hairlineDelta", ink)
            putInt("highlightDelta", light)
        }
    }.getOrElse { Bundle().apply { putString("error", it.stackTraceToString().take(1200)) } }
}
