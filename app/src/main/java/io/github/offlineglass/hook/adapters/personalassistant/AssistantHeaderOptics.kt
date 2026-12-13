package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.util.Log
import android.view.Surface
import android.view.View
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.BloomTiltTracker
import io.github.offlineglass.hook.setBottomBarSquircle
import io.github.offlineglass.rendering.ContinuousControlOptics
import io.github.offlineglass.rendering.GlassEdgeHighlight
import io.github.offlineglass.rendering.NativeBackdropBlur
import io.github.offlineglass.rendering.PostureGlass
import io.github.offlineglass.rendering.setFloatUniformExact
import kotlin.math.floor
import kotlin.math.sqrt

/** LiquidButton on the pinned header's live HWUI backdrop. Each button owns its shader uniforms. */
internal class AssistantHeaderOptics {
    val path = Path()
    private val rect = RectF()
    private val crop = Rect()
    private val windowBounds = Rect()
    private val buttonToWindow = Matrix()
    private val matrixValues = FloatArray(9)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lens by lazy(LazyThreadSafetyMode.NONE) {
        try {
            PostureGlass.shader(ContinuousControlOptics.buttonSource)
        } catch (e: IllegalArgumentException) {
            Log.w("LiquidTabAssistant", "Header lens unavailable", e)
            null
        }
    }
    private val edge by lazy(LazyThreadSafetyMode.NONE) {
        runCatching { GlassEdgeHighlight.shader() }.getOrNull()?.apply {
            setColorUniform("strokeColor", Color.WHITE)
            setColorUniform("lightColor1", Color.WHITE)
            setColorUniform("lightColor2", Color.WHITE)
            setFloatUniform("strokeAlphaMul", .12f)
            setFloatUniform("lightIntensity1", 1f)
            setFloatUniform("lightIntensity2", .4f)
            setFloatUniform("lightDir2", 0f, .19611613f, -.9805807f)
        }
    }
    private var blur: RenderEffect? = null
    private var effect: RenderEffect? = null
    private var settings: GlassConfig? = null
    private var density = 0f
    private var dark = false
    private var strength = 0f
    private var directionX = Float.NaN
    private var directionY = Float.NaN

    fun prepare(view: View, config: GlassConfig, width: Int, height: Int): RenderEffect? {
        if (width <= 0 || height <= 0 || !view.isHardwareAccelerated) return null
        val shader = lens ?: return null
        val old = settings
        val scale = view.resources.displayMetrics.density
        val sizeChanged = rect.width() != width.toFloat() || rect.height() != height.toFloat()
        val scaleChanged = density != scale
        if (sizeChanged) {
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            val r = minOf(width, height) * .5f
            path.setBottomBarSquircle(rect, r, -1f)
            ContinuousControlOptics.bind(shader, path, r)
            shader.setFloatUniform("size", rect.width(), rect.height())
            shader.setFloatUniform("cornerRadii", r, r, r, r)
            // A size change can precede attach or happen while the button is wholly offscreen.
            updateCrop(0, 0, width, height)
        }
        val bounds = windowBoundsInButton(view)
        val cropChanged = bounds != null && updateCrop(bounds.left, bounds.top, bounds.right, bounds.bottom)
        val lensChanged = old?.refractionScale != config.refractionScale || scaleChanged
        if (lensChanged || sizeChanged) {
            shader.setFloatUniform("refractionHeight", minOf(12f * scale, rect.height() * .5f))
            shader.setFloatUniform("refractionAmount", -24f * scale * config.refractionScale)
        }
        val blurChanged = scaleChanged || old?.blurRadius != config.blurRadius
        if (blurChanged) blur = NativeBackdropBlur.effect(config.blurRadius * scale)
        val postureChanged = old?.postureEffectsEnabled != config.postureEffectsEnabled
        if (postureChanged) {
            val value = if (config.postureEffectsEnabled) 1f else 0f
            shader.setFloatUniformExact("flowMotionEnabled", value)
            shader.setFloatUniformExact("flowingLiquidEnabled", value)
        }

        settings = config
        density = scale
        dark = AssistantLiveGlass.isDark(view)
        tintPaint.color = AssistantLiveGlass.widgetTint(dark, config.assistantWidgetTintPercent)
        strength = GlassEdgeHighlight.panelLightAlpha(dark, config.darkBarHighlightStrength)
        if (config.outlineEnabled) {
            edge?.setFloatUniform("halfView", rect.centerX(), rect.centerY())
            edge?.setFloatUniform("highlightAlpha", strength)
            edgePaint.strokeWidth = scale
        }
        val poseChanged = updatePose(view, config)
        if (sizeChanged || cropChanged || lensChanged || blurChanged || postureChanged || poseChanged || effect == null)
            effect = snapshot()
        return effect
    }

