package io.github.offlineglass.hook.adapters.x

import io.github.offlineglass.rendering.setFloatUniformExact

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.glasmio.GlasmioControls
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import java.lang.ref.WeakReference

/**
 * X 自绘发布键：右下角悬浮于液态玻璃底栏上方。
 *
 * 与底栏共用材质配置，独立采样背后的 ComposeView。点击和图标由 X 保持所有权。
 *
 * 交互：点击回调由 [XBottomBarHooks] 按参数结构识别并保存的原生发推
 * Function0 原样触发，Decompose 导航/analytics 与原生完全一致。
 *
 * 页面显隐由 XAdapter 管理；信息流滚动由同一收拢进度控制尺寸与位置，
 * 不缩放已完成的玻璃采样，不改变原生点击动作。
 */
internal class XFloatingFab(
    context: Context,
    /** 采样源：X 的全屏 ComposeView（FAB 与其平级，采样不含 FAB 自身）。 */
    behind: View,
) : View(context) {

    companion object {
        const val SIZE_DP = 56f
        /** 与玻璃条之间的竖直间距。 */
        const val GAP_DP = 24f
        /** 半透明 X 主题蓝底色（35% alpha：液态玻璃以透为主，蓝只做色相）。 */
        const val BLUE_ALPHA = 0x59

        /** View.mRenderNode：Android 正常遍历记录的 display list 持有者。 */
        private val renderNodeField by lazy(LazyThreadSafetyMode.NONE) {
            runCatching {
                View::class.java.getDeclaredField("mRenderNode")
                    .apply { isAccessible = true }
            }.getOrNull()
        }
    }

    private val density = resources.displayMetrics.density
    /** backdrop 采样外扩边距：折射位移的采样落点仍落在录制的区域内。 */
    private val backdropPad = 12f * density
    private val sourceLocation = IntArray(2)
    private val actionLocation = IntArray(2)
    private var behindRef = WeakReference(behind)
    private val backdrop = RenderNode("XFloatingFabBackdrop")
    private val glasmio = GlasmioControls()
    private var sceneRevision = 0L
    private var recordedScale = 0f
    private var dark = false
    private var recordedSource: RenderNode? = null
    private var recordedX = 0
    private var recordedY = 0

    fun setBackdropSource(source: View) {
        if (behindRef.get() === source) return
        behindRef = WeakReference(source)
        recordedSource = null
        backdrop.discardDisplayList()
        invalidate()
    }
    /** 液态透镜 shader（宿主 ROUNDED_RECT_REFRACTION_SHADER 同源圆形配置）。 */
    private var lensShader: RuntimeShader? = null
    private var lensEffectApplied = false
    /** 当前生效的模块配置（设置页滑块）；变化时重建模糊/透镜效果。 */
    private var liveConfig: GlassConfig? = null
    private var collapseHost = WeakReference<View>(null)
    private var collapseProgress = 0f
    private var expandedPanelWidth = 0
    private var currentPanelHeight = 0

    internal fun setCollapseGeometry(host: View, progress: Float, fullWidth: Int, panelHeight: Int) {
        if (collapseHost.get() !== host) collapseHost = WeakReference(host)
        collapseProgress = progress
        expandedPanelWidth = fullWidth
        currentPanelHeight = panelHeight
        alignAboveGlassBar()
    }
    private val circlePath = Path()
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassEdge = io.github.offlineglass.rendering.NativeGlassEdge()
    private val edgeContour = android.graphics.Path()
    private val plusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val plusArmDp = 9.5f
    private val plusStrokeDp = 3.2f

    @Volatile private var pressed = false

    /** 点击回调；创建时由 [XAdapter] 注入原生偷取的发推回调。 */
    @Volatile internal var onClickAction: (() -> Unit)? = null

    init {
        // 可点击控件必须声明 clickable：既修正无障碍语义（不声明时
        // a11y 树不收录本键，也挡住系统对装饰 View 的触摸忽略），
        // 也让 uiautomator 可观测。
        isClickable = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // 宿主扫描器 install 成功后停止轮询，findNavigation 内的每轮
        // 锚定不再执行；host 又在本键之后落位（onLayout 因位置未变
        // 不重入）。借 preDraw 在 host 完成首次布局的当帧锚定一次，
        // 成功后自移除，无轮询。
        viewTreeObserver.addOnPreDrawListener(anchorOnPreDraw)
    }

    override fun onDetachedFromWindow() {
        runCatching { viewTreeObserver.removeOnPreDrawListener(anchorOnPreDraw) }
        glasmio.release()
        recordedSource = null
        backdrop.discardDisplayList()
        collapseHost.clear()
        super.onDetachedFromWindow()
    }

    private val anchorOnPreDraw = object : android.view.ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            alignAboveGlassBar()
            val content = parent as? android.view.ViewGroup
            var anchored = false
            if (content != null) {
                for (i in 0 until content.childCount) {
                    val child = content.getChildAt(i)
                    if (child !== this@XFloatingFab &&
                        child is io.github.offlineglass.hook.GlassHostLayout &&
                        child.bottom > 0 && child.right > 0
                    ) {
                        anchored = true
                        break
                    }
                }
            }
            if (anchored) runCatching { viewTreeObserver.removeOnPreDrawListener(this) }
            return true
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val r = w / 2f
        circlePath.reset()
        circlePath.addCircle(r, r, r, Path.Direction.CW)
        // shader uniform 含 size：尺寸变化后效果必须重建。
        lensEffectApplied = false
    }

    /** Host pre-draw already observes config changes, including when the FAB is hidden. */
    internal fun syncMaterial(host: GlassHostLayout, source: View) {
        if (source !== behindRef.get() || host.parent !== parent) return
        val config = host.config
        val nextDark = host.isDarkGlass()
        if (liveConfig !== config || dark != nextDark) {
            liveConfig = config
            dark = nextDark
            lensEffectApplied = false
            // Glasmio consumes the unfiltered source, even on a live renderer change.
            if (config.useGlasmioFab) backdrop.setRenderEffect(null) else glasmio.release()
            XAdapter.onConfigRefreshed(config)
            invalidate()
        }
        if (config.useGlasmioFab && isShown && alpha > 0f &&
            (source.isDirty || (source as? android.view.ViewGroup)?.getChildAt(0)?.isDirty == true)) {
            sceneRevision++
            invalidate()
        }
    }

    private val GlassConfig.useGlasmioFab: Boolean
        get() = glassmioEnabled && liquidGlassEnabled && !solidBarEnabled

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        alignAboveGlassBar()
    }

    /**
     * 宿主玻璃条在本键之后创建（findNavigation 先于 GlassInstaller 的
     * host 装载），host addView 会触发 content 重新布局——本键借 onLayout
     * 自锚定，无需依赖外部扫描时机：
     *  - 底边距 = 玻璃条顶 + 间距（严格高于底栏上边界，不被遮挡）；
     *  - 右边距 = 玻璃条右边到屏幕的留白（与底栏相同）；
     *  - XAdapter 统一维护底栏和发布键的相对层级。
     * host 尚未完成 layout（bottom/right 为 0）时视为不存在，跳过锚定
     * ——否则会把本键推到屏幕外。全部幂等。
     */
    internal fun alignAboveGlassBar() {
        val content = parent as? android.view.ViewGroup ?: return
        var host: View? = collapseHost.get()?.takeIf { it.parent === content }
        if (host == null) for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            if (child !== this && child is io.github.offlineglass.hook.GlassHostLayout &&
                child.bottom > 0 && child.right > 0
            ) {
                host = child
                break
            }
        }
        if (host == null) return
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        // 视觉药丸 = host 全 bounds（宿主 outerRect=(0,0,w,h)）。锚定
        // 目标是药丸顶边：host.top（v10 曾误用 host.bottom 把本键拉进
        // 玻璃条区域）。底边距 = 药丸顶 + 间距；右边距与药丸一致。
        val p = collapseProgress
        val fullWidth = expandedPanelWidth.takeIf { it > 0 } ?: host.width
        // The right edge remains at the expanded bar edge, never follows its shrinking right edge.
        val targetEnd = (content.width - fullWidth) / 2
        val panelHeight = currentPanelHeight.takeIf { it > 0 } ?: host.height
        val panelLp = host.layoutParams as? FrameLayout.LayoutParams
        val panelBottom = panelLp?.bottomMargin ?: (content.height - host.bottom)
        val targetBottom = panelBottom + ((panelHeight + GAP_DP * density) * (1f-p)).toInt()
        val extent = io.github.offlineglass.hook.navigation.EdgeNavigationCollapse.springExtent(SIZE_DP * density,
            minOf(SIZE_DP * density, maxOf(48f * density, SIZE_DP * density * 0.84f)), p).toInt()
        val size = (SIZE_DP * density).toInt().coerceAtLeast(1)
        val fixedBottom = panelBottom
        pivotX = size.toFloat()
        pivotY = size.toFloat()
        // Property transforms alone do not re-record this View's display list.
        val scale = extent.toFloat() / size
        if (scaleX != scale || translationY != (fixedBottom - targetBottom).toFloat()) invalidate()
        scaleX = scale
        scaleY = scaleX
        translationY = (fixedBottom - targetBottom).toFloat()
        if (lp.bottomMargin != fixedBottom || lp.rightMargin != targetEnd || lp.width != size || lp.height != size) {
            lp.width = size; lp.height = size
            lp.bottomMargin = fixedBottom
            // FrameLayout 测量直接读 rightMargin 字段；marginEnd 只在
            // layoutDirection resolve 时才拷贝过去——直接改 marginEnd
            // 不生效。两个字段必须同设。
            lp.rightMargin = targetEnd
            lp.marginEnd = targetEnd
            layoutParams = lp
        }
    }

    override fun draw(canvas: Canvas) {
        val actionLabel = if (XBottomBarHooks.selectedIndex == 4) "新建聊天" else "发布"
        if (contentDescription != actionLabel) contentDescription = actionLabel
        super.draw(canvas)
        val r = width / 2f
        if (r <= 0f) return
        val cx = r
        val cy = r
        val cfg = liveConfig
        val useGlasmio = cfg?.useGlasmioFab == true
        val ready = cfg?.solidBarEnabled != true && canvas.isHardwareAccelerated && recordBackdrop()
        if (cfg != null && useGlasmio) {
            val drawn = glasmio.draw(this, canvas, cfg, dark, backdrop.takeIf { ready },
                -backdropPad, -backdropPad, width, height,
                tint = XAdapter.ACCENT_COLOR, signature = sceneRevision)
            if (!drawn || pressed) {
                tintPaint.color = if (drawn) 0x24FFFFFF else
                    (BLUE_ALPHA shl 24) or (XAdapter.ACCENT_COLOR and 0xFFFFFF)
                canvas.drawCircle(cx, cy, r, tintPaint)
            }
        } else {
            if (ready) drawLegacyBackdrop(canvas)
            drawLegacyFace(canvas, cx, cy, r, cfg)
        }
        drawAction(canvas, cx, cy)
    }

    private fun drawLegacyFace(canvas: Canvas, cx: Float, cy: Float, r: Float, edgeConfig: GlassConfig?) {
        val solid = edgeConfig?.solidBarEnabled == true
        val liquid = edgeConfig?.liquidGlassEnabled == true && !solid

        // 2) 半透明 X 主题蓝底（径向渐变增强液态感：上亮下暗）。
        val base = (BLUE_ALPHA shl 24) or (XAdapter.ACCENT_COLOR and 0xFFFFFF)
        val lifted = ((BLUE_ALPHA + 0x18).coerceAtMost(0xFF) shl 24) or (XAdapter.ACCENT_COLOR and 0xFFFFFF)
        tintPaint.color = XAdapter.ACCENT_COLOR or 0xff000000.toInt()
        tintPaint.shader = if (solid) null else RadialGradient(
            cx, cy - r * 0.45f, r * 1.9f,
            intArrayOf(lifted, base),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, r, tintPaint)

        // 3) 顶部内侧高光（液态玻璃光带）。
        if (liquid) {
            val highlightAlpha = if (pressed) 0x42 else 0x2C
            tintPaint.shader = RadialGradient(
            cx, cy - r * 0.55f, r * 1.15f,
            intArrayOf((highlightAlpha shl 24) or 0xFFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
            canvas.drawCircle(cx, cy, r, tintPaint)
        }
        tintPaint.shader = null

        if (edgeConfig?.liquidGlassEnabled == true && !edgeConfig.solidBarEnabled) {
            if (edgeConfig.outlineEnabled) {
                edgeContour.rewind()
                edgeContour.addCircle(cx, cy, r, android.graphics.Path.Direction.CW)
                glassEdge.draw(canvas, edgeContour, density, edgeConfig.systemDark, (if (pressed) .50f else .36f) * 2f * edgeConfig.darkBarHighlightStrength)
            }
        } else if (edgeConfig?.outlineEnabled == true) {
            rimPaint.color = (0x38 shl 24) or 0xFFFFFF
            rimPaint.style = Paint.Style.STROKE
            rimPaint.strokeWidth = Math.max(1f, density)
            canvas.drawCircle(cx, cy, r - rimPaint.strokeWidth / 2f, rimPaint)
        }

    }

    private fun drawAction(canvas: Canvas, cx: Float, cy: Float) {
        // Same glass component, separate native actions: envelope in Chat, plus elsewhere.
        plusPaint.color = Color.WHITE
        val iconScale = width / (SIZE_DP * density)
        plusPaint.strokeWidth = plusStrokeDp * density * iconScale
        val arm = plusArmDp * density * iconScale
        if (XBottomBarHooks.selectedIndex == 4) {
            val halfH = arm * 0.72f
            canvas.drawRoundRect(cx - arm, cy - halfH, cx + arm, cy + halfH,
                2f * density, 2f * density, plusPaint)
            canvas.drawLine(cx - arm, cy - halfH, cx, cy + halfH * 0.15f, plusPaint)
            canvas.drawLine(cx, cy + halfH * 0.15f, cx + arm, cy - halfH, plusPaint)
        } else {
            canvas.drawLine(cx - arm, cy, cx + arm, cy, plusPaint)
            canvas.drawLine(cx, cy - arm, cx, cy + arm, plusPaint)
        }
    }

    /** Map window pixels into the scaled button's local coordinates exactly once. */
    private fun recordBackdrop(): Boolean {
        val source = behindRef.get()?.takeIf { it.parent === parent && it.isAttachedToWindow } ?: return false
        val node = runCatching { renderNodeField?.get(source) as? RenderNode }.getOrNull() ?: return false
        if (!node.hasDisplayList() || scaleX <= 0f) return false
        source.getLocationInWindow(sourceLocation)
        getLocationInWindow(actionLocation)
        val x = sourceLocation[0] - actionLocation[0] - node.left
        val y = sourceLocation[1] - actionLocation[1] - node.top
        val pad = backdropPad
        val w = width + pad.toInt() * 2
        val h = height + pad.toInt() * 2
        if (backdrop.hasDisplayList() && recordedSource === node && recordedScale == scaleX &&
            recordedX == x && recordedY == y && backdrop.width == w && backdrop.height == h) return true
        backdrop.setPosition(0, 0, w, h)
        val recording = backdrop.beginRecording()
        try {
            recording.translate(pad, pad)
            recording.scale(1f / scaleX, 1f / scaleY)
            recording.translate(x.toFloat(), y.toFloat())
            recording.drawRenderNode(node)
        } finally {
            backdrop.endRecording()
        }
        recordedSource = node
        recordedScale = scaleX
        recordedX = x
        recordedY = y
        sceneRevision++
        return true
    }

    private fun drawLegacyBackdrop(canvas: Canvas) {
        if (!lensEffectApplied) {
            val cfg = liveConfig
            val radius = (cfg?.blurRadius ?: 0f) * density
            val lens = if (cfg?.liquidGlassEnabled == true) runCatching {
                buildLiquidGlassEffect(width, height, backdropPad, radius)
            }.getOrNull() else null
            backdrop.setRenderEffect(lens ?: if (radius > 0f)
                RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP) else null)
            lensEffectApplied = true
        }
        val save = canvas.save()
        canvas.clipPath(circlePath)
        canvas.translate(-backdropPad, -backdropPad)
        canvas.drawRenderNode(backdrop)
        canvas.restoreToCount(save)
    }

    /**
     * blur -> 液态透镜 链式效果（与宿主 action glass 相同次序）。
     * 透镜 uniform 全套对齐宿主圆形配置：无 flow/tilt/posture。
     */
    private fun buildLiquidGlassEffect(
        w: Int, h: Int, pad: Float, blurRadiusPx: Float,
    ): RenderEffect? {
        val lens = lensShader ?: runCatching {
            RuntimeShader(io.github.offlineglass.hook.GlassHostLayout.ROUNDED_RECT_REFRACTION_SHADER)
        }.getOrNull()?.also { lensShader = it } ?: return null
        val r = minOf(w, h) / 2f
        lens.setFloatUniform("size", w.toFloat(), h.toFloat())
        lens.setFloatUniform("detachedGeometry", 0f, 0f, 0f)
        lens.setFloatUniform("offset", -pad, -pad)
        lens.setFloatUniform("cornerRadii", r, r, r, r)
        lens.setFloatUniform("safeSampleBounds",
            pad + 0.5f, pad + 0.5f, pad + w - 0.5f, pad + h - 0.5f)
        // 宿主 setOuterLensUniforms 默认 24dp；小圆上加大位移让折射可感知。
        lens.setFloatUniform("refractionHeight", 24f * density)
        lens.setFloatUniform("refractionAmount", -30f * density * (liveConfig?.refractionScale ?: 1f))
        lens.setFloatUniform("depthEffect", 0f)
        lens.setFloatUniform("tiltBias", 0f, 0f)
        lens.setFloatUniformExact("flowingLiquidEnabled", 0f)
        lens.setFloatUniform("fullSurfaceWeight", 0f)
        lens.setFloatUniformExact("unifiedDropletPilot", 0f)
        lens.setFloatUniformExact("directionalRimPilot", 0f)
        lens.setFloatUniformExact("monotoneFlowPilot", 0f)
        lens.setFloatUniform("flowRipple", 0f, 0f, 1f, 0f)
        lens.setFloatUniform("flowRebound", 0f, 0f)
        lens.setFloatUniformExact("flowMotionEnabled", 0f)
        io.github.offlineglass.rendering.PostureGlass.sync(lens, this, false)
        val lensEffect = RenderEffect.createRuntimeShaderEffect(lens, "content")
        // 模糊半径来自设置页滑块（radius=0 时为 identity，与宿主同款用法）。
        val blurEffect = RenderEffect.createBlurEffect(
            blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP,
        )
        // createChainEffect(outer, inner)：inner 先应用——模糊先行，
        // 透镜在模糊结果上折射（与宿主 action glass 相同）。
        return RenderEffect.createChainEffect(lensEffect, blurEffect)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (XAdapter.isDrawerOpen) {
            if (pressed) { pressed = false; invalidate() }
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val wasPressed = pressed
                pressed = false
                invalidate()
                if (wasPressed && isInsideCircle(event)) {
                    onClickAction?.invoke()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun isInsideCircle(event: MotionEvent): Boolean {
        val r = width / 2f
        val dx = event.x - r
        val dy = event.y - r
        return dx * dx + dy * dy <= r * r
    }

    /** 初始布局参数；host 落位后由 [alignAboveGlassBar] 自锚定精确对齐。 */
    internal fun desiredLayoutParams(): FrameLayout.LayoutParams {
        val size = (SIZE_DP * density).toInt()
        return FrameLayout.LayoutParams(size, size).apply {
            gravity = android.view.Gravity.BOTTOM or android.view.Gravity.END
            bottomMargin = ((XAdapter.TAB_ROW_DP + GAP_DP) * density).toInt()
            rightMargin = (14f * density).toInt()
            marginEnd = rightMargin
        }
    }
}

