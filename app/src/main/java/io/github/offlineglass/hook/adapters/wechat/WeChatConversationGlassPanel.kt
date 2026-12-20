package io.github.offlineglass.hook.adapters.wechat

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.setBottomBarSquircle
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.topbar.TopBarMaterialPolicy
import io.github.offlineglass.hook.topbar.TopBarRole
import io.github.offlineglass.rendering.PanelPointer
import io.github.offlineglass.rendering.GlassButtonPressFeedback

internal class WeChatConversationGlassPanel(
    context: Context,
    private val scene: View,
    initial: GlassConfig,
    heightDp: Float,
    cornerPercent: Float,
    interactive: Boolean = false,
    fadesSurfaceTint: Boolean = false,
    companionShadowEnabled: Boolean = false,
    private val nativeSurfaceColor: Int? = null,
    private val darkHighlightColor: Int? = null,
    refractionDepth: Float = 1f,
    shadowOpacity: Float = 1f,
    private val fixedBlurDp: Float? = null,
) : FrameLayout(context), AdapterOwnedOverlay {
    private var config = initial
    private var tintFraction = if (fadesSurfaceTint) 0f else 1f
    private val sceneResume = WeChatGlassSceneResume()
    private var material = TopBarMaterialPolicy(TopBarRole.ACTION, heightDp, cornerPercent, iconOnly = true, selectedAccent = false)
    private val bounds = Rect()
    private val companionBounds = RectF()
    private val companionOutline = Path()
    private var companionRadius = 0f
    private var companionSmoothing = 0f
    private var companionDark: Boolean? = null
    private val themeColor = TypedValue()
    private var feedback: GlassButtonPressFeedback? = null
    private val state = object : AppNavigationState {
        override val allowsSoftwareBackdropCapture = false
        override fun resolveBackdropScene(host: View): View = scene
        override fun backdropSceneBaseColor(scene: View, fallback: Int): Int = backingColor(scene)
        override fun allowsHostTouch() = false
        override fun retainNavigationWithoutNativeSource(selectedIndex: Int) = true
        override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) = isShown
        override fun pauseBackdropWork(host: View) = !host.isShown || !host.hasWindowFocus()
        override fun surfaceTintFraction() = tintFraction
        override fun panelShadowOpacity() = shadowOpacity
        override fun drawPanelEdgeGlow(canvas: Canvas, path: Path, density: Float) {
            feedback?.drawLight(canvas, path)
        }
    }
    private val adapter = object : TargetAdapter {
        override val key = "wechat-conversation-control"
        override val ownsHostLayout = true
        override val ownsNavigationDrawing = true
        override val managesHostSiblingOrder = true
        override val skipNavigationSnapshot = true
        override val retainsExistingBackdropRenderNode = true
        override val skipBackdropStableDelay = true
        override val allowsSystemBackgroundBlur = false
        override val contentAncestorMaxDepth = 1
        override val darkPanelHighlightColor = darkHighlightColor
        private val hostMatrix = Matrix()
        private val sourcePosition = IntArray(2)
        private val hostPosition = IntArray(2)
        private val localPosition = IntArray(2)
        override fun createNavigationState(context: Context) = state
        override fun glassSurfaceFillColor(dark: Boolean, selectedIndex: Int, defaultColor: Int): Int =
            nativeSurfaceColor ?: defaultColor

        override fun normalizeConfig(config: GlassConfig): GlassConfig {
            val base = material.apply(this@WeChatConversationGlassPanel.config)
            val styled = if (fixedBlurDp != null) base.copy(blurRadius = fixedBlurDp) else base
            return if (fadesSurfaceTint && styled.solidBarEnabled) styled.copy(solidBarEnabled = false) else styled
        }
        override fun liveBackdropTransform(parent: View, host: View, out: Matrix): Boolean {
            out.reset()
            if (parent.rootView !== host.rootView) {
                // A PopupWindow has its own origin. Its animation moves the
                // complete surface after the chat scene has been sampled.
                parent.getLocationOnScreen(sourcePosition)
                host.getLocationOnScreen(hostPosition)
                host.getLocationInWindow(localPosition)
                // Subtract the popup origin and the final local placement. The
                // decor scales the sampled glass and native actions together.
                out.setTranslate((sourcePosition[0] - hostPosition[0] + localPosition[0] - bounds.left).toFloat(),
                    (sourcePosition[1] - hostPosition[1] + localPosition[1] - bounds.top).toFloat())
                return true
            }
            hostMatrix.reset()
            parent.transformMatrixToGlobal(out)
            host.transformMatrixToGlobal(hostMatrix)
            if (!hostMatrix.invert(hostMatrix)) return false
            out.setConcat(hostMatrix, out)
            return true
        }
    }
    private val glass = GlassHostLayout(context, material.apply(config), 1, navigationSource = null,
        sliderEnabled = false, adapterOverride = adapter, managesWindowNavigationInsets = false).apply {
        fixedPanelBlurDp = fixedBlurDp
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (refractionDepth != 1f) setPanelContour(null, null, refractionDepth)
    }
    private val companionShadow = if (companionShadowEnabled) RenderNode("WeChat.AttachmentShadow").apply {
        setClipToBounds(false)
        setHasOverlappingRendering(false)
        setAlpha(0f)
    } else null

    init {
        clipChildren = false
        clipToPadding = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(glass, LayoutParams(0, 0))
        if (interactive) feedback = GlassButtonPressFeedback(glass)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = place()

    override fun dispatchDraw(canvas: Canvas) {
        val shadow = companionShadow
        if (shadow != null && !glass.config.glassmioEnabled && canvas.isHardwareAccelerated) {
            if (!shadow.hasDisplayList() && shadow.alpha > 0f && width > 0 && height > 0) {
                shadow.setPosition(0, 0, width, height)
                val recording = shadow.beginRecording()
                try {
                    glass.drawAdapterAmbientShadow(recording, companionBounds, companionOutline, 1f)
                } finally {
                    shadow.endRecording()
                }
            }
            if (shadow.hasDisplayList()) canvas.drawRenderNode(shadow)
        }
        super.dispatchDraw(canvas)
    }

    fun updateCompanionShadow(rect: RectF?, radius: Float, smoothing: Float, opacity: Float) {
        val shadow = companionShadow ?: return
        if (rect == null || rect.isEmpty || opacity <= 0f) {
            if (shadow.alpha != 0f) shadow.setAlpha(0f)
            return
        }
        val dark = glass.isDarkGlass()
        val shapeChanged = companionBounds != rect || companionRadius != radius || companionSmoothing != smoothing
        if (shapeChanged) {
            companionBounds.set(rect)
            companionRadius = radius
            companionSmoothing = smoothing
            companionOutline.setBottomBarSquircle(companionBounds, radius, smoothing)
        }
        if (shapeChanged || companionDark != dark) {
            companionDark = dark
            shadow.discardDisplayList()
        }
        // The existing display list fades with the native menu. Geometry or
        // theme changes alone need to record the exterior shadow again.
        if (shadow.alpha != opacity) shadow.setAlpha(opacity)
        if (!shadow.hasDisplayList()) invalidate()
    }

    fun contains(x: Float, y: Float, slop: Int = 0): Boolean =
        isShown && !bounds.isEmpty && x >= bounds.left - slop && x < bounds.right + slop &&
            y >= bounds.top - slop && y < bounds.bottom + slop

    fun press(x: Float, y: Float) {
        feedback?.press((x - bounds.left) / bounds.width(), (y - bounds.top) / bounds.height())
    }

    fun releasePress(completeTap: Boolean) = feedback?.release(completeTap)

    fun setPanelContour(contour: Path, pointer: PanelPointer?, refractionDepthScale: Float) {
        glass.setPanelContour(contour, pointer, refractionDepthScale)
    }

    fun setSurfaceTintFraction(fraction: Float) {
        val next = fraction.coerceIn(0f, 1f)
        if (tintFraction == next) return
        tintFraction = next
        glass.invalidate()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) sceneResume.wake(glass) else {
            sceneResume.suspend()
            feedback?.reset()
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) sceneResume.wake(glass) else sceneResume.suspend()
    }

    private var composerShape: WeChatComposerShape? = null
    val composerSeparation get() = composerShape?.separation ?: 0f
    fun updateComposerShape(enabled: Boolean, join: Boolean, radius: Float, continuousInput: Boolean = false,
                            hold: Boolean = false, opening: Float = -1f) {
        if (!enabled && !continuousInput) {
            composerShape?.stop()
            composerShape = null
            glass.setAccessoryShape(null)
            return
        }
        val shape = composerShape ?: WeChatComposerShape(glass).also { composerShape = it }
        shape.update(bounds.width(), bounds.height(), radius, enabled, join, hold, opening)
    }

    override fun onDetachedFromWindow() {
        composerShape?.stop()
        composerShape = null
        glass.setAccessoryShape(null)
        sceneResume.suspend()
        feedback?.reset()
        super.onDetachedFromWindow()
    }

    fun isDarkGlass(): Boolean = glass.isDarkGlass()

    fun update(settings: GlassConfig, x: Int, y: Int, width: Int, height: Int, cornerPercent: Float) {
        val heightDp = height / resources.displayMetrics.density
        if (config != settings || material.heightDp != heightDp || material.cornerRadiusPercent != cornerPercent) {
            config = settings
            material = material.copy(heightDp = heightDp, cornerRadiusPercent = cornerPercent)
            glass.refreshAdapterDerivedConfig()
            companionShadow?.discardDisplayList()
            if (companionShadow?.alpha?.let { it > 0f } == true) invalidate()
        }
        bounds.set(x, y, x + width, y + height)
        place()
        sceneResume.update(glass, source = scene)
    }

    private fun place() {
        if (bounds.isEmpty) return
        if (glass.measuredWidth != bounds.width() || glass.measuredHeight != bounds.height()) glass.measure(
            MeasureSpec.makeMeasureSpec(bounds.width(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(bounds.height(), MeasureSpec.EXACTLY),
        )
        if (glass.left != bounds.left || glass.top != bounds.top || glass.right != bounds.right || glass.bottom != bounds.bottom) {
            glass.layout(bounds.left, bounds.top, bounds.right, bounds.bottom)
            glass.invalidateProjectionCache()
        }
    }

    private fun backingColor(scene: View): Int {
        // The retained message node includes the wallpaper and rows. Its
        // transparent pixels still need the chat window's backing colour
        // before blur/refraction, including the padded area around the lens.
        var current: View? = scene
        while (current != null) {
            val color = (current.background?.current as? ColorDrawable)?.color
            if (color != null && Color.alpha(color) == 255) return color
            current = current.parent as? View
        }
        if (scene.context.theme.resolveAttribute(android.R.attr.colorBackground, themeColor, true) &&
            themeColor.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT &&
            Color.alpha(themeColor.data) == 255) return themeColor.data
        val dark = scene.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return if (dark) 0xFF191919.toInt() else 0xFFEDEDED.toInt()
    }

}
