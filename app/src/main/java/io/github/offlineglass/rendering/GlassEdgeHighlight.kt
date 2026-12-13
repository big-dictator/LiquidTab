package io.github.offlineglass.rendering

import android.graphics.Canvas
import android.graphics.BlendMode
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Matrix
import android.graphics.RuntimeShader
import io.github.offlineglass.hook.GlassHostLayout
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** The caller supplies the exact local material edge and configured light uniforms. */
internal object GlassEdgeHighlight {
    // Callers clip the centered stroke to the material, leaving 0.30 dp visible.
    const val BLACK_HAIRLINE_STROKE_DP = .60f
    // The hidden rim is clipped in half before being sampled through the slider.
    const val HIDDEN_BLACK_HAIRLINE_STROKE_DP = 1.20f
    const val LIGHT_BLACK_HAIRLINE_ALPHA = 70
    // Output opacity only: leave light distribution, feather width and the strength slider intact.
    private const val LIGHT_THEME_OPACITY = 200
    @Volatile var transparency = 0f
    fun panelLightAlpha(dark: Boolean, strength: Float, lowEnergyBackdrop: Boolean = false): Float =
        ((if (lowEnergyBackdrop) .10f else if (dark) .58f else .75f) * strength).coerceIn(0f, 1f)

    // Attenuate the composite, not the light uniform that defines feather width.
    fun hiddenTransparency(transparency: Float, progress: Float): Float =
        1f - (1f - transparency) * BottomBarIndicatorStyle.HIDDEN_SPECULAR_GAIN * progress.coerceIn(0f, 1f)

    /** The caller clips to the same contour, leaving the inner half of the hairline. */
    fun drawPanelHairline(canvas: Canvas, edge: Path, paint: Paint, density: Float, dark: Boolean,
        progress: Float = 1f, strokeDp: Float = BLACK_HAIRLINE_STROKE_DP) {
        val alpha = ((if (dark) 78 else LIGHT_BLACK_HAIRLINE_ALPHA) * progress.coerceIn(0f, 1f)).roundToInt()
        if (alpha == 0) return
        paint.shader = null
        paint.blendMode = BlendMode.SRC_OVER
        paint.style = Paint.Style.STROKE
        paint.color = Color.argb(alpha, 0, 0, 0)
        paint.strokeWidth = strokeDp * density
        canvas.drawPath(edge, paint)
    }
    private fun opacity(dark: Boolean, transparency: Float): Int =
        ((if (dark) 185 else LIGHT_THEME_OPACITY) * (1f - transparency) + .5f).toInt()
    fun fallbackLightAlpha(alpha: Int, dark: Boolean, transparency: Float = this.transparency): Int =
        ((if (dark) alpha.toFloat() else alpha * LIGHT_THEME_OPACITY / 255f) *
            (1f - transparency) + .5f).toInt()
    private val widths = floatArrayOf(4.5f, 3.3f, 2.3f, 1.3f)
    private class EdgeState(val animated: AnimatedPanelEdgeFalloff? = null, val boundedStroke: Boolean = false) {
        val mask = ContinuousEdgeFalloff()
        val bounds = RectF()
        val local = Path()
        var dark: Boolean? = null
        var tintColor = 0
        var measuredGeneration = -1
        var geometry = 0
    }
    private val continuousStates = WeakHashMap<RuntimeShader, EdgeState>()
    private val animatedPanelSource by lazy {
        AnimatedPanelEdgeFalloff.source(GlassHostLayout.BLOOM_STROKE_DUAL_SHADER)
    }

    fun shader(source: String = GlassHostLayout.BLOOM_STROKE_DUAL_SHADER,
        customize: (String) -> String = { it }): RuntimeShader {
        val effect = runCatching { RuntimeShader(customize(ContinuousEdgeFalloff.source(source))) }
            .getOrElse { return RuntimeShader(customize(source)) }
        synchronized(continuousStates) { continuousStates[effect] = EdgeState() }
        return effect
    }

    fun animatedPanelShader(boundedStroke: Boolean = false): RuntimeShader = RuntimeShader(animatedPanelSource).also { shader ->
        synchronized(continuousStates) { continuousStates[shader] = EdgeState(AnimatedPanelEdgeFalloff(), boundedStroke) }
    }

    internal fun animatedPanelReferenceShader(): RuntimeShader =
        RuntimeShader(AnimatedPanelEdgeFalloff.source(GlassHostLayout.BLOOM_STROKE_DUAL_SHADER, false)).also { shader ->
            synchronized(continuousStates) { continuousStates[shader] = EdgeState(AnimatedPanelEdgeFalloff(false)) }
        }

    fun prepareAnimatedPanelEdge(shader: RuntimeShader, path: Path, reach: Float, circle: Boolean): Boolean =
        synchronized(continuousStates) { continuousStates[shader] }?.animated?.bind(shader, path, reach, circle) == true