    fun syncVisibleCrop(view: View): RenderEffect? {
        if (settings == null) return null
        val bounds = windowBoundsInButton(view) ?: return null
        return applyCropGeometry(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    /** Coordinates in the original button, right and bottom exclusive. */
    fun applyCropGeometry(left: Int, top: Int, right: Int, bottom: Int): RenderEffect? {
        if (settings == null || !updateCrop(left, top, right, bottom)) return null
        return snapshot().also { effect = it }
    }

    private fun windowBoundsInButton(view: View): Rect? {
        if (!view.isAttachedToWindow) return null
        val window = view.rootView
        buttonToWindow.reset()
        view.transformMatrixToGlobal(buttonToWindow)
        window.transformMatrixToLocal(buttonToWindow)
        buttonToWindow.postConcat(window.matrix)
        buttonToWindow.getValues(matrixValues)
        if (!buttonToWindow.isAffine || matrixValues[Matrix.MSCALE_X] != 1f ||
            matrixValues[Matrix.MSCALE_Y] != 1f || matrixValues[Matrix.MSKEW_X] != 0f ||
            matrixValues[Matrix.MSKEW_Y] != 0f) {
            windowBounds.set(0, 0, view.width, view.height)
            return windowBounds
        }
        // Compare HWUI's integer texture origins. For example, a button at -0.375 starts
        // at texel -1 before clipping and texel 0 after clipping. Rounding its View location
        // to the nearest pixel loses that first texel and shifts the far end of the lens.
        val texelX = floor(matrixValues[Matrix.MTRANS_X]).toInt()
        val texelY = floor(matrixValues[Matrix.MTRANS_Y]).toInt()
        windowBounds.set(-texelX, -texelY, window.width - texelX, window.height - texelY)
        return windowBounds
    }

    private fun updateCrop(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        val width = rect.width().toInt()
        val height = rect.height().toInt()
        if (width <= 0 || height <= 0) return false
        // A reversal can expose the same RenderNode before another traversal. Do not
        // leave its lens clamped to the last sliver after the button has left the window.
        val visible = right > 0 && bottom > 0 && left < width && top < height && right > left && bottom > top
        val l = if (visible) maxOf(0, left) else 0
        val t = if (visible) maxOf(0, top) else 0
        val r = if (visible) minOf(width, right) else width
        val b = if (visible) minOf(height, bottom) else height
        if (crop.left == l && crop.top == t && crop.right == r && crop.bottom == b) return false
        val shader = lens ?: return false
        // HWUI rebases a partially off-window backdrop image to its first visible texel.
        // The lens contour stays button-local; the input sampler stays image-local.
        shader.setFloatUniform("offset", l.toFloat(), t.toFloat())
        shader.setFloatUniform("safeSampleBounds", .5f, .5f,
            maxOf(.501f, r - l - .5f), maxOf(.501f, b - t - .5f))
        crop.set(l, t, r, b)
        return true
    }

    /** The shared posture tracker invalidates visible controls when their optical inputs change. */
    fun syncPose(view: View): RenderEffect? {
        val config = settings ?: return null
        if (!config.postureEffectsEnabled || !PostureGlass.isTracking(view)) return null
        if (!updatePose(view, config)) return null
        return snapshot().also { effect = it }
    }

    private fun updatePose(view: View, config: GlassConfig): Boolean {
        val shader = lens ?: return false
        if (config.outlineEnabled) updateLightDirection(view, config.postureEffectsEnabled)
        PostureGlass.sync(shader, view, config.postureEffectsEnabled, config.liquidViscosity,
            config.flowHorizontalStrength, config.flowVerticalStrength)
        return PostureGlass.effectChanged(shader)
    }

    private fun updateLightDirection(view: View, enabled: Boolean) {
        val light = edge ?: return
        var gx = if (enabled) BloomTiltTracker.gravityX else 0f
        var gy = if (enabled) BloomTiltTracker.gravityY else 0f
        when (view.display?.rotation) {
            Surface.ROTATION_90 -> { val x = gx; gx = -gy; gy = x }
            Surface.ROTATION_180 -> { gx = -gx; gy = -gy }
            Surface.ROTATION_270 -> { val x = gx; gx = gy; gy = -x }
        }
        if (gx == directionX && gy == directionY) return
        directionX = gx
        directionY = gy
        val lengthSquared = gx * gx + gy * gy
        if (lengthSquared > BloomTiltTracker.GRAVITY_DIR_THRESHOLD_SQ) {
            val inv = 1f / sqrt(lengthSquared)
            gx *= inv
            gy *= inv
        } else {
            gx = 0f
            gy = -1f
        }
        light.setFloatUniform("lightDir1", .70710677f * (gx + gy), .70710677f * (gy - gx), -.05f)
    }

    private fun snapshot(): RenderEffect {
        val refraction = RenderEffect.createRuntimeShaderEffect(checkNotNull(lens), "content")
        return RenderEffect.createChainEffect(refraction, checkNotNull(blur))
    }

    fun drawFinish(canvas: Canvas) {
        val config = settings ?: return
        if (tintPaint.alpha != 0) canvas.drawPath(path, tintPaint)
        if (!config.outlineEnabled) return
        val light = edge ?: return
        GlassEdgeHighlight.draw(canvas, path, edgePaint, light, density, dark,
            strength > 0f, config.highlightTransparency)
    }

    fun visibilityChanged(view: View) = PostureGlass.visibilityChanged(view)

    fun release(view: View) {
        PostureGlass.track(view, false)
        settings = null
        blur = null
        effect = null
    }
}
