package io.github.offlineglass.hook.adapters.xhs

import io.github.offlineglass.hook.glasmio.EdgeBlurBackdrop
import io.github.offlineglass.hook.glasmio.GlasmioButton
import io.github.offlineglass.hook.adapters.xhs.glasmio.XhsSelectedIconColor
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.WindowInsets
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.rendering.PostureGlass
import kotlin.math.roundToInt

/** The feed is a disjoint native sibling. Replaying its live RenderNode also includes text. */
internal class XhsNoteTopPlates(private val binding: XhsNoteTopBinding, private val scene: XhsNoteScene) :
    android.widget.FrameLayout(binding.title.context), AdapterOwnedOverlay {
    var feedback: XhsPressFeedback? = null
    private val capsules = lazy(LazyThreadSafetyMode.NONE) { List(4) { XhsNoteCapsule(this, "top-$it") } }
    private val buttons = List(4) { RectF() }
    private val feedLocation = IntArray(2)
    private val ownLocation = IntArray(2)
    private var config = GlassConfig()
    private var sceneColor: Int? = null
    private var source: RenderNode? = null
    private var offsetX = 0f
    private var offsetY = 0f
    private var baseColor = Color.TRANSPARENT
    private var retried = false
    private var postureWanted = false
    private val statusBlur = EdgeBlurBackdrop()
    private val statusTransform = android.graphics.Matrix()
    private var gradient: GradientDrawable? = null
    private var gradientDark: Boolean? = null

    private var glass: XhsNoteButtons? = null
    private val joined = RectF()
    init {
        setWillNotDraw(false)
        clipChildren = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun syncButtons() {
        joined.set(buttons[0])
        joined.union(buttons[1])
        glass?.sync(listOf(
            GlasmioButton(RectF(joined), joinedScale()),
            GlasmioButton(RectF(buttons[2]), feedback?.scale(2) ?: 1f, XhsSelectedIconColor),
            GlasmioButton(RectF(buttons[3]), feedback?.scale(3) ?: 1f),
        ), XhsSceneDamage.dirty(binding.feed))
    }

    private fun joinedScale() = feedback?.let {
        it.scale(if (it.progress(1) > it.progress(0)) 1 else 0)
    } ?: 1f

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        XhsTopTheme.watch(this)
    }

    override fun onDetachedFromWindow() {
        statusBlur.clear()
        XhsTopTheme.unwatch(this)
        super.onDetachedFromWindow()
    }

    fun update(value: GlassConfig) {
        val feed = binding.feed.takeIf { value.topGradientBlurEnabled && it.parent === binding.page && it.isShown }
        if (feed != null) {
            statusTransform.reset()
            binding.page.transformMatrixToGlobal(statusTransform)
            statusTransform.preTranslate(-binding.page.scrollX.toFloat(), -binding.page.scrollY.toFloat())
            if (statusBlur.syncRetained(this, scene.source(feed), statusTransform) || feed.isDirty) invalidate()
        } else if (statusBlur.clear()) invalidate()
        val nativeColor = (binding.page.background as? ColorDrawable)?.color
        if (config != value || sceneColor != nativeColor) {
            config = value
            sceneColor = nativeColor
            invalidate()
        }
        val useGlass = value.glassmioEnabled && value.liquidGlassEnabled && !value.solidBarEnabled
        if (useGlass && glass == null) glass = XhsNoteButtons(this) { canvas ->
            canvas.drawColor(baseColor)
            canvas.translate(offsetX, offsetY)
            source?.takeIf { it.hasDisplayList() }?.let { canvas.drawRenderNode(it) }
        }
        if (!useGlass) { glass?.release(); glass = null }
        val wantsPosture = !useGlass && value.liquidGlassEnabled && !value.solidBarEnabled && value.postureEffectsEnabled && isShown
        if (postureWanted != wantsPosture) {
            postureWanted = wantsPosture
            PostureGlass.track(this, wantsPosture)
        }
    }

    fun place(index: Int, left: Int, top: Int, width: Int, height: Int) {
        val rect = buttons[index]
        val right = (left + width).toFloat()
        val bottom = (top + height).toFloat()
        if (rect.left == left.toFloat() && rect.top == top.toFloat() && rect.right == right && rect.bottom == bottom) return
        rect.set(left.toFloat(), top.toFloat(), right, bottom)
        if (capsules.isInitialized()) capsules.value[index].resetBackdrop()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val feed = binding.feed
        val dark = XhsTopTheme.dark(context, config.themeMode)
        drawStatusGradient(canvas, dark)
        val background = sceneColor?.takeIf { Color.alpha(it) == 255 }
            ?: if (dark) Color.rgb(25, 25, 31) else Color.WHITE
        val nativeNode = if (!config.solidBarEnabled && canvas.isHardwareAccelerated &&
            feed.parent === binding.page && feed.isShown) scene.source(feed)
            else null
        if (nativeNode == null && !retried && !config.solidBarEnabled && canvas.isHardwareAccelerated) {
            retried = true
            postInvalidateOnAnimation()
        } else if (nativeNode != null) retried = false
        feed.getLocationInWindow(feedLocation)
        getLocationInWindow(ownLocation)
        val x = feedLocation[0] - ownLocation[0] - feed.x
        val y = feedLocation[1] - ownLocation[1] - feed.y
        if (source !== nativeNode || offsetX != x || offsetY != y || baseColor != background) {
            if (capsules.isInitialized()) capsules.value.forEach { it.resetBackdrop() }
            source = nativeNode
            offsetX = x
            offsetY = y
            baseColor = background
            glass?.refreshScene()
        }
        glass?.let { it.drawMaterial(canvas); return }
        val alpha = if (config.solidBarEnabled) 255 else (config.lightAlpha * 255).toInt()
        val tint = (background and 0x00ffffff) or (alpha shl 24)
        buttons.forEachIndexed { index, original ->
            if (index == 1) return@forEachIndexed
            val rect = if (index == 0) joined else original
            if (rect.isEmpty) return@forEachIndexed
            val follow = index == 2
            val save = canvas.save()
            val scale = if (index == 0) joinedScale() else feedback?.scale(index) ?: 1f
            canvas.scale(scale, scale, rect.centerX(), rect.centerY())
            capsules.value[index].draw(canvas, rect, config, dark,
                if (follow) 0x33FF2442 else tint, background,
                shadowColor = if (follow) 0x4DFF2442 else XhsNoteCapsule.DEFAULT_SHADOW,
                highlightStrength = if (follow) 0.6f else 1f, reuseBackdrop = true,
                recordBackdrop = { recording ->
                    if (nativeNode != null) {
                        recording.translate(x, y)
                        recording.drawRenderNode(nativeNode)
                    }
                }, drawPress = { feedback?.drawLight(it, rect, if (index == 0 && (feedback?.progress(1) ?: 0f) > 0f) 1 else index) })
            canvas.restoreToCount(save)
        }
    }

    private fun drawStatusGradient(canvas: Canvas, dark: Boolean) {
        val statusHeight = rootWindowInsets?.getInsets(
            WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())?.top ?: binding.status.height
        if (statusHeight <= 0) return
        if (gradientDark != dark) {
            gradient = XhsTopTheme.statusGradient(dark)
            gradientDark = dark
        }
        val fade = (6 * resources.displayMetrics.density).roundToInt()
        gradient?.let {
            it.setBounds(0, 0, width, minOf(height, statusHeight + fade))
            if (!config.topGradientBlurEnabled || !statusBlur.draw(canvas, this, it.bounds)) it.draw(canvas)
        }
    }

    fun pause() {
        if (!postureWanted) return
        postureWanted = false
        PostureGlass.track(this, false)
    }

    fun release() {
        pause()
        glass?.release(); glass = null
        if (capsules.isInitialized()) capsules.value.forEach { it.release() }
        source = null
    }
}