    /** One draw for the light. The caller still owns the black outline. */
    fun drawContinuousLight(canvas: Canvas, edge: Path, paint: Paint, shader: RuntimeShader,
        reach: Float, dark: Boolean, transparency: Float = this.transparency, circle: Boolean = false,
        darkTint: Int? = null): Boolean {
        val state = synchronized(continuousStates) { continuousStates[shader] } ?: return false
        if (edge.isEmpty || reach <= 0f) return false
        val tintAlpha = opacity(dark, transparency)
        if (tintAlpha == 0) return true
        if (state.animated != null) {
            if (!state.animated.bind(shader, edge, reach, circle)) return false
        } else {
            if (state.measuredGeneration != edge.generationId) {
                edge.computeBounds(state.bounds, true)
                if (state.bounds.isEmpty) return false
                edge.offset(-state.bounds.left, -state.bounds.top, state.local)
                state.geometry = state.local.approximate(.25f).contentHashCode()
                state.measuredGeneration = edge.generationId
            }
            state.mask.bind(shader, state.local, state.bounds.width(), state.bounds.height(), state.geometry, reach)
        }
        val tintRgb = if (dark) (darkTint ?: 0xFFD2D2D2.toInt()) else Color.WHITE
        val tintColor = (tintRgb and 0x00FFFFFF) or (tintAlpha shl 24)
        if (state.dark != dark || state.tintColor != tintColor) {
            shader.setColorUniform("edgeTint", tintColor)
            shader.setFloatUniform("whiteLight", if (dark) 0f else 1f)
            state.dark = dark
            state.tintColor = tintColor
        }
        val oldStyle = paint.style
        val oldWidth = paint.strokeWidth
        try {
            // The animated distance shader is transparent beyond reach. Draw
            // only that band on large volume controls; the caller clips its outside.
            if (state.boundedStroke) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (reach + 2f) * 2f
            } else paint.style = Paint.Style.FILL
            canvas.drawPath(edge, paint)
        } finally { paint.style = oldStyle; paint.strokeWidth = oldWidth }
        return true
    }

    fun draw(canvas: Canvas, edge: Path, paint: Paint, shader: RuntimeShader, density: Float, dark: Boolean,
        lightEnabled: Boolean, transparency: Float = this.transparency, blackOutline: Boolean = true,
        outlineProgress: Float = 1f, outlineStrokeDp: Float = BLACK_HAIRLINE_STROKE_DP, parentClips: Boolean = false) {
        if (!canvas.isHardwareAccelerated || edge.isEmpty) return
        val save = canvas.save()
        val originalWidth = paint.strokeWidth
        val originalColor = paint.color
        val originalShader = paint.shader
        val originalBlend = paint.blendMode
        val originalStyle = paint.style
        try {
            if (!parentClips) canvas.clipPath(edge)
            paint.style = Paint.Style.STROKE
            if (lightEnabled) {
                paint.shader = shader
                if (!drawContinuousLight(canvas, edge, paint, shader, 4.25f * originalWidth, dark, transparency)) {
                    paint.alpha = fallbackLightAlpha(paint.alpha, dark, transparency)
                    shader.setFloatUniform("whiteLight", if (dark) 0f else 1f)
                    for (i in widths.indices) {
                        paint.strokeWidth = widths[i] * originalWidth
                        shader.setFloatUniform("featherBand", (4 - i).toFloat())
                        canvas.drawPath(edge, paint)
                    }
                }
            }
            if (blackOutline) {
                drawPanelHairline(canvas, edge, paint, density, dark, outlineProgress, outlineStrokeDp)
            }
        } finally {
            if (lightEnabled) shader.setFloatUniform("featherBand", 0f)
            paint.color = originalColor
            paint.shader = originalShader
            paint.blendMode = originalBlend
            paint.style = originalStyle
            paint.strokeWidth = originalWidth
            canvas.restoreToCount(save)
        }
    }
}

/** For independent surfaces that previously had a flat contour stroke. */
internal class NativeGlassEdge(private val animatedContour: Boolean = false) {
    private val effect by lazy(LazyThreadSafetyMode.NONE) {
        runCatching {
            if (animatedContour) GlassEdgeHighlight.animatedPanelShader(boundedStroke = true) else GlassEdgeHighlight.shader()
        }.getOrNull()?.apply {
            setColorUniform("strokeColor", Color.WHITE)
            setFloatUniform("strokeAlphaMul", .12f)
            setFloatUniform("lightDir1", -.7071068f, -.7071068f, -.05f)
            setFloatUniform("lightDir2", 0f, .19611613f, -.9805807f)
            for (suffix in listOf("1", "2")) setColorUniform("lightColor$suffix", Color.WHITE)
            setFloatUniform("lightIntensity1", 1f)
            setFloatUniform("lightIntensity2", .4f)
        }
    }
    private val bounds = RectF()
    private val origin = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: Canvas, path: Path, density: Float, dark: Boolean, alpha: Float, width: Float = 1f,
        parentClips: Boolean = false) {
        if (!canvas.isHardwareAccelerated || path.isEmpty) return
        val shader = effect ?: return
        path.computeBounds(bounds, true)
        if (bounds.isEmpty) return
        origin.setTranslate(bounds.left, bounds.top)
        shader.setLocalMatrix(origin)
        shader.setFloatUniform("halfView", bounds.width() * .5f, bounds.height() * .5f)
        shader.setFloatUniform("highlightAlpha", alpha.coerceAtMost(1f))
        paint.strokeWidth = density * width
        GlassEdgeHighlight.draw(canvas, path, paint, shader, density, dark, alpha > 0f, parentClips = parentClips)
    }
}
