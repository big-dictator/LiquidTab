package io.github.offlineglass.hook.adapters.systemui

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.SurfaceControl
import android.view.View
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.LockScreenMaterial
import io.github.offlineglass.hook.adapters.mi_home.DESKTOP_GLASMIO_OPTICS
import io.github.offlineglass.hook.setBottomBarSquircle
import io.github.offlineglass.rendering.FlowingLiquid
import io.github.offlineglass.rendering.LiquidMotion
import io.github.offlineglass.rendering.PostureGlass
import java.lang.ref.WeakReference
import kotlin.math.min

/** GPU-only material; native owners keep all geometry, animation and input. */
internal class SystemUiMaterial(view: View) : Drawable() {
    private val target = WeakReference(view)
    private val shader by lazy { PostureGlass.shader(MOTION_SHADER) }
    private val capturedNotificationShader by lazy(LazyThreadSafetyMode.NONE) { PostureGlass.shader(PANEL_MOTION_SHADER) }
    private var capturePalette: SystemUiPanelPalette.Colors? = null
    private var captureBlendPercent = -1
    private var program: ShadeProgram? = null
    private var shadePanel = false
    private var directPanelInput = false
    private var panelPalette: SystemUiPanelPalette.Colors? = null
    private var panelBlendPercent = -1
    private var shadeResumeAt = 0L
    fun resumeShadeOptics() { shadeResumeAt = android.os.SystemClock.uptimeMillis() }

    private var shadeNode: RenderNode? = null
    private val panelBackdrop = lazy(LazyThreadSafetyMode.NONE) { SystemUiPanelBackdrop.create() }
    var modalSource: SystemUiNotificationModal.Source? = null

    fun hasVisibleShadeLens(): Boolean = shadeAmount > 0f &&
        shadeNode?.let { it.hasDisplayList() && it.alpha > 0f } == true

    fun shadeLensState() = "$shadeAmount/${shadeNode?.hasDisplayList()}/${shadeNode?.alpha}/panelInput=$directPanelInput"

    private var shadeBlurRadius = -1f
    private var shadeBlur: RenderEffect? = null
    private var shadeWidth = -1
    private var shadeHeight = -1
    private val shadeCrop = Rect()
    private var shadeRotation = 0
    private var shadeClampCrop = false
    private var shadeOriginX = 0
    private var shadeOriginY = 0
    var notificationSurface = false
    private val visibleRect = Rect()
    private var shadeRadius = -1f
    private var shadeBottom = -1f
    private var shadeCircular = false
    private var shadeContinuousRim = false
    private var shadeGlasmio = false
    private var rimWidth = 0
    private var rimHeight = 0
    private var rimRadius = 0f
    private var rimSamples: FloatArray? = null
    private var pathPreservesRadiusExtent = false
    private var shadeAmount = -1f
    private var shadeRange = -1f
    private val legacyNode = lazy(LazyThreadSafetyMode.NONE) { RenderNode("LiquidTab-SystemUiPlate") }
    private val node by legacyNode
    private val path = Path()
    private val edgeCoverage by lazy(LazyThreadSafetyMode.NONE) { SystemUiEdgeCoverage() }
    var volumeMorphTarget = false
    private val light by lazy(LazyThreadSafetyMode.NONE) { SystemUiGlasmioLight(edgeCoverage) }
    /* Archived SystemUI legacy highlights. Keep the shared renderer for other apps.
    private val glassEdge by lazy(LazyThreadSafetyMode.NONE) { io.github.offlineglass.rendering.NativeGlassEdge() }
    private val volumeEdge by lazy(LazyThreadSafetyMode.NONE) {
        io.github.offlineglass.rendering.NativeGlassEdge(animatedContour = true)
    }
    val edge = if (dynamic || headsUp) volumeEdge else glassEdge
    val strength = (if (dark) .40f else .55f) * 2f * config.darkBarHighlightStrength
    edge.draw(canvas, contour, density, dark, strength * opacity / 255f * fade, parentClips = parentClips)
    */
    private val rect = RectF()
    // In-window shade lenses use the compositor directly. They never need
    // display-capture transforms or the legacy spring / RT mapping scratch.
    private val inverse by lazy(LazyThreadSafetyMode.NONE) { Matrix() }
    private val matrix by lazy(LazyThreadSafetyMode.NONE) { Matrix() }
    private val rootMatrix by lazy(LazyThreadSafetyMode.NONE) { Matrix() }
    private val point = FloatArray(2)
    private val location = IntArray(2)
    private val springMapping = lazy(LazyThreadSafetyMode.NONE) { SystemUiSampling() }
    private val sampling by springMapping
    private val rtMapping by lazy(LazyThreadSafetyMode.NONE) { SystemUiRtSampling.Mapping() }
    private var recordedInput: RenderNode? = null
    private var recordedScale = 0f
    private var recordedVersion = -1L
    private var lastFrame: SystemUiScene.Frame? = null
    private fun frame(view: View): SystemUiScene.Frame? {
        val scene = SystemUiGlass.sceneFor(view)
        val fresh = scene.frame(view)
        if (fresh != null) lastFrame = fresh
        return fresh ?: lastFrame?.takeIf { it.mode == scene.mode && it.display == view.display?.displayId && it.rotation == view.display?.rotation }
    }
    private val recordedMatrix by lazy(LazyThreadSafetyMode.NONE) { Matrix() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var opacity = 255
    private var headsUpLeft = 0f
    private var headsUpGain = 0f
    private var pathWidth = -1f
    private var pathHeight = -1f
    private var pathRadius = -1f
    private var pathBottom = -1f
    private var pathSmoothing = Float.NaN
    private var pathCircular = false
    private var recordedWidth = 0
    private var recordedHeight = 0
    private var recordedPad = 0
    private var effectWidth = 0
    private var effectHeight = 0
    private var effectPad = 0
    private var effectBottomRadius = -1f
    private var effectRadius = -1f
    private var effectCircular = false
    private var effectContinuous = false
    private var effectRefraction = -1f
    private var effectRefractionRange = -1f
    private var effectLiquid = false
    private var lockLens: LockCardGlass? = null
    // A hidden or recycled notification may have missed the settings broadcast
    // while it belonged to the shade. Don't reuse its old optical display list.
    fun invalidateLockEffect(material: LockScreenMaterial?): Boolean {
        if (effectWidth == 0 || (lockLens != null) == (material == LockScreenMaterial.GLASMIO)) return false
        release()
        return true
    }
    fun lockCardState(): String = when {
        recordedInput == null || !node.hasDisplayList() || effectWidth <= 0 -> "waiting"
        lockLens != null -> "glasmio-desktop"
        effectLiquid -> "legacy"
        else -> "inactive"
    }
    private val preparedMatrix by lazy(LazyThreadSafetyMode.NONE) { Matrix() }
    private var prepared = false
    private val drawnTransform by lazy(LazyThreadSafetyMode.NONE) { Matrix() }
    private var drawnWidth = -1
    private var drawnHeight = -1
    private var inputWidth = 0
    private var inputHeight = 0
    private var inputPad = 0
    private var inputOriginX = 0f
    private var inputOriginY = 0f
    private fun readTransform(view: View) {
        matrix.reset(); view.transformMatrixToGlobal(matrix)
        val root = view.rootView
        rootMatrix.reset(); root.transformMatrixToGlobal(rootMatrix)
        point.fill(0f); rootMatrix.mapPoints(point); root.getLocationOnScreen(location)
        matrix.postTranslate(location[0] - point[0], location[1] - point[1])
        rtMapping.apply(view, matrix)
        sampling.apply(view, matrix)
    }
    fun follows(ancestor: View) = sampling.follows(ancestor)
    fun debugState(): String {
        val view = target.get() ?: return "detached"
        val actual = Matrix().also(view::transformMatrixToGlobal)
        return "size=${view.width}x${view.height} input=${inputWidth}x$inputHeight pad=$inputPad origin=$inputOriginX,$inputOriginY drawn=${drawnWidth}x$drawnHeight list=${node.hasDisplayList()} sourceList=${recordedInput?.hasDisplayList()} version=$recordedVersion recorded=$recordedMatrix actual=$actual inverse=$inverse"
    }
    /** Update the retained input node itself, even when the native parent reuses the child's display list. */
    fun refreshGeometry(invalidate: Boolean = true) {
        val view = target.get() ?: return
        if (view.width <= 0 || view.height <= 0) return
        readTransform(view)
        preparedMatrix.set(matrix); prepared = true
        val moved = drawnTransform != matrix
        if (moved && notificationSurface) SystemUiGlass.headsUpMotion(view)
        if (inputWidth > 0 && inputHeight > 0 && drawnWidth == view.width && drawnHeight == view.height) {
            drawnTransform.set(matrix)
            matrix.preTranslate(inputOriginX, inputOriginY)
            frame(view)?.let { recordInput(it, inputWidth, inputHeight, inputPad) }
        }
        if (invalidate && (drawnWidth != view.width || drawnHeight != view.height || moved)) {
            // Invalidation alone can leave a retained background using its previous inverse transform.
            // Its nested sampling node has already been refreshed before this native traversal.
            view.invalidate()
        }
    }

    private fun recordInput(sample: SystemUiScene.Frame, width: Int, height: Int, pad: Int): Boolean {
        // An effect layer also needs its own display list invalidated when a
        // shared child's contents change, even with an unchanged screen matrix.
        sample.ensureRecorded()
        if (node.hasDisplayList() && recordedInput === sample.node && recordedVersion == sample.version && recordedScale == sample.scale && recordedMatrix == matrix &&
            recordedWidth == width && recordedHeight == height && recordedPad == pad) return true
        if ((recordedInput == null || recordedMatrix != matrix) && !matrix.invert(inverse)) return false
        node.setPosition(0, 0, width + pad * 2, height + pad * 2)
        val recording = node.beginRecording()
        try {
            recording.translate(pad.toFloat(), pad.toFloat())
            recording.concat(inverse)
            recording.scale(1f / sample.scale, 1f / sample.scale)
            recording.drawRenderNode(sample.node)
        } finally { node.endRecording() }
        recordedInput = sample.node
        recordedVersion = sample.version
        recordedScale = sample.scale
        recordedMatrix.set(matrix)
        recordedWidth = width; recordedHeight = height; recordedPad = pad
        return true
    }
    fun outline(width: Float, height: Float, radius: Float, smoothing: Float, bottomRadius: Float = radius,
        preserveExtent: Boolean = false): Path {
        val fitted = fittedRadius(width, height, radius)
        val view = target.get()
        val circular = view?.let(SystemUiGlass::circular) == true
        val preserveRadiusExtent = preserveExtent || view?.let(SystemUiGlass::preservesNativeRadius) == true
        val bottom = fittedRadius(width, height, bottomRadius)
        if (width != pathWidth || height != pathHeight || fitted != pathRadius || bottom != pathBottom ||
            smoothing != pathSmoothing || circular != pathCircular || preserveRadiusExtent != pathPreservesRadiusExtent) {
            pathPreservesRadiusExtent = preserveRadiusExtent
            pathWidth = width; pathHeight = height; pathRadius = fitted; pathBottom = bottom
            pathSmoothing = smoothing; pathCircular = circular
            rect.set(0f, 0f, width, height)
            if (circular) { path.reset(); path.addCircle(width * .5f, height * .5f, min(width, height) * .5f, Path.Direction.CW) }
            else if (smoothing == SystemUiGlass.GLASMIO_CURVE)
                SystemUiGlasmioCurve.setContour(path, width, height, fitted, bottom)
            else if (view != null && SystemUiControlGeometry.isStackDetail(view)) {
                path.set(SystemUiGlassCurve.stackDetail(width, height, fitted, smoothing != 0f))
            } else if (smoothing == 0f && bottom != fitted) {
                path.reset()
                path.addRoundRect(rect, floatArrayOf(fitted, fitted, fitted, fitted, bottom, bottom, bottom, bottom), Path.Direction.CW)
            } else if (smoothing == 0f) { path.reset(); path.addRoundRect(rect, fitted, fitted, Path.Direction.CW) }
            else if (smoothing == SystemUiGlass.SHADE_MIUIX_CURVE || smoothing == SystemUiGlass.SLIDER_CURVE)
                path.set(SystemUiGlassCurve.contour(width, height, fitted, bottom,
                    slider = smoothing == SystemUiGlass.SLIDER_CURVE, preserveRadiusExtent = preserveRadiusExtent))
            else path.setBottomBarSquircle(rect, fitted,
                -if (smoothing.isFinite()) kotlin.math.abs(smoothing).coerceIn(.5f, 1f) else 1f)
        }
        return path
    }

    fun drawIslandLens(canvas: Canvas, view: View, config: GlassConfig, radius: Float) {
        val contour = outline(view.width.toFloat(), view.height.toFloat(), radius, 0f)
        // The plugin already applied its own background blur, blend and alpha.
        drawShade(canvas, view, config, contour, view.width, view.height, radius, radius, 0f,
            view.resources.displayMetrics.density, 0, 0, mode = SystemUiScope.Mode.POPUP, island = true)
    }

    fun drawDeviceCenterPlate(canvas: Canvas, view: View, config: GlassConfig, radius: Float, nativeFill: Int) {
        val width = bounds.width()
        val height = bounds.height()
        if (!canvas.isHardwareAccelerated || width <= 0 || height <= 0) return
        val smoothing = when {
            !config.systemUiShadeContinuousCorners -> 0f
            config.systemUiGlasmioCurve -> SystemUiGlass.GLASMIO_CURVE
            else -> SystemUiGlass.SLIDER_CURVE
        }
        val contour = outline(width.toFloat(), height.toFloat(), radius, smoothing, preserveExtent = true)
        val save = canvas.save()
        try {
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            drawShade(canvas, view, config, contour, width, height, radius, radius, smoothing,
                view.resources.displayMetrics.density, bounds.left, bounds.top, deviceCenterFill = nativeFill)
        } finally { canvas.restoreToCount(save) }
    }
    fun drawPlate(canvas: Canvas, config: GlassConfig, width: Int, height: Int, radius: Float,
        originX: Float = 0f, originY: Float = 0f, bottomRadius: Float = radius,
        nativeNotificationPalette: SystemUiPanelPalette.Colors? = null): Boolean {
        val view = target.get() ?: return false
        if (!canvas.isHardwareAccelerated || width <= 0 || height <= 0) return false
        val fitted = fittedRadius(width.toFloat(), height.toFloat(), radius)
        val bottom = fittedRadius(width.toFloat(), height.toFloat(), bottomRadius)
        val mode = SystemUiGlass.modeFor(view)
        val smoothing = SystemUiGlass.cornerSmoothing(view, config, mode)
        val contour = outline(width.toFloat(), height.toFloat(), fitted, smoothing, bottom)
        val density = view.resources.displayMetrics.density
        if (liveBackdrop(mode)) {
            drawShade(canvas, view, config, contour, width, height, fitted, bottom, smoothing, density,
                originX.toInt(), originY.toInt(), mode = mode)
            return true
        }
        val scene = SystemUiGlass.sceneFor(view)
        val lockscreen = scene.mode == SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION
        val headsUp = nativeNotificationPalette != null
        if (nativeNotificationPalette != null) {
            headsUpLeft = originX
            headsUpGain = config.systemUiLightGain() * nativeNotificationPalette.materialOpacity()
        }
        val notification = nativeNotificationPalette ?:
            if (scene.mode == SystemUiScope.Mode.OVERLAY) SystemUiGlass.notificationPalette(view) else null
        val plainFill = if (lockscreen) SystemUiGlass.lockscreenNotificationFill(view, config) else null
        if (config.solidBarEnabled && notification == null && !lockscreen) {
            PostureGlass.track(view, false)
            paint.color = SystemUiGlass.tint(view, config) or (255 shl 24)
            paint.alpha = opacity
            canvas.drawPath(contour, paint)
            paint.alpha = 255
            return true
        }
        // Pre-draw (or the native spring draw hook) has already read the current
        // transform. Reuse that exact result, including late canvas spring motion.
        if (prepared) matrix.set(preparedMatrix) else readTransform(view)
        prepared = false
        // Bounds can change in the native spring draw after pre-draw. Only
        // real motion should renew sampling, never an input-only redraw.
        if (headsUp && (drawnTransform != matrix || inputWidth != width || inputHeight != height ||
                inputOriginX != originX || inputOriginY != originY)) scene.backgroundChanged()
        drawnTransform.set(matrix); drawnWidth = view.width; drawnHeight = view.height
        val sample = frame(view) ?: run {
            if (headsUp) return false
            // A scope change cannot reuse an old shade image or reveal native
            // white material. Keep our tint while the correct input warms up.
            paint.color = plainFill ?: SystemUiGlass.tint(view, config)
            paint.alpha = Color.alpha(paint.color) * opacity / 255
            canvas.drawPath(contour, paint); paint.alpha = 255
            if (lockscreen && (config.outlineEnabled || config.lockMaterial == LockScreenMaterial.GLASMIO)) {
                light.draw(canvas, contour, width, height, fitted, bottom, smoothing, SystemUiGlass.circular(view),
                    density, SystemUiGlass.darkSurface(view), 0f, hairline = opacity / 255f)
            }
            return true
        }
        // Extra blur already belongs to the shared input, so private layers need
        // only enough sampling margin for the configured optical displacement.
        val glasmio = lockscreen && config.lockMaterial == LockScreenMaterial.GLASMIO
        val strength = if (scene.mode.usesShadeSettings) config.systemUiShadeGlassStrength
            else config.systemUiGlassStrength
        val refraction = if (glasmio) 0f else 12f * density * strength * config.refractionScale
        val overshoot = if (headsUp) refraction else 12f * density * strength - min(width, height)
        val pad = if (glasmio) LockCardGlass.inset(width, height, density)
            else kotlin.math.ceil(maxOf(24f * density, overshoot) + 2f).toInt()
        matrix.preTranslate(originX, originY)
        if (!recordInput(sample, width, height, pad)) return false
        inputWidth = width; inputHeight = height; inputPad = pad
        inputOriginX = originX; inputOriginY = originY
        val circular = SystemUiGlass.circular(view)
        val refractionRange = if (!glasmio && scene.mode.usesShadeSettings) config.systemUiShadeRefractionRange else 1f
        val liquid = lockscreen || notification != null || config.liquidGlassEnabled && !config.solidBarEnabled
        val continuous = smoothing == SystemUiGlass.GLASMIO_CURVE && !circular
        // Only the G2 and round-rect contours match the lock lens analytically.
        // With the legacy curve selected, draw once on the actual clip instead.
        val lensRim = glasmio && (continuous || smoothing == 0f && !circular)
        val opticsChanged = continuous != effectContinuous || glasmio != (lockLens != null) ||
            glasmio && (lockLens?.baseColor != plainFill || lockLens?.hairline != lensRim ||
                lockLens?.edge != config.systemUiLightGain() ||
                lockLens?.density != density || lockLens?.continuous != (smoothing != 0f)) ||
            effectWidth != width || effectHeight != height || effectPad != pad ||
            effectRadius != fitted || effectBottomRadius != bottom || effectCircular != circular || effectRefraction != refraction ||
            effectRefractionRange != refractionRange
        if (glasmio) {
            if (opticsChanged) {
                if (lockLens == null) stopMotion()
                val lens = lockLens ?: LockCardGlass()
                node.setRenderEffect(lens.effect(width, height, density, pad, fitted, bottom,
                    checkNotNull(plainFill), config.systemUiLightGain(), smoothing != 0f, lensRim))
                lockLens = lens
                capturePalette = null
            }
        } else {
            lockLens = null
            val lensShader = if (notification != null) capturedNotificationShader else shader
            val percent = if (headsUp) 100 else SystemUiShadeBlend.percent(config)
            val paletteChanged = capturePalette !== notification || notification != null && captureBlendPercent != percent
            if (paletteChanged) {
                notification?.bind(lensShader, percent)
                capturePalette = notification
                captureBlendPercent = percent
            }
            if (opticsChanged || paletteChanged) {
                lensShader.setFloatUniform("size", width.toFloat(), height.toFloat())
                setSourceBounds(lensShader, 0, width, width)
                lensShader.setFloatUniform("offset", -pad.toFloat(), -pad.toFloat())
                lensShader.setFloatUniform("radii", fitted, bottom)
                lensShader.setFloatUniform("continuousCurve", if (continuous) 1f else 0f)
                lensShader.setFloatUniform("shapeCircular", if (circular) 1f else 0f)
                lensShader.setFloatUniform("refractionAmount", refraction)
                lensShader.setFloatUniform("refractionRange", refractionRange)
            }
            PostureGlass.sync(lensShader, view, SystemUiWake.ready && config.postureEffectsEnabled && liquid && strength > 0f,
                config.liquidViscosity, config.flowHorizontalStrength, config.flowVerticalStrength)
            val postureChanged = PostureGlass.effectChanged(lensShader)
            if (opticsChanged || paletteChanged || effectLiquid != liquid || postureChanged) {
                node.setRenderEffect(if (liquid) RenderEffect.createRuntimeShaderEffect(lensShader, "content") else null)
            }
        }
        if (opticsChanged) {
            effectContinuous = continuous
            effectBottomRadius = bottom
            effectRefractionRange = refractionRange
            effectWidth = width; effectHeight = height; effectPad = pad
            effectRadius = fitted; effectCircular = circular; effectRefraction = refraction
        }
        effectLiquid = liquid
        val opticalAlpha = (nativeNotificationPalette?.materialOpacity() ?: 1f) * opacity / 255f
        node.alpha = if (headsUp) opticalAlpha else 1f
        val save = if (headsUp || opacity == 255) canvas.save()
            else canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), opacity)
        try {
            if (!headsUp) canvas.clipPath(contour)
            val inputSave = canvas.save()
            try {
                if (!glasmio && !headsUp && !circular && (fitted > 0f || bottom > 0f) &&
                    smoothing != 0f)
                    edgeCoverage.clip(canvas, contour, width, height)
                canvas.translate(-pad.toFloat(), -pad.toFloat())
                canvas.drawRenderNode(node)
            } finally { canvas.restoreToCount(inputSave) }
            // A heads-up row paints its native tint next. Finish its rim after that draw.
            if (headsUp || lensRim) return true
            val dark = SystemUiGlass.darkSurface(view)
            if (!glasmio && (plainFill != null || notification == null)) {
                paint.color = plainFill ?: SystemUiGlass.tint(view, config)
                canvas.drawPath(contour, paint)
            }
            if (glasmio || config.outlineEnabled) {
                if (liquid) {
                    light.draw(canvas, contour, width, height, fitted, bottom, smoothing, circular, density, dark,
                        config.systemUiLightGain(), hairline = if (lockscreen || notification != null ||
                            mode == SystemUiScope.Mode.KEYGUARD) 1f else 0f)
                }
                else {
                paint.style = Paint.Style.STROKE; paint.strokeWidth = density
                paint.color = Color.argb(if (dark) 65 else 120, 255, 255, 255)
                canvas.drawPath(contour, paint); paint.style = Paint.Style.FILL
                }
            }
        } finally { canvas.restoreToCount(save); paint.alpha = 255 }
        return true
    }
    // The native notification background is still clipped to this frame's path.
    // Use the same origin, radii and row alpha even during a freeform drag.
    fun finishHeadsUpRim(canvas: Canvas, view: View) {
        if (opacity <= 0 || path.isEmpty) return
        canvas.translate(headsUpLeft, 0f)
        val progress = opacity / 255f
        light.draw(canvas, path, pathWidth.toInt(), pathHeight.toInt(), pathRadius, pathBottom,
            pathSmoothing, pathCircular, view.resources.displayMetrics.density, SystemUiGlass.darkSurface(view),
            headsUpGain * progress, hairline = progress)
    }

    // The sampler is local to the visible backdrop. Shape distances stay
    // relative to the entire plate, including a row's animated drawable inset.
    private fun readShadeCrop(view: View, width: Int, height: Int, originX: Int, originY: Int,
        rotation: Int, clampCrop: Boolean, circular: Boolean) {
        if (rotation != 0 || notificationSurface && clampCrop) {
            // BackdropFilterDrawable clips its input to the backing canvas;
            // ancestor clipping only masks the final draw.
            val root = view.rootView
            view.getLocationInWindow(location)
            val x = location[0] + originX
            val y = location[1] + originY
            // Only horizontal window clipping changes the local PassBlur input.
            // The shade header and group clipping mask the finished notification.
            visibleRect.set((-x).coerceIn(0, width), if (rotation == 0) 0 else (-y).coerceIn(0, height),
                (root.width - x).coerceIn(0, width), if (rotation == 0) height else (root.height - y).coerceIn(0, height))
            if (visibleRect.isEmpty) visibleRect.set(0, 0, width, height)
            return
        }
        if ((!circular && !clampCrop) || !view.getLocalVisibleRect(visibleRect)) {
            visibleRect.set(0, 0, width, height)
            return
        }
        val left = (visibleRect.left - originX).coerceIn(0, width)
        val right = if (clampCrop) (visibleRect.right - originX).coerceIn(left, width) else width
        if (left < right) visibleRect.set(left, 0, right, height)
        else visibleRect.set(0, 0, width, height)
    }

    private fun setShadeEffect(node: RenderNode, lensShader: RuntimeShader) {
        val lens = if (shadeAmount > 0f || shadePanel) RenderEffect.createRuntimeShaderEffect(lensShader, "content") else null
        val blur = shadeBlur
        val effect = if (lens != null && blur != null) RenderEffect.createChainEffect(lens, blur) else lens ?: blur
        if (directPanelInput) node.setRenderEffect(effect) else backdropSetter?.invoke(node, effect)
    }

    private fun setShadeCrop(lensShader: RuntimeShader, width: Int, height: Int, rotation: Int, clampCrop: Boolean) {
        shadeCrop.set(visibleRect)
        shadeRotation = rotation
        lensShader.setFloatUniform("offset", shadeCrop.left.toFloat(), shadeCrop.top.toFloat())
        setBackdropCoordinates(lensShader, rotation, shadeCrop.width(), shadeCrop.height())
        if (directPanelInput) {
            // Keep the original plate size for the SDF. Move the provider and its
            // filter together so x=0 is the first visible sample, not a new corner.
            shadeNode?.setPosition(shadeCrop.left, 0, shadeCrop.right, height)
            panelBackdrop.value?.resize(shadeCrop.width(), height)
            lensShader.setFloatUniform("safeSampleBounds", .5f, .5f,
                maxOf(.501f, shadeCrop.width() - .5f), maxOf(.501f, height - .5f))
        } else if (clampCrop || rotation != 0)
            setSourceBounds(lensShader, shadeCrop.left, shadeCrop.right, width, shadeCrop.top, shadeCrop.bottom, height)
        else setSourceBounds(lensShader, 0, width, width)
    }

    private fun releaseProgram() {
        val retired = program ?: return
        program = null
        recycleProgram(retired)
    }

    fun refreshShadeCrop(view: View) {
        if (shadePanel && panelBackdrop.isInitialized() && panelBackdrop.value?.sourceChanged(view, modalSource) == true) {
            view.invalidate()
            return
        }
        if (directPanelInput && !shadeClampCrop) return
        val node = shadeNode ?: return
        if (shadeAmount <= 0f || !node.hasDisplayList()) return
        val rotation = if (directPanelInput) 0 else backdropRotation(view)
        readShadeCrop(view, shadeWidth, shadeHeight, shadeOriginX, shadeOriginY, rotation, shadeClampCrop, shadeCircular)
        if (rotation == shadeRotation && visibleRect == shadeCrop) return
        val lensShader = program?.shader ?: return
        setShadeCrop(lensShader, shadeWidth, shadeHeight, rotation, shadeClampCrop)
        setShadeEffect(node, lensShader)
    }

    fun tileCropLeft() = shadeCrop.left
    fun controlledCrop(): String? =
        if (shadeClampCrop && (shadeCrop.left > 0 || shadeCrop.right < shadeWidth))
            "${shadeCrop.left}..${shadeCrop.right}/$shadeWidth" else null

    fun backdropRotationState() = shadeRotation

    private fun drawShade(canvas: Canvas, view: View, config: GlassConfig, contour: Path,
        width: Int, height: Int, radius: Float, bottom: Float, smoothing: Float, density: Float,
        originX: Int, originY: Int, deviceCenterFill: Int? = null,
        mode: SystemUiScope.Mode = SystemUiGlass.modeFor(view), island: Boolean = false) {
        val externalDeviceCenter = deviceCenterFill != null
        val circular = SystemUiGlass.circular(view)
        val smallButton = SystemUiGlass.isSmallGlassButton(view)
        val parentClips = SystemUiVolumeContour.popupClips(view) || SystemUiGlass.smallButtonHasClip(view)
        val fade = if (shadeResumeAt != 0L) {
            val t = ((android.os.SystemClock.uptimeMillis() - shadeResumeAt) / 96f).coerceIn(0f, 1f)
            if (t < 1f) view.postInvalidateOnAnimation() else shadeResumeAt = 0
            t * t * (3f - 2f * t)
        } else 1f
        val amount = 12f * density * config.systemUiShadeGlassStrength * config.refractionScale
        val notification = SystemUiGlass.notificationPalette(view)?.takeIf { SystemUiGlass.drawsSecondaryMaterial(view) }
        val palette = if (island) null else notification ?: SystemUiGlass.secondaryPalette(view)
        val panel = palette != null
        val morphing = panel && SystemUiGlass.isNativeSdfMorph(view)
        val media = panel && SystemUiGlass.isMediaSurface(view)
        val percent = SystemUiShadeBlend.percent(config)
        val blur = if (externalDeviceCenter) shadeBackdropBlur(config, density, 130)
        else if (mode == SystemUiScope.Mode.POPUP) 0f
        else shadeBackdropBlur(config, density, SystemUiBlur.activeMaximum)
        val setBackdrop = backdropSetter
        val input = if (panel && opacity > 0)
            panelBackdrop.value?.prepare(view, width, height, media,
                notification != null || SystemUiGlass.isGroupCollapseButton(view), modalSource) else null
        val drawsBackdrop = (setBackdrop != null || input != null) && opacity > 0 && (amount > 0f || blur > 0f || panel)
        if (drawsBackdrop) {
            val node = shadeNode ?: RenderNode("LiquidTab-SystemUiNativeColorLens").also { shadeNode = it }
            val sizeChanged = width != shadeWidth || height != shadeHeight
            val inputChanged = directPanelInput != (input != null)
            if (input == null && (sizeChanged || inputChanged)) node.setPosition(0, 0, width, height)
            if (inputChanged) {
                if (directPanelInput) node.setRenderEffect(null) else setBackdrop?.invoke(node, null)
                directPanelInput = input != null
            }
            // The only command is a reference to the provider node. Both nodes'
            // bounds follow the native spring. The reference is size independent.
            if (inputChanged || !node.hasDisplayList()) {
                val recording = node.beginRecording(width, height)
                try { if (input != null) recording.drawRenderNode(input) } finally { node.endRecording() }
            }
            val moving = amount > 0f && SystemUiWake.ready && config.postureEffectsEnabled
            val shaderChanged = program?.let { it.panel != panel || it.moving != moving } ?: true
            if (shaderChanged) {
                releaseProgram()
                program = obtainProgram(panel, moving)
            }
            val lensShader = checkNotNull(program).shader
            shadeOriginX = originX
            shadeOriginY = originY
            // HWUI runs the filter on a device-aligned snapshot. Keep the
            // contour in view coordinates even when Vulkan pre-rotates it.
            val clampCrop = notificationSurface || (!directPanelInput && !circular && SystemUiScope.mainPanel(view) != null)
            val rotation = if (!directPanelInput && (amount > 0f || panel)) backdropRotation(view) else 0
            if ((!directPanelInput || clampCrop) && amount > 0f) readShadeCrop(view, width, height, originX, originY, rotation, clampCrop, circular)
            else visibleRect.set(0, 0, width, height)
            val glasmioCurve = smoothing == SystemUiGlass.GLASMIO_CURVE && !circular
            val continuousRim = smoothing == SystemUiGlass.SLIDER_CURVE && radius > 0f &&
                (externalDeviceCenter || SystemUiControlGeometry.isStackDetail(view) || smallButton)
            val init = shaderChanged || shadeWidth < 0
            val cropChanged = init || inputChanged || visibleRect != shadeCrop || rotation != shadeRotation ||
                sizeChanged || clampCrop != shadeClampCrop
            val radiusChanged = init || radius != shadeRadius || bottom != shadeBottom
            val opticsChanged = cropChanged || radiusChanged || circular != shadeCircular ||
                glasmioCurve != shadeGlasmio || continuousRim != shadeContinuousRim || amount != shadeAmount || config.systemUiShadeRefractionRange != shadeRange
            if (opticsChanged) {
                if (init || sizeChanged) lensShader.setFloatUniform("size", width.toFloat(), height.toFloat())
                if (cropChanged) setShadeCrop(lensShader, width, height, rotation, clampCrop)
                if (radiusChanged) lensShader.setFloatUniform("radii", radius, bottom)
                if (init || circular != shadeCircular) lensShader.setFloatUniform("shapeCircular", if (circular) 1f else 0f)
                if (init || glasmioCurve != shadeGlasmio)
                    lensShader.setFloatUniform("continuousCurve", if (glasmioCurve) 1f else 0f)
                if (continuousRim && (radiusChanged || sizeChanged || !shadeContinuousRim)) {
                    val extentX = minOf(width * .5f, radius * 2f)
                    val extentY = minOf(height * .5f, radius * 2f)
                    if (width != rimWidth || height != rimHeight || radius != rimRadius || rimSamples == null) {
                        rimSamples = SystemUiGlassCurve.cornerRim(contour, width.toFloat(), height.toFloat(), extentX, extentY)
                        rimWidth = width; rimHeight = height; rimRadius = radius
                    }
                    lensShader.setFloatUniform("cornerExtent", extentX, extentY)
                    lensShader.setFloatUniform("cornerRim", checkNotNull(rimSamples))
                } else if (!continuousRim && (init || shadeContinuousRim)) lensShader.setFloatUniform("cornerExtent", 0f, 0f)
                shadeGlasmio = glasmioCurve
                if (init || amount != shadeAmount) lensShader.setFloatUniform("refractionAmount", amount)
                if (init || config.systemUiShadeRefractionRange != shadeRange)
                    lensShader.setFloatUniform("refractionRange", config.systemUiShadeRefractionRange)
                shadeWidth = width; shadeHeight = height; shadeRadius = radius; shadeBottom = bottom
                shadePanel = panel
                shadeCircular = circular; shadeContinuousRim = continuousRim; shadeClampCrop = clampCrop
                shadeAmount = amount; shadeRange = config.systemUiShadeRefractionRange
            }
            val poseChanged = if (moving) {
                PostureGlass.sync(lensShader, view, true, config.liquidViscosity,
                    config.flowHorizontalStrength, config.flowVerticalStrength)
                PostureGlass.effectChanged(lensShader)
            } else {
                if (opticsChanged) stopMotion()
                false
            }
            val blurChanged = shadeBlurRadius != blur
            val panelColorChanged = palette !== panelPalette || panel && (shaderChanged || percent != panelBlendPercent)
            if (blurChanged) {
                shadeBlur = if (blur > 0f) cachedShadeBlur(blur) else null
                shadeBlurRadius = blur
            }
            if (panelColorChanged) {
                palette?.bind(lensShader, percent)
                panelPalette = palette
                panelBlendPercent = percent
            }
            if (opticsChanged || poseChanged || blurChanged || panelColorChanged) {
                setShadeEffect(node, lensShader)
            }
            node.alpha = opacity / 255f * fade
            val save = canvas.save()
            try {
                val continuousEdge = (radius > 0f || bottom > 0f) && !circular &&
                    smoothing != 0f
                // The geometric clip bounds HWUI's backdrop read. Shader alpha
                // only feathers pixels inside that footprint.
                if (!parentClips) {
                    canvas.clipPath(contour)
                    if (continuousEdge && !morphing && !smallButton) edgeCoverage.clip(canvas, contour, width, height)
                }
                canvas.drawRenderNode(node)
                if (amount > 0f) SystemUiGlass.noteLensDraw(view)
            } finally { canvas.restoreToCount(save) }
        } else stopMotion()
        val panelOverlay = if (panel) SystemUiGlass.panelOverlayColor(view) else 0
        if (panelOverlay != 0) {
            paint.color = panelOverlay
            paint.alpha = Color.alpha(panelOverlay) * opacity / 255
            canvas.drawPath(contour, paint)
            paint.alpha = 255
        }
        if (!island && !panel && (externalDeviceCenter || SystemUiGlass.drawsSecondaryMaterial(view))) {
            val overlay = deviceCenterFill ?: if (SystemUiButtonColors.palette(view) == Int.MAX_VALUE)
                SystemUiButtonColors.selectedSurfaceTint ?: SystemUiGlass.tint(view, config)
            else SystemUiGlass.tint(view, config)
            paint.color = overlay
            paint.alpha = Color.alpha(overlay) * opacity / 255
            canvas.drawPath(contour, paint)
            paint.alpha = 255
        }
        if (opacity > 0 && config.outlineEnabled) {
            val dark = SystemUiGlass.darkSurface(view)
            val progress = opacity / 255f * fade
            val strength = config.systemUiLightGain() * progress
            val hairline = mode == SystemUiScope.Mode.SHADE
            if (progress <= 0f || (!hairline && strength <= 0f)) return
            val dynamic = (media || morphing || volumeMorphTarget || smallButton) && radius == bottom
            if (hairline && !dynamic && !parentClips && !externalDeviceCenter && !notificationSurface &&
                fade == 1f && opacity == 255 && radius == bottom && width in 1..1600 && height in 1..800 &&
                (SystemUiControlGeometry.isStackDetail(view) || circular && SystemUiScope.inControlCenter(view))) {
                val key = RimKey(width, height, if (circular) 0f else radius, if (circular) 0f else smoothing,
                    circular, density, dark, strength)
                canvas.drawRenderNode(sharedRim(key, contour))
            } else {
                light.draw(canvas, contour, width, height, radius, bottom, smoothing, circular, density, dark, strength,
                    hairline = if (hairline) progress else 0f)
            }
        }
    }

    override fun draw(canvas: Canvas) {
        val v = target.get() ?: return
        val c = SystemUiGlass.config ?: return
        runCatching {
            val r = SystemUiGlass.radius(v)
            val fill = SystemUiGlass.filledArea(v)
            if (fill != null && fill.bounds.isEmpty) return@runCatching
            val save = canvas.save()
            try {
                canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
                if (fill == null) {
                    drawPlate(canvas, c, bounds.width(), bounds.height(), r, bounds.left.toFloat(), bounds.top.toFloat())
                } else {
                    // Two independent masks: the native small leading-edge radius,
                    // then the complete continuous backdrop. A partial fill must
                    // never inherit the backdrop's large radius at its moving top.
                    fill.clipBackdrop(canvas, bounds.width(), bounds.height(), r, SystemUiGlass.cornerSmoothing(v, c))
                    canvas.translate(fill.bounds.left.toFloat(), fill.bounds.top.toFloat())
                    drawPlate(canvas, c, fill.bounds.width(), fill.bounds.height(), fill.radius,
                        bounds.left + fill.bounds.left.toFloat(), bounds.top + fill.bounds.top.toFloat())
                }
            } finally { canvas.restoreToCount(save) }
        }
            .onFailure { SystemUiGlass.renderFailed(v, it) }
    }
    fun trim() {
        stopMotion()
        if (lockLens != null) node.setRenderEffect(null)
        lockLens = null
        shadeNode?.discardDisplayList()
        if (panelBackdrop.isInitialized()) panelBackdrop.value?.release()
        shadeNode = null
        releaseProgram()
        directPanelInput = false
        shadeResumeAt = 0
        shadeWidth = -1
        panelPalette = null
        panelBlendPercent = -1
        capturePalette = null
        captureBlendPercent = -1
        shadeBlurRadius = -1f
        shadeBlur = null
        if (legacyNode.isInitialized()) node.discardDisplayList()
        recordedInput = null; prepared = false; recordedWidth = 0; effectWidth = 0
        // NotificationBackgroundViewInjector updates its retained native RenderNode
        // bounds without necessarily replaying onDraw. Pre-draw must retain enough
        // geometry to rebuild our referenced child before that native list is reused.
    }
    fun stopMotion() { target.get()?.let { PostureGlass.track(it, false) } }
    fun release() {
        trim()
        if (springMapping.isInitialized()) sampling.clear()
        lastFrame = null
        drawnWidth = -1; drawnHeight = -1; inputWidth = 0; inputHeight = 0
    }
    override fun setAlpha(alpha: Int) { if (opacity != alpha) { opacity = alpha; invalidateSelf() } }
    override fun getAlpha() = opacity
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
    companion object {
        // The plugin destroys its detail views on exit. Keep a bounded set of
        // detached programs, never their owners, RenderEffects, or input nodes.
        // A program is exclusively leased until the material is trimmed or
        // switches variants. The first draw rebinds optics, palette and motion.
        private class ShadeProgram(val panel: Boolean, val moving: Boolean) {
            val shader = if (moving) PostureGlass.shader(if (panel) PANEL_MOTION_SHADER else MOTION_SHADER)
                else RuntimeShader(if (panel) PANEL_SHADER else SHADER)
        }
        private const val PROGRAM_LIMIT = 8
        private val idlePrograms = ArrayList<ShadeProgram>(PROGRAM_LIMIT)
        @Synchronized private fun obtainProgram(panel: Boolean, moving: Boolean): ShadeProgram {
            for (i in idlePrograms.lastIndex downTo 0) {
                val entry = idlePrograms[i]
                if (entry.panel == panel && entry.moving == moving) return idlePrograms.removeAt(i)
            }
            return ShadeProgram(panel, moving)
        }
        @Synchronized private fun recycleProgram(entry: ShadeProgram) {
            if (idlePrograms.size == PROGRAM_LIMIT) idlePrograms.removeAt(0)
            idlePrograms.add(entry)
        }

        // Immutable blur filters can be reused across every shade card with the same radius.
        private val blurFilters = android.util.LruCache<Float, RenderEffect>(8)

        // Only immutable shape lighting is shared. Every owner still reads its
        // own live backdrop, blur, color, tilt and motion. Never cache view pixels.
        private data class RimKey(val width: Int, val height: Int, val radius: Float, val smoothing: Float,
            val circle: Boolean, val density: Float, val dark: Boolean, val strength: Float)
        private val rims = object : android.util.LruCache<RimKey, RenderNode>(2 * 1024 * 1024) {
            // One alpha byte per mask pixel and a minimum charge to cap the node count.
            override fun sizeOf(key: RimKey, value: RenderNode) = maxOf(128 * 1024, key.width * key.height)
        }
        private fun sharedRim(key: RimKey, path: Path): RenderNode {
            rims.get(key)?.takeIf { it.hasDisplayList() }?.let { return it }
            val node = RenderNode("LiquidTab-SharedControlRim")
            node.setPosition(0, 0, key.width, key.height)
            val canvas = node.beginRecording()
            try {
                SystemUiGlasmioLight().draw(canvas, path, key.width, key.height, key.radius, key.radius,
                    key.smoothing, key.circle, key.density, key.dark, key.strength, hairline = 1f)
            }
            finally { node.endRecording() }
            // Existing display lists can still reference an evicted node.
            rims.put(key, node)
            return node
        }
        private fun cachedShadeBlur(radius: Float): RenderEffect = blurFilters.get(radius)
            ?: RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP).also { blurFilters.put(radius, it) }

        private fun shadeBackdropBlur(config: GlassConfig, density: Float, maximum: Int): Float =
            systemUiButtonBlurPx(config.systemUiShadeButtonBlur, density).coerceIn(0f, maximum.coerceAtLeast(0).toFloat())

        private val backdropSetter by lazy {
            runCatching { SystemUiMemberContract.unique(RenderNode::class.java, "setBackdropRenderEffect",
                Boolean::class.javaPrimitiveType, RenderEffect::class.java) }
                .onFailure { SystemUiGlass.diagnostic("Native-color refraction unavailable: ${it.message}") }.getOrNull()
        }
        private val preRotatedBackdrop by lazy {
            // SkiaVulkanPipeline concatenates the window buffer pre-transform
            // before BackdropFilterDrawable snapshots in device coordinates.
            runCatching {
                val properties = Class.forName("android.os.SystemProperties")
                val get = properties.getMethod("get", String::class.java, String::class.java)
                val getBoolean = properties.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
                val default = if (getBoolean.invoke(null, "ro.hwui.use_vulkan", false) == true) "skiavk" else "skiagl"
                get.invoke(null, "debug.hwui.renderer", default) == "skiavk"
            }.getOrDefault(false)
        }

        private fun backdropRotation(view: View): Int {
            if (!preRotatedBackdrop) return 0
            return when (view.rootSurfaceControl?.bufferTransformHint) {
                SurfaceControl.BUFFER_TRANSFORM_ROTATE_90 -> 1
                SurfaceControl.BUFFER_TRANSFORM_ROTATE_180 -> 2
                SurfaceControl.BUFFER_TRANSFORM_ROTATE_270 -> 3
                else -> 0
            }
        }

        private fun setBackdropCoordinates(shader: RuntimeShader, rotation: Int, width: Int, height: Int) =
            shader.setFloatUniform("backdrop", width.toFloat(), height.toFloat(), rotation.toFloat())

        val livePopup get() = backdropSetter != null
        fun liveBackdrop(mode: SystemUiScope.Mode) = mode == SystemUiScope.Mode.SHADE ||
            mode == SystemUiScope.Mode.POPUP && livePopup
        internal fun fittedRadius(width: Float, height: Float, radius: Float): Float =
            if (radius.isFinite()) radius.coerceIn(0f, min(width, height).coerceAtLeast(0f) * .5f) else 0f
        fun verify(context: android.content.Context): android.os.Bundle {
            val panelBlur = GlassConfig(systemUiShadeEnabled = true, systemUiBlurFraction = .25f)
            for (fraction in listOf(0f, .25f, 1f)) {
                val settings = panelBlur.copy(systemUiBlurFraction = fraction)
                check(shadeBackdropBlur(settings, 3f, 130) == 0f)
                check(shadeBackdropBlur(settings.copy(systemUiShadeButtonBlur = 7f), 3f, 130) == 21f)
                check(shadeBackdropBlur(settings.copy(systemUiShadeButtonBlur = 7f), 3f, 10) == 10f)
            }
            for (shade in listOf(false, true)) for (other in listOf(false, true)) {
                val saved = GlassConfig(systemUiShadeEnabled = shade, systemUiGlassEnabled = other,
                    systemUiShadeButtonBlur = 18f, systemUiExtraBlurRadius = 7f, systemUiBlurFraction = .25f)
                val config = GlassConfig.fromBundle(saved.toBundle("com.android.systemui"))
                val shadeMode = SystemUiScope.Mode.SHADE
                check(SystemUiGlass.enabled(shadeMode, config) == shade)
                check(SystemUiGlass.enabled(SystemUiScope.Mode.KEYGUARD, config) == other)
                check(SystemUiScene.blurDp(SystemUiScope.Mode.KEYGUARD, config) == 7f)
                val lock = SystemUiScope.Mode.LOCKSCREEN_NOTIFICATION
                for (material in LockScreenMaterial.entries) {
                    val test = config.copy(lockMaterial = material, lockBlurPx = 43)
                    check(SystemUiGlass.enabled(lock, test) == (material != LockScreenMaterial.NATIVE))
                    check(SystemUiGlass.enabled(shadeMode, test) == shade)
                    check(SystemUiScene.lockBlurPx(test, 130) == 43f)
                    check(SystemUiScene.lockBlurPx(test, 22) == 22f)
                    check(SystemUiScene.lockBlurPx(test.copy(lockBlurPx = 0), 130) == 0f)
                    val off = test.copy(lockEnabled = false)
                    check(!SystemUiGlass.enabled(lock, off) && !SystemUiGlass.enabled(SystemUiScope.Mode.KEYGUARD, off))
                    check(SystemUiGlass.enabled(shadeMode, off) == shade)
                    check(SystemUiScene.blurDp(shadeMode, test) == 18f)
                }
                for (mode in listOf(SystemUiScope.Mode.OVERLAY, SystemUiScope.Mode.POPUP)) {
                    check(SystemUiGlass.enabled(mode, config) == shade)
                    check(SystemUiScene.blurDp(mode, config) == 18f)
                }
                val soft = GlassConfig.fromBundle(config.copy(systemUiShadeSoftGlass = true).toBundle("com.android.systemui"))
                check(soft.systemUiShadeSoftGlass && soft.systemUiShadeContinuousCorners)
                check(!SystemUiGlass.enabled(shadeMode, soft))
                check(SystemUiScene.blurDp(shadeMode, config.copy(systemUiBlurFraction = 0f)) == 18f)
                check(SystemUiBlur.fraction(config) == if (shade) .25f else 1f)
                check(SystemUiScope.Mode.entries.none { SystemUiGlass.enabled(it, config.copy(enabled = false)) })
            }
            val legacyShade = GlassConfig.fromBundle(android.os.Bundle().apply {
                putBoolean(io.github.offlineglass.config.ConfigContract.KEY_SYSTEM_UI_GLASS_ENABLED, false)
            })
            check(!legacyShade.systemUiShadeEnabled && legacyShade.systemUiShadeButtonBlur == 0f)
            for (glass in listOf(false, true)) for (island in listOf(false, true)) {
                val config = GlassConfig(systemUiGlassEnabled = glass, systemUiIslandEnabled = island,
                    systemUiIslandAudio = true, systemUiBlurFraction = .2f)
                val restored = GlassConfig.fromBundle(config.toBundle("com.android.systemui"))
                check(restored.systemUiGlassEnabled == glass && restored.systemUiIslandEnabled == island)
                check(restored.systemUiIslandAudio && restored.systemUiBlurFraction == .2f)
            }
            val legacy = GlassConfig.fromBundle(android.os.Bundle())
            check(legacy.systemUiGlasmioCurve)
            check(legacy.systemUiShadeCornerPercent == 100f && legacy.systemUiNotificationCornerPercent == 120f)
            val oldSnapshot = legacy.copy(systemUiShadeCornerPercent = 137f).toBundle("com.android.systemui")
            oldSnapshot.remove(io.github.offlineglass.config.ConfigContract.KEY_SYSTEM_UI_NOTIFICATION_CORNER_PERCENT)
            check(GlassConfig.fromBundle(oldSnapshot).systemUiNotificationCornerPercent == 120f)
            for (percent in listOf(0f, 50f, 100f, 200f)) for (continuous in listOf(false, true)) {
                val configured = legacy.copy(systemUiGlasmioCurve = continuous, systemUiShadeCornerPercent = percent,
                    systemUiNotificationCornerPercent = 200f - percent)
                val snapshot = configured.toBundle("com.android.systemui")
                snapshot.putBoolean(io.github.offlineglass.config.ConfigContract.KEY_SYSTEM_UI_SHADE_CONTINUOUS_CORNERS, continuous)
                val restored = GlassConfig.fromBundle(snapshot)
                check(restored.systemUiShadeCornerPercent == percent && restored.systemUiNotificationCornerPercent == 200f - percent &&
                    restored.systemUiShadeContinuousCorners && restored.systemUiGlasmioCurve == continuous)
            }
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val bounds = RectF()
                for ((top, bottom) in listOf(0f to 0f, 0f to 32f, 24f to 24f, 32f to 4f)) {
                    val path = SystemUiGlassCurve.build(160f, 64f, top, bottom)
                    path.computeBounds(bounds, true)
                    check(bounds == RectF(0f, 0f, 160f, 64f) && PathMeasure(path, false).isClosed)
                }
                for ((width, height) in listOf(160f to 440f, 440f to 160f, 160f to 160f)) {
                    for (radius in listOf(0f, 24f, 80f)) {
                        val slider = SystemUiGlassCurve.build(width, height, radius, slider = true)
                        slider.computeBounds(bounds, true)
                        check(PathMeasure(slider, false).isClosed && kotlin.math.abs(bounds.width() - width) < .1f &&
                            kotlin.math.abs(bounds.height() - height) < .1f)
                    }
                }
            }
            check(legacy.systemUiGlassEnabled && legacy.systemUiIslandEnabled && !legacy.systemUiIslandAudio)
            check(!legacy.systemUiIslandContinuousCorners && !legacy.systemUiIslandAlwaysStroke)
            for (continuous in listOf(false, true)) for (stroke in listOf(false, true)) {
                val original = GlassConfig(systemUiIslandContinuousCorners = continuous,
                    systemUiIslandAlwaysStroke = stroke, systemUiIslandAudio = true, systemUiGlassEnabled = false)
                val restored = GlassConfig.fromBundle(original.toBundle("com.android.systemui"))
                check(restored.systemUiIslandContinuousCorners == continuous &&
                    restored.systemUiIslandAlwaysStroke == stroke && restored.systemUiIslandAudio &&
                    !restored.systemUiGlassEnabled)
            }
            check(fittedRadius(160f, 160f, 165f) == 80f)
            check(fittedRadius(160f, 240f, 165f) == 80f)
            check(fittedRadius(160f, 160f, 40f) == 40f)
            for (fraction in listOf(0f, .5f, 1f)) for (strength in listOf(0f, 1f, 3f)) {
                val value = GlassConfig(systemUiBlurFraction = fraction, systemUiGlassStrength = strength, homeDockMarginPercent = 42f,
                    homeShortcutBlurRadius = 17f, homeShortcutGlassBlurRadius = 23f)
                val restored = GlassConfig.fromBundle(value.toBundle("com.android.systemui"))
                check(restored.systemUiBlurFraction == fraction && restored.systemUiGlassStrength == strength && restored.homeDockMarginPercent == 42f &&
                    restored.homeShortcutBlurRadius == 17f && restored.homeShortcutGlassBlurRadius == 23f)
            }
            check(GlassConfig.fromBundle(android.os.Bundle()).systemUiBlurFraction == 1f)
            check(GlassConfig.fromBundle(android.os.Bundle()).systemUiGlassStrength == 1f)
            check(GlassConfig(systemUiGlassStrength = Float.NaN).normalized().systemUiGlassStrength == 1f)
            check(GlassConfig(systemUiGlassStrength = -1f).normalized().systemUiGlassStrength == 0f)
            check(GlassConfig(systemUiGlassStrength = 4f).normalized().systemUiGlassStrength == 3f)
            for (blur in listOf(0f, 16f, 50f, GlassConfig.MAX_SYSTEM_UI_EXTRA_BLUR_RADIUS)) {
                val value = GlassConfig(blurRadius = 4f, systemUiExtraBlurRadius = blur,
                    systemUiBlurFraction = .25f, systemUiGlassStrength = 2f, homeShortcutGlassBlurRadius = 60f)
                val restored = GlassConfig.fromBundle(value.toBundle("com.android.systemui"))
                check(restored.systemUiExtraBlurRadius == blur && restored.blurRadius == 4f &&
                    restored.systemUiBlurFraction == .25f && restored.systemUiGlassStrength == 2f &&
                    restored.homeShortcutGlassBlurRadius == 60f)
                if (blur > 0f) RenderEffect.createBlurEffect(blur * 3f, blur * 3f, Shader.TileMode.CLAMP)
            }
            check(GlassConfig(blurRadius = 100f).normalized().blurRadius == 16f)
            check(GlassConfig(systemUiExtraBlurRadius = 200f).normalized().systemUiExtraBlurRadius == 100f)
            check(GlassConfig.fromBundle(android.os.Bundle().apply {
                putFloat(io.github.offlineglass.config.ConfigContract.KEY_BLUR_RADIUS, 12f)
            }).systemUiExtraBlurRadius == 12f)
            var mappingCases = 0
            val scratch = FloatArray(2)
            for (scale in listOf(.65f, 1f, 1.3f)) for (rotation in listOf(-30f, 0f, 90f)) {
                val parent = Matrix().apply { setScale(scale, scale * 1.1f); postRotate(rotation); postTranslate(88f, 196f) }
                val child = Matrix().apply { setScale(.8f, 1.2f); postTranslate(19f, 598f) }
                for ((x, y) in listOf(0 to 0, 0 to 520, -40 to -200)) {
                    val actual = Matrix().apply { setConcat(parent, child) }
                    SystemUiSampling.translateCanvas(actual, parent, x, y, scratch)
                    val expected = Matrix(parent).apply { preTranslate(-x.toFloat(), -y.toFloat()); preConcat(child) }
                    val points = floatArrayOf(0f, 0f, 230f, 90f, 440f, 440f)
                    val reference = points.copyOf()
                    actual.mapPoints(points); expected.mapPoints(reference)
                    check(points.indices.all { kotlin.math.abs(points[it] - reference[it]) < .001f })
                    mappingCases++
                }
            }
            for (percent in listOf(-1, 0, 47, 100, 101)) {
                val liquid = GlassConfig(systemUiShadeBackgroundScalePercent = percent)
                val restored = GlassConfig.fromBundle(liquid.toBundle("com.android.systemui"))
                check(SystemUiBlur.scalePercent(restored) == percent.coerceIn(0, 100))
                check(SystemUiBlur.scalePercent(restored.copy(enabled = false)) == 100)
                check(SystemUiBlur.scalePercent(restored.copy(systemUiShadeSoftGlass = true)) == 100)
            }
            check(GlassConfig.fromBundle(android.os.Bundle()).systemUiShadeBackgroundScalePercent == 100)
            for (percent in listOf(-1, 0, 37, 100, 101)) {
                val stored = GlassConfig(systemUiShadeBackgroundBlendPercent = percent)
                val restored = GlassConfig.fromBundle(stored.toBundle("com.android.systemui"))
                val normalized = percent.coerceIn(0, 100)
                check(SystemUiShadeBlend.percent(restored) == normalized)
                check(SystemUiShadeBlend.percent(restored.copy(systemUiShadeSoftGlass = true)) == 100)
                check(SystemUiShadeBlend.percent(restored.copy(enabled = false)) == 100)
                for (progress in listOf(0f, .25f, .5f, 1f)) {
                    check(kotlin.math.abs(SystemUiShadeBlend.strength(progress, normalized) -
                        progress * normalized / 100f) < .00001f)
                }
            }
            check(SystemUiShadeBlend.percent(GlassConfig.fromBundle(android.os.Bundle())) == 100)
            val maximum = GlassConfig(systemUiShadeGlassStrength = 6f, systemUiShadeRefractionRange = 4f)
            val restoredMaximum = GlassConfig.fromBundle(maximum.toBundle("com.android.systemui"))
            check(restoredMaximum.systemUiShadeGlassStrength == 5f && restoredMaximum.systemUiShadeRefractionRange == 3f)
            val nativeComparisons = verifyShadePixels()
            val shader = PostureGlass.shader(MOTION_SHADER)
            shader.setFloatUniform("size", 320f, 120f)
            shader.setFloatUniform("offset", 0f, 0f)
            shader.setFloatUniform("radii", 28f, 28f)
            shader.setFloatUniform("shapeCircular", 0f)
            shader.setFloatUniform("refractionAmount", 12f)
            shader.setFloatUniform("refractionRange", 1f)
            RenderEffect.createRuntimeShaderEffect(shader, "content")
            val bounds = RectF()
            var cases = 0
            for (w in listOf(64f, 320f)) for (h in listOf(32f, 120f)) for (ratio in listOf(.25f, .5f)) {
                val p = SystemUiGlasmioCurve.contour(w, h, min(w, h) * ratio)
                p.computeBounds(bounds, true)
                check(kotlin.math.abs(bounds.width() - w) < .01f && kotlin.math.abs(bounds.height() - h) < .01f)
                check(PathMeasure(p, false).isClosed)
                cases++
            }
            var mediaCornerCases = 0
            for (radius in listOf(36f, 74f, 117f)) {
                val contour = SystemUiGlassCurve.build(1018f, 1090f, radius, glasmio = true)
                val reusable = Path()
                SystemUiGlasmioCurve.setContour(reusable, 1018f, 1090f, radius)
                for (path in listOf(contour, reusable)) {
                    val points = FloatArray(8)
                    check(path.pathIterator.next(points, 0) == android.graphics.PathIterator.VERB_MOVE)
                    check(points[0] == 0f && kotlin.math.abs(points[1] - radius * 1.52866495f) < .01f)
                    path.computeBounds(bounds, true)
                    check(bounds == RectF(0f, 0f, 1018f, 1090f))
                    mediaCornerCases++
                }
            }
            var secondaryRadiusCases = 0
            for (source in listOf(0f, 37f, 110f)) for (scale in listOf(0f, .5f, 1f, 2f)) {
                for (progress in listOf(0f, .125f, .5f, .875f, 1f)) {
                    val native = source * (1f - progress) + 112f * progress
                    val expected = source * (1f - progress) + 112f * scale * progress
                    check(kotlin.math.abs(SystemUiSecondaryRadius.interpolateRadius(native, source, progress, scale) -
                        expected) < .001f)
                    secondaryRadiusCases++
                }
            }
            return android.os.Bundle().apply { putBoolean("passed", true); putInt("continuousContourCases", cases); putInt("springMappingCases", mappingCases)
                putInt("mediaCornerCases", mediaCornerCases)
                putInt("secondaryRadiusCases", secondaryRadiusCases)
                putInt("stackRimCases", verifyStackRim())
                putInt("glasmioCurveCases", verifyGlasmioCurves())
                putInt("headsUpShadowCorners", SystemUiHeadsUpShadow.verify())
                putInt("headsUpShadowMotion", SystemUiHeadsUpShadow.verifyMotion())
                putInt("notificationModalCases", SystemUiNotificationModal.verify(context))
                putInt("notificationBlurCases", SystemUiBlur.verifyNotificationBlur())
                putInt("sharedRimPixels", verifySharedRims())
                putInt("notificationHairlineCases", verifyNotificationHairline())
                putInt("headsUpHairlineCases", verifyHeadsUpRim(context))
                putInt("retainedPanelSizes", verifyPanelResize())
                putInt("retainedProgramLeases", verifyProgramReuse())
                putInt("keyguardCaptureCases", SystemUiScene.verifyKeyguardExclusions())
                putInt("keyguardNotificationBaseCases", verifyKeyguardNotificationBase())
                putInt("keyguardLensCases", verifyKeyguardLens())
                putInt("fusionNativeFillCases", SystemUiFusionDetailMaterial.verifyNativeFill())
                putInt("fusionOutlineCases", SystemUiGlass.verifyFusionOutline(context))
                putInt("lockShortcutSettings", io.github.offlineglass.config.LocalSettings.verifyLockShortcutStorage(context))
                putInt("lockShortcutCases", SystemUiLockscreen.verify(context))
                putInt("secondaryPalettePixels", verifySecondaryPalette())
                putInt("nativeBackdropPixelsCompared", nativeComparisons)
                putInt("rotatedBackdropPixels", verifyRotatedBackdrop())
                putInt("notificationCropPixels", verifyNotificationCrop())
                putInt("controlCropPixels", verifyControlCrop())
                putInt("controlBlendCases", SystemUiControlBlend.verify())
                putInt("solidSliderFillCases", SystemUiSliderColor.verify())
                putInt("controlCenterOutlineCases", io.github.offlineglass.config.ControlCenterLayout.verify())
                putInt("rtMappingCases", SystemUiRtSampling.verifyMapping()); putInt("fillContourCases", SystemUiFillClip.verify())
                putInt("sceneScopeCases", SystemUiScope.verify()) }
        }

        private fun verifyKeyguardLens(): Int {
            val lens = LockCardGlass()
            val ink = Paint().apply { color = Color.WHITE }
            // Without a native tint the clear face must preserve wallpaper luminance.
            fun sample(outline: Boolean, fill: Int, gray: Int = 32): IntArray {
                val pad = LockCardGlass.inset(320, 160, 2f)
                val effect = lens.effect(320, 160, 2f, pad, 48f, 48f, fill, if (outline) 1f else 0f, true, outline)
                val bitmap = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(
                    320 + 2 * pad, 160 + 2 * pad, effect) { it.drawColor(Color.rgb(gray, gray, gray)) }
                return try {
                    IntArray(81) { Color.red(bitmap.getPixel(pad + 160, pad + it)) }
                } finally { bitmap.recycle() }
            }
            val plain = sample(false, 0)
            val edged = sample(true, 0)
            val tinted = sample(true, 0x40ffffff)
            val day = sample(true, 0, 160)
            check(edged.last() in 30..34 && day.last() in 158..162) {
                "Lock face luminance dark=${edged.last()} light=${day.last()}"
            }
            check((0..16).any { kotlin.math.abs(edged[it] - plain[it]) > 3 }) { "Missing Glasmio edge" }
            // The desktop face has a one-pixel guard. Ink must survive a white base,
            // without tinting the center or relying on a dark backdrop.
            val white = sample(true, Color.WHITE)
            check(white[1] < 240 && white.last() == 255) { "Lock hairline ${white[1]}" }
            check(sample(false, Color.WHITE)[1] == 255)
            val expectedRed = edged.last() + (255 - edged.last()) * 64 / 255
            check(kotlin.math.abs(tinted.last() - expectedRed) <= 3) { "Base ${edged.last()} overlay ${tinted.last()}" }
            // One cached lens, two card shapes and a return to the first shape.
            for (height in listOf(64, 128, 64)) {
                val width = 240
                val pad = LockCardGlass.inset(width, height, 1f)
                val effect = lens.effect(width, height, 1f, pad,
                    24f, if (height == 64) 16f else 32f, 0, 1f, height == 64, true)
                val bitmap = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(
                    width + 2 * pad, height + 2 * pad, effect) { canvas ->
                    canvas.drawColor(Color.BLACK)
                    val mid = pad + height * .5f
                    canvas.drawRect(pad + 12f, mid - 5f, pad + 35f, mid + 5f, ink)
                    canvas.drawRect(pad + 105f, mid - 5f, pad + 107f, mid + 5f, ink)
                }
                try {
                    val origin = pad
                    val y = origin + height / 2
                    val center = bitmap.getPixel(origin + width / 2, y)
                    check(Color.alpha(center) == 255 && Color.red(center) < 64)
                    check(Color.alpha(bitmap.getPixel(origin, origin)) == 0)
                    check(Color.alpha(bitmap.getPixel(origin + width + 1, y)) == 0)
                    check(Color.alpha(bitmap.getPixel(origin + width - 4, y)) > 200)
                    check(Color.alpha(bitmap.getPixel(origin + width / 2, origin + height - 4)) > 200)
                    check(Color.red(bitmap.getPixel(origin + 4, y)) > 120) { "Missing desktop refraction h=$height" }
                    check(Color.red(bitmap.getPixel(origin + 105, y)) > 120 &&
                        Color.red(bitmap.getPixel(origin + 104, y)) < 64) { "Blurred clear face" }
                } finally { bitmap.recycle() }
            }
            return 9
        }

        private fun verifyKeyguardNotificationBase(): Int {
            val token = FloatArray(42).apply {
                this[11] = 1f; this[12] = 1f; this[13] = 1f
                this[14] = .1f; this[18] = 1f
            }
            check(SystemUiPanelPalette.Colors(token).baseColor() == 0x1affffff)
            token[18] = .5f
            check(SystemUiPanelPalette.Colors(token).baseColor() == 0x0dffffff)
            check(SystemUiPanelPalette.clear.baseColor() == null)
            return 3
        }

        private fun verifyProgramReuse(): Int {
            val variants = listOf(false to false, false to true, true to false, true to true)
            val original = variants.map { obtainProgram(it.first, it.second) }
            check(original.map { it.shader }.distinct().size == variants.size)
            original.forEach(::recycleProgram)
            repeat(4) {
                val leased = variants.map { obtainProgram(it.first, it.second) }
                check(leased == original)
                leased.forEach(::recycleProgram)
            }
            return 4 * variants.size
        }

        private fun verifyHeadsUpRim(context: android.content.Context): Int {
            val view = View(context)
            val material = SystemUiMaterial(view)
            var cases = 0
            for (height in listOf(80, 120, 80)) for (alpha in listOf(255, 128)) {
                val left = if (height == 80) 6 else 18
                val width = 224 - 2 * left
                val contour = material.outline(width.toFloat(), height.toFloat(), 32f,
                    SystemUiGlass.GLASMIO_CURVE, if (height == 80) 32f else 16f)
                material.headsUpLeft = left.toFloat()
                material.headsUpGain = 0f
                material.alpha = alpha
                val frame = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(224, height) {
                    it.drawColor(Color.WHITE)
                    val save = it.save()
                    it.translate(left.toFloat(), 0f)
                    it.clipPath(contour)
                    it.translate(-left.toFloat(), 0f)
                    it.drawColor(Color.WHITE)
                    material.finishHeadsUpRim(it, view)
                    it.restoreToCount(save)
                }
                try {
                    val edge = Color.red(frame.getPixel(left, height / 2))
                    check(edge < 255 && frame.getPixel(left - 1, height / 2) == Color.WHITE)
                    check(frame.getPixel(left, 0) == Color.WHITE && frame.getPixel(112, height / 2) == Color.WHITE)
                    check(kotlin.math.abs(Color.red(frame.getPixel(112, height - 1)) - edge) <= 2)
                    cases++
                } finally { frame.recycle() }
            }
            return cases
        }

        private fun verifyNotificationHairline(): Int {
            val light = SystemUiGlasmioLight()
            val w = 192
            val h = 96
            var cases = 0
            for (curve in listOf(SystemUiGlass.GLASMIO_CURVE, SystemUiGlass.SHADE_MIUIX_CURVE, 0f)) {
                val path = if (curve == 0f) Path().apply {
                    addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), 28f, 28f, Path.Direction.CW)
                } else SystemUiGlassCurve.contour(w.toFloat(), h.toFloat(), 28f, 18f,
                    glasmio = curve == SystemUiGlass.GLASMIO_CURVE)
                for (night in listOf(false, true)) for (progress in listOf(1f, .5f)) {
                    // Reuse one shader as the row changes shape, fades, and returns to a normal panel.
                    val frame = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(3 * w, h) {
                        it.drawColor(Color.WHITE)
                        it.drawRect(w.toFloat(), 0f, 3f * w, h.toFloat(), Paint().apply { color = Color.GRAY })
                        for (i in 0..2) {
                            light.draw(it, path, w, h, 28f, if (curve == 0f) 28f else 18f, curve, false,
                                3f, night, if (i == 0) 0f else progress, if (i == 2) 0f else progress)
                            it.translate(w.toFloat(), 0f)
                        }
                    }
                    try {
                        fun red(x: Int, y: Int) = Color.red(frame.getPixel(x, y))
                        val expected = 255f - (if (night) 78f else 70f) * .9f * progress
                        for (value in listOf(red(0, h / 2), red(w - 1, h / 2), red(w / 2, 0), red(w / 2, h - 1)))
                            check(kotlin.math.abs(value - expected) <= 3f) { "notification rim $curve $value vs $expected" }
                        check(red(0, 0) == 255 && red(w / 2, h / 2) == 255)
                        check((1..27).any { red(it, it) < 250 })
                        val gray = Color.red(Color.GRAY)
                        check(red(w + w / 2, 0) < gray && red(w + w / 2, 1) > gray)
                        check(red(2 * w + w / 2, 0) > gray)
                        cases++
                    } finally { frame.recycle() }
                }
            }
            return cases
        }

        private fun verifySharedRims(): Int {
            var pixels = 0
            val w = 128
            val h = 96
            val direct = SystemUiGlasmioLight()
            for (curve in listOf(0f, SystemUiGlass.GLASMIO_CURVE, SystemUiGlass.SHADE_MIUIX_CURVE))
                for (dark in listOf(true, false)) {
                val circle = curve == 0f
                val path = if (circle) Path().apply { addCircle(w / 2f, h / 2f, h / 2f, Path.Direction.CW) }
                    else if (curve == SystemUiGlass.GLASMIO_CURVE) SystemUiGlasmioCurve.contour(w.toFloat(), h.toFloat(), 30f)
                    else SystemUiGlassCurve.stackDetail(w.toFloat(), h.toFloat(), 30f, true)
                val key = RimKey(w, h, if (circle) 0f else 30f, curve, circle, 2f, dark, .85f)
                val node = sharedRim(key, path)
                check(sharedRim(key, path) === node)
                val frame = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(w * 2, h) {
                    it.drawColor(Color.GRAY)
                    direct.draw(it, path, w, h, key.radius, key.radius, curve, circle, key.density, dark, key.strength, hairline = 1f)
                    it.translate(w.toFloat(), 0f)
                    it.drawRenderNode(node)
                }
                try {
                    var painted = 0
                    for (y in 0 until h) for (x in 0 until w) {
                        val reference = frame.getPixel(x, y)
                        if (reference != Color.GRAY) painted++
                        check(pixelError(reference, frame.getPixel(w + x, y)) <= 2) { "control rim $x,$y" }
                        pixels++
                    }
                    check(painted > 0)
                    check(Color.red(frame.getPixel(if (circle) (w - h) / 2 else 0, h / 2)) < Color.red(Color.GRAY))
                    check(frame.getPixel(w / 2, h / 2) == Color.GRAY)
                    check(Color.red(frame.getPixel(w / 2, 1)) > Color.red(Color.GRAY))
                    check(Color.red(frame.getPixel(w / 2, h - 2)) > Color.red(Color.GRAY))
                } finally { frame.recycle() }
            }
            return pixels
        }

        private fun verifyPanelResize(): Int {
            val input = RenderNode("LiquidTab-ResizeInput")
            val lens = RenderNode("LiquidTab-ResizeLens")
            val sizes = listOf(40 to 36, 264 to 148, 132 to 72, 44 to 52, 264 to 148)
            try {
                lens.setRenderEffect(cachedShadeBlur(3f))
                for ((w, h) in sizes) {
                    input.setPosition(0, 0, w, h)
                    lens.setPosition(0, 0, w, h)
                    if (!input.hasDisplayList()) {
                        input.beginRecording().drawColor(Color.BLUE)
                        input.endRecording()
                    }
                    if (!lens.hasDisplayList()) {
                        lens.beginRecording().drawRenderNode(input)
                        lens.endRecording()
                    }
                    val frame = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(w + 4, h + 4) {
                        it.drawColor(Color.WHITE)
                        it.drawRenderNode(lens)
                    }
                    try {
                        check(frame.getPixel(w - 2, h - 2) == Color.BLUE && frame.getPixel(w + 2, h + 2) == Color.WHITE) {
                            "panel resize $w x $h"
                        }
                    } finally { frame.recycle() }
                }
            } finally { lens.discardDisplayList(); input.discardDisplayList() }
            return sizes.size
        }

        private fun verifyGlasmioCurves(): Int {
            var count = 0
            val path = Path()
            val bounds = RectF()
            for ((w, h) in listOf(168f to 504f, 420f to 96f, 1100f to 288f, 310f to 310f)) {
                val half = min(w, h) * .5f
                for ((top, bottom) in listOf(0f to half, half to 0f, half to half, half * .8f to half * .4f)) {
                    SystemUiGlasmioCurve.setContour(path, w, h, top, bottom)
                    path.computeBounds(bounds, true)
                    check(bounds == RectF(0f, 0f, w, h) && PathMeasure(path, false).isClosed)
                    val atlas = SystemUiGlassCurve.build(w, h, top, bottom, glasmio = true)
                    check(path.approximate(.05f).contentEquals(atlas.approximate(.05f)))
                    val vertices = FloatArray(8)
                    val iterator = path.pathIterator
                    while (iterator.hasNext()) {
                        val verb = iterator.next(vertices, 0)
                        check(verb != PathIterator.VERB_CUBIC && verb != PathIterator.VERB_CONIC)
                    }
                    count++
                }
            }
            return count
        }

        private fun verifyStackRim(): Int {
            var cases = 0
            // Compile and bind the actual shade shaders with the nonzero
            // continuous-rim uniforms used by regular and layered cards.
            val shader = RuntimeShader(SHADER)
            val panel = RuntimeShader(PANEL_SHADER)
            for ((width, height) in listOf(420f to 96f, 206f to 206f)) {
                for (radius in listOf(16f, 32f, height * .5f)) for (glasmio in listOf(false, true, false)) {
                    val contour = SystemUiGlassCurve.stackDetail(width, height, radius, continuous = true, glasmio = glasmio)
                    val editor = SystemUiGlassCurve.contour(width, height, radius, slider = true, glasmio = glasmio)
                    check(contour.approximate(.1f).contentEquals(editor.approximate(.1f)))
                    for (lens in listOf(shader, panel)) {
                        lens.setFloatUniform("size", width, height)
                        lens.setFloatUniform("radii", radius, radius)
                        lens.setFloatUniform("continuousCurve", if (glasmio) 1f else 0f)
                        if (!glasmio) {
                            val x = minOf(width * .5f, radius * 2f)
                            val y = minOf(height * .5f, radius * 2f)
                            val rim = SystemUiGlassCurve.cornerRim(contour, width, height, x, y)
                            check(rim.size == 17 && rim.all { it.isFinite() && it in .999f..2f } && rim[8] > 1f)
                            lens.setFloatUniform("cornerExtent", x, y)
                            lens.setFloatUniform("cornerRim", rim)
                        } else lens.setFloatUniform("cornerExtent", 0f, 0f)
                        RenderEffect.createRuntimeShaderEffect(lens, "content")
                    }
                    cases++
                }
            }
            return cases
        }

        private fun verifySecondaryPalette(): Int {
            val width = 48
            val height = 36
            val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                val swatches = intArrayOf(Color.BLACK, Color.WHITE, Color.RED, Color.BLUE,
                    Color.rgb(43, 93, 61), Color.TRANSPARENT)
                for (y in 0 until height) for (x in 0 until width) source.setPixel(x, y, swatches[x / 8])
                val neutral = FloatArray(42).apply {
                    this[5] = 1f; this[9] = 1f; this[17] = 1f; this[33] = 1f
                    this[11] = 1f; this[12] = 1f; this[13] = 1f
                    this[14] = 1f; this[6] = .1f
                }
                val colors = listOf(SystemUiPanelPalette.Colors(neutral),
                    SystemUiPanelPalette.Colors(null, Color.argb(179, 125, 125, 125), Color.rgb(18, 150, 0)))
                var count = 0
                for (lens in listOf(RuntimeShader(PANEL_SHADER), PostureGlass.shader(PANEL_MOTION_SHADER))) {
                    lens.setInputShader("content", BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                    lens.setFloatUniform("size", width.toFloat(), height.toFloat())
                    lens.setFloatUniform("offset", 0f, 0f)
                    lens.setFloatUniform("radii", 12f, 12f)
                    lens.setFloatUniform("refractionAmount", 0f)
                    lens.setFloatUniform("refractionRange", 1f)
                    lens.setFloatUniform("shapeCircular", 0f)
                    setBackdropCoordinates(lens, 0, width, height)
                    setSourceBounds(lens, 0, width, width)
                    for ((index, palette) in colors.withIndex()) for (percent in listOf(0, 50, 100)) {
                        palette.bind(lens, percent)
                        val pixels = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(width, height) {
                            it.drawPaint(Paint().apply { shader = lens })
                        }
                        try {
                            for ((i, input) in swatches.withIndex()) for (y in 12..23) {
                                val output = pixels.getPixel(i * 8 + 4, y)
                                check(Color.alpha(output) == Color.alpha(input))
                                if (percent == 0) check(pixelError(input, output) <= 2)
                                if (index == 0 && percent == 100 && input != Color.TRANSPARENT) {
                                    val expected = Color.rgb((Color.red(input) + 25).coerceAtMost(255),
                                        (Color.green(input) + 25).coerceAtMost(255), (Color.blue(input) + 25).coerceAtMost(255))
                                    check(pixelError(expected, output) <= 2)
                                }
                                if (index == 1 && percent == 100 && input == Color.WHITE)
                                    check(Color.red(output) in 133..151)
                                count++
                            }
                        } finally { pixels.recycle() }
                    }
                }
                return count
            } finally { source.recycle() }
        }
        /** Runs only through the existing debug verification entry point. */
        private fun verifyShadePixels(): Int {
            // An ordinary manager process can exercise the reference lens. The
            // system-domain probe additionally compares the vendor backdrop pass.
            val setter = backdropSetter
            val w = 128
            val h = 64
            val lease = obtainProgram(panel = false, moving = true)
            val shader = lease.shader
            shader.setFloatUniform("size", w.toFloat(), h.toFloat())
            shader.setFloatUniform("offset", 0f, 0f)
            shader.setFloatUniform("radii", 24f, 24f)
            shader.setFloatUniform("shapeCircular", 0f)
            shader.setFloatUniform("refractionRange", 3f)
            val ink = Paint()
            val dark = Color.rgb(25, 68, 103)
            val light = Color.rgb(187, 203, 152)
            fun base(canvas: Canvas) {
                canvas.drawColor(light)
                ink.color = dark
                canvas.drawRect(0f, 0f, 29f, h.toFloat(), ink)
            }
            fun render(effect: RenderEffect, backdrop: Boolean): Bitmap {
                val node = RenderNode("LiquidTab-colored-lens-verification")
                node.setPosition(11, 7, w + 11, h + 7)
                val recording = node.beginRecording(w, h)
                try { if (!backdrop) base(recording) } finally { node.endRecording() }
                if (backdrop) checkNotNull(setter).invoke(node, effect) else node.setRenderEffect(effect)
                val path = Path().apply { addRoundRect(RectF(11f, 7f, w + 11f, h + 7f), 24f, 24f, Path.Direction.CW) }
                try {
                    return io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(w + 22, h + 14) { canvas ->
                        canvas.drawColor(dark)
                        val under = canvas.save()
                        canvas.translate(11f, 7f)
                        base(canvas)
                        canvas.restoreToCount(under)
                        val save = canvas.save()
                        canvas.clipPath(path)
                        canvas.drawRenderNode(node)
                        canvas.restoreToCount(save)
                        ink.color = Color.YELLOW
                        canvas.drawRect(20f, 36f, 24f, 40f, ink)
                    }
                } finally { node.discardDisplayList() }
            }
            var compared = 0
            for (amount in listOf(0f, 60f)) {
                shader.setFloatUniform("refractionAmount", amount)
                val effect = RenderEffect.createRuntimeShaderEffect(shader, "content")
                // An in-flight frame must keep its own uniforms even after a
                // subsequent owner writes different values into the builder.
                shader.setFloatUniform("refractionAmount", 60f - amount)
                val reference = render(effect, false)
                try {
                    check(reference.getPixel(15, 39) == (if (amount == 0f) dark else light))
                    check(reference.getPixel(22, 38) == Color.YELLOW)
                    if (setter != null) {
                        val actual = render(effect, true)
                        try {
                            for (y in 29..47) for (x in 14..135) {
                                val expected = reference.getPixel(x, y)
                                val value = actual.getPixel(x, y)
                                check(kotlin.math.abs(Color.red(expected) - Color.red(value)) <= 2 &&
                                    kotlin.math.abs(Color.green(expected) - Color.green(value)) <= 2 &&
                                    kotlin.math.abs(Color.blue(expected) - Color.blue(value)) <= 2) {
                                    "Native lens differs at $x,$y (amount=$amount, expected=$expected actual=$value)"
                                }
                                compared++
                            }
                            check(actual.getPixel(12, 8) == reference.getPixel(12, 8))
                        } finally { actual.recycle() }
                    }
                } finally { reference.recycle() }
            }
            recycleProgram(lease)
            return compared
        }
        // An asymmetric source makes a displaced or mirrored edge directly observable.
        // Compare actual shader output for a cropped plate with the same pixels of a full plate.
        private fun verifyNotificationCrop(): Int {
            val width = 192
            val height = 64
            val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            for (x in 0 until width) for (y in 0 until height)
                source.setPixel(x, y, Color.rgb(x, 255 - x, (x / 9 % 2) * 240))
            var count = 0
            try {
                for (lens in listOf(RuntimeShader(SHADER), PostureGlass.shader(MOTION_SHADER))) {
                    lens.setFloatUniform("size", width.toFloat(), height.toFloat())
                    lens.setFloatUniform("radii", 28f, 28f)
                    lens.setFloatUniform("shapeCircular", 0f)
                    lens.setFloatUniform("refractionAmount", 26f)
                    lens.setFloatUniform("refractionRange", 1f)
                    fun render(left: Int, right: Int): Bitmap {
                        val cropped = Bitmap.createBitmap(source, left, 0, right - left, height)
                        try {
                            lens.setInputShader("content", BitmapShader(cropped, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                            lens.setFloatUniform("offset", left.toFloat(), 0f)
                            setSourceBounds(lens, left, right, width)
                            return io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(right - left, height) {
                                it.drawPaint(Paint().apply { shader = lens })
                            }
                        } finally { if (cropped !== source) cropped.recycle() }
                    }
                    val full = render(0, width)
                    try {
                        for ((left, right) in listOf(52 to width, 0 to 137, 29 to 147, 0 to width)) {
                            val part = render(left, right)
                            try {
                                for (x in left until right) for (y in 28..35) {
                                    check(part.getPixel(x - left, y) == full.getPixel(x, y)) { "Notification crop $left..$right at $x,$y" }
                                    count++
                                }
                            } finally { part.recycle() }
                        }
                    } finally { full.recycle() }
                }
            } finally { source.recycle() }
            return count
        }

        private fun verifyControlCrop(): Int {
            var count = 0
            for ((width, height) in listOf(192 to 192, 80 to 192, 192 to 80)) {
                for ((left, right) in listOf(width * 2 / 3 to width, 0 to width / 3)) {
                    val source = Bitmap.createBitmap(right - left, height, Bitmap.Config.ARGB_8888)
                    try {
                        source.eraseColor(Color.WHITE)
                        for (lens in listOf(RuntimeShader(SHADER), PostureGlass.shader(MOTION_SHADER))) {
                            lens.setInputShader("content", BitmapShader(source, Shader.TileMode.DECAL, Shader.TileMode.CLAMP))
                            lens.setFloatUniform("size", width.toFloat(), height.toFloat())
                            lens.setFloatUniform("offset", left.toFloat(), 0f)
                            lens.setFloatUniform("radii", 30f, 30f)
                            lens.setFloatUniform("shapeCircular", 0f)
                            lens.setFloatUniform("refractionAmount", 72f)
                            lens.setFloatUniform("refractionRange", 3f)
                            setSourceBounds(lens, left, right, width)
                            val result = io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(right - left, height) {
                                it.drawPaint(Paint().apply { shader = lens })
                            }
                            try {
                                val boundary = if (left > 0) 0 else right - left - 1
                                for (y in height / 3 until height * 2 / 3) {
                                    check(Color.alpha(result.getPixel(boundary, y)) == 255) {
                                        "Control backdrop crop exposed transparency: $width x $height at $left..$right"
                                    }
                                    count++
                                }
                            } finally { result.recycle() }
                        }
                    } finally { source.recycle() }
                }
            }
            return count
        }

        private fun verifyRotatedBackdrop(): Int {
            val setter = backdropSetter
            val width = 194
            val height = 86
            val colors = Paint().apply {
                shader = LinearGradient(0f, 0f, 148f, 61f,
                    intArrayOf(Color.rgb(20, 58, 112), Color.rgb(237, 172, 56), Color.rgb(71, 108, 235)),
                    null, Shader.TileMode.MIRROR)
            }
            val node = RenderNode("LiquidTab-BackdropBufferRotationTest")
            node.setPosition(0, 0, width, height)
            node.beginRecording()
            node.endRecording()
            var count = 0
            try {
                for (lens in listOf(RuntimeShader(SHADER), PostureGlass.shader(MOTION_SHADER).apply {
                    setFloatUniform("postureTilt", -.18f, .12f)
                    setFloatUniform("fullSurfaceWeight", 1f)
                })) {
                    lens.setFloatUniform("size", width.toFloat(), height.toFloat())
                    lens.setFloatUniform("radii", 30f, 23f)
                    lens.setFloatUniform("shapeCircular", 0f)
                    lens.setFloatUniform("refractionAmount", 37f)
                    lens.setFloatUniform("refractionRange", 1.7f)
                    for (crop in listOf(Rect(0, 0, width, height), Rect(14, 9, width - 7, height - 3))) {
                        val w = crop.width()
                        val h = crop.height()
                        lens.setFloatUniform("offset", crop.left.toFloat(), crop.top.toFloat())
                        setSourceBounds(lens, crop.left, crop.right, width, crop.top, crop.bottom, height)
                        fun render(rotation: Int, mapping: Int = rotation): Bitmap {
                            setBackdropCoordinates(lens, mapping, w, h)
                            val effect = RenderEffect.createRuntimeShaderEffect(lens, "content")
                            val swapped = rotation % 2 != 0
                            val deviceWidth = if (swapped) h else w
                            val deviceHeight = if (swapped) w else h
                            fun drawSource(canvas: Canvas) {
                                when (rotation) {
                                    1 -> canvas.translate(h.toFloat(), 0f)
                                    2 -> canvas.translate(w.toFloat(), h.toFloat())
                                    3 -> canvas.translate(0f, w.toFloat())
                                }
                                canvas.rotate(rotation * 90f)
                                canvas.translate(-crop.left.toFloat(), -crop.top.toFloat())
                                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), colors)
                            }
                            if (setter != null) {
                                setter.invoke(node, effect)
                                return io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(deviceWidth, deviceHeight) {
                                    drawSource(it)
                                    it.drawRenderNode(node)
                                }
                            }
                            // The manager cannot call the hidden backdrop API.
                            // Supply the same cropped, device-aligned input to the effect.
                            val source = RenderNode("LiquidTab-BackdropInputTest")
                            source.setPosition(0, 0, deviceWidth, deviceHeight)
                            val recording = source.beginRecording()
                            try { drawSource(recording) } finally { source.endRecording() }
                            source.setRenderEffect(effect)
                            return try {
                                io.github.offlineglass.rendering.BoundedContourGpuProbe.renderNode(deviceWidth, deviceHeight) {
                                    it.drawRenderNode(source)
                                }
                            } finally { source.discardDisplayList() }
                        }
                        val reference = render(0)
                        try {
                            for (rotation in 1..3) {
                                val fixed = render(rotation)
                                val old = render(rotation, mapping = 0)
                                try {
                                    var different = 0
                                    for (y in 1 until h - 1 step 3) for (x in 1 until w - 1 step 3) {
                                        val dx = when (rotation) { 1 -> h - 1 - y; 2 -> w - 1 - x; else -> y }
                                        val dy = when (rotation) { 1 -> x; 2 -> h - 1 - y; else -> w - 1 - x }
                                        val expected = reference.getPixel(x, y)
                                        check(pixelError(expected, fixed.getPixel(dx, dy)) <= 3) {
                                            "Backdrop orientation $rotation, crop=$crop, at $x,$y"
                                        }
                                        if (pixelError(expected, old.getPixel(dx, dy)) > 3) different++
                                        count++
                                    }
                                    check(different > 10) { "Backdrop regression fixture did not expose the old mapping" }
                                } finally { fixed.recycle(); old.recycle() }
                            }
                        } finally { reference.recycle() }
                    }
                }
            } finally { node.discardDisplayList() }
            return count
        }

        private fun pixelError(a: Int, b: Int): Int = maxOf(
            kotlin.math.abs(Color.red(a) - Color.red(b)),
            kotlin.math.abs(Color.green(a) - Color.green(b)),
            kotlin.math.abs(Color.blue(a) - Color.blue(b)),
        )

        private fun setSourceBounds(shader: RuntimeShader, left: Int, right: Int, width: Int,
            top: Int = 0, bottom: Int = 0, height: Int = 0) {
            if (left == 0 && right == width && top == 0 && bottom == height)
                shader.setFloatUniform("safeSampleBounds", 0f, 0f, 0f, 0f)
            else shader.setFloatUniform("safeSampleBounds",
                if (left > 0) .5f else -1e6f, if (top > 0) .5f else -1e6f,
                if (right < width) maxOf(.501f, right - left - .5f) else 1e6f,
                if (bottom < height) maxOf(.501f, bottom - top - .5f) else 1e6f)
        }

        private const val UNIFORMS = """
uniform float2 size;
uniform float2 offset;
uniform float2 radii;
uniform float refractionAmount;
uniform float refractionRange;
uniform float shapeCircular;
uniform float continuousCurve;
uniform float2 cornerExtent;
uniform float cornerRim[17];
uniform float4 safeSampleBounds;
uniform float3 backdrop;
"""
        private const val REFRACTION = DESKTOP_GLASMIO_OPTICS + """
float2 plateCoordinates(float2 device) {
    if (backdrop.z == 1.0) return float2(device.y, backdrop.y - device.x);
    if (backdrop.z == 2.0) return backdrop.xy - device;
    if (backdrop.z == 3.0) return float2(backdrop.x - device.y, device.x);
    return device;
}
half4 sampleBackdrop(float2 point) {
    if (safeSampleBounds.z > safeSampleBounds.x)
        point = clamp(point, safeSampleBounds.xy, safeSampleBounds.zw);
    if (backdrop.z == 1.0) point = float2(backdrop.y - point.y, point.x);
    else if (backdrop.z == 2.0) point = backdrop.xy - point;
    else if (backdrop.z == 3.0) point = float2(point.y, backdrop.x - point.x);
    return content.eval(point);
}
float cornerBoundary(float ray) {
    if (ray < 8.0) {
        if (ray < 4.0) {
            if (ray < 2.0) {
                if (ray < 1.0) {
                    return mix(cornerRim[0], cornerRim[1], ray - 0.0);
                }
                return mix(cornerRim[1], cornerRim[2], ray - 1.0);
            }
            if (ray < 3.0) {
                return mix(cornerRim[2], cornerRim[3], ray - 2.0);
            }
            return mix(cornerRim[3], cornerRim[4], ray - 3.0);
        }
        if (ray < 6.0) {
            if (ray < 5.0) {
                return mix(cornerRim[4], cornerRim[5], ray - 4.0);
            }
            return mix(cornerRim[5], cornerRim[6], ray - 5.0);
        }
        if (ray < 7.0) {
            return mix(cornerRim[6], cornerRim[7], ray - 6.0);
        }
        return mix(cornerRim[7], cornerRim[8], ray - 7.0);
    }
    if (ray < 12.0) {
        if (ray < 10.0) {
            if (ray < 9.0) {
                return mix(cornerRim[8], cornerRim[9], ray - 8.0);
            }
            return mix(cornerRim[9], cornerRim[10], ray - 9.0);
        }
        if (ray < 11.0) {
            return mix(cornerRim[10], cornerRim[11], ray - 10.0);
        }
        return mix(cornerRim[11], cornerRim[12], ray - 11.0);
    }
    if (ray < 14.0) {
        if (ray < 13.0) {
            return mix(cornerRim[12], cornerRim[13], ray - 12.0);
        }
        return mix(cornerRim[13], cornerRim[14], ray - 13.0);
    }
    if (ray < 15.0) {
        return mix(cornerRim[14], cornerRim[15], ray - 14.0);
    }
    return mix(cornerRim[15], cornerRim[16], ray - 15.0);
}
float rimWeight(float2 coord) {
    float2 p = coord + offset - size * 0.5;
    float radius = p.y < 0.0 ? radii.x : radii.y;
    float band = max(min(radius, 24.0), 1.0) * refractionRange;
    if (band <= 0.0) return 0.0;
    if (shapeCircular > 0.5)
        return clamp(1.0 + (length(p) - min(size.x, size.y) * 0.5) / band, 0.0, 1.0);
    float d;
    if (continuousCurve > 0.5) {
        d = desktopG2(p, size * 0.5, float2(radius), 1.0).z;
    } else if (cornerExtent.x > 0.0) {
        float2 edge = abs(p) - size * 0.5;
        float2 corner = 1.0 + edge / cornerExtent;
        if (min(corner.x, corner.y) <= 0.0) d = max(edge.x, edge.y);
        else {
            float span = corner.x + corner.y;
            float ray = corner.y * 16.0 / span;
            float boundary = cornerBoundary(ray);
            d = (span - boundary) * length(cornerExtent * corner / span);
        }
    } else {
        float2 q = abs(p) - (size * 0.5 - radius);
        float nearest = max(q.x, q.y);
        // The flat interior of large expanding panels has no radial
        // component. Keep the exact round-rect distance at the corners.
        d = (nearest <= 0.0 ? nearest : length(max(q, 0.0))) - radius;
    }
    return clamp(1.0 + d / band, 0.0, 1.0);
}
float2 refractedPoint(float2 coord, float amount, float rim) {
    if (rim <= 0.0 || amount <= 0.0) return coord;
    float2 p = coord + offset - size * 0.5;
    float2 n = normalize((shapeCircular > 0.5 ? p : p / max(size * 0.5, float2(1.0))) + float2(0.00001));
    return coord - n * amount * rim * rim;
}
"""
        private const val MOTION_UNIFORMS = """
uniform shader content;
uniform float2 postureTilt;
uniform float fullSurfaceWeight;
""" + UNIFORMS + REFRACTION + FlowingLiquid.FIELD + LiquidMotion.RIPPLE_FIELD + FlowingLiquid.MATERIAL_OPTICS
        private const val MOTION_POINT = """
float2 movingPoint(float2 coord) {
    float rim = rimWeight(coord);
    if (rim <= 0.0) return coord + postureOffset(coord);
    float2 halfSize = max(size * 0.5, float2(1.0));
    float2 p = (coord + offset - halfSize) / halfSize;
    float gain = flowingRippleGain(flowingRimGain(p, postureTilt, halfSize), p);
    return refractedPoint(coord, refractionAmount * gain, rim) + postureOffset(coord);
}
"""
        private const val MOTION_SHADER = MOTION_UNIFORMS + MOTION_POINT + """
half4 main(float2 device) {
    return sampleBackdrop(movingPoint(plateCoordinates(device)));
}
"""
        private const val SHADER = "uniform shader content;\n" + UNIFORMS + REFRACTION + """
half4 main(float2 device) {
    float2 coord = plateCoordinates(device);
    return sampleBackdrop(refractedPoint(coord, refractionAmount, rimWeight(coord)));
}
"""
        private const val PANEL_SHADER = "uniform shader content;\n" + UNIFORMS + REFRACTION + SystemUiPanelPalette.SHADER + """
half4 main(float2 device) {
    float2 coord = plateCoordinates(device);
    return panelSample(refractedPoint(coord, refractionAmount, rimWeight(coord)), coord);
}
"""
        private const val PANEL_MOTION_SHADER = MOTION_UNIFORMS + MOTION_POINT + SystemUiPanelPalette.SHADER + """
half4 main(float2 device) {
    float2 coord = plateCoordinates(device);
    return panelSample(movingPoint(coord), coord);
}
"""
    }
}
