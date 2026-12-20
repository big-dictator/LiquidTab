package io.github.offlineglass.hook.adapters.wechat

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.setBottomBarSquircle
import java.util.WeakHashMap
import kotlin.math.abs

/** Fit the native attachment grid and its page indicator inside one floating card. */
internal class WeChatChatAttachmentCard(private val host: ViewGroup, private val menu: ViewGroup) {
    private var body: LinearLayout? = null
    private var nativeParams: LinearLayout.LayoutParams? = null
    private var appliedParams: LinearLayout.LayoutParams? = null
    private var nativeWillNotDraw: Boolean? = null
    private var clipRadius = 0f
    private var clipSmoothing = 0f
    private val hostBounds = Rect()
    private val tileBounds = Rect()
    private val hostLocation = IntArray(2)
    private val cardBounds = RectF()
    private val clip = Path()
    val shadowBounds = RectF()
    var shadowOpacity = 0f
        private set
    private var compact: CompactSize? = null
    private var dotPadding: DotPadding? = null
    private var prepareUntil = 0L
    private var surface: WeChatConversationGlassPanel? = null
    private var surfaceColor: Int? = null
    private var maskedBody: View? = null
    private var sourceSettings: GlassConfig? = null
    private var menuSettings: GlassConfig? = null

    val bound: Boolean get() = menu.parent === host
    val visible: Boolean get() = bound && menu.visibility == View.VISIBLE && host.visibility == View.VISIBLE

    private data class CompactSize(
        val width: Int,
        val availableHeight: Int,
        val layoutHeight: Int,
        val cardHeight: Int,
        val inset: Int,
        val hasDots: Boolean,
    )

    fun update(
        footer: ViewGroup, inputBottom: Int, width: Int, gap: Int,
        screenBottom: Int, footerShift: Int, radius: Float, smoothing: Float,
    ): Int {
        if (!visible || width > menu.width ||
            (0 until host.childCount).any {
                val sibling = host.getChildAt(it)
                sibling !== menu && sibling is ViewGroup && sibling.isShown && sibling.height > 0
            }
        ) {
            hide()
            return 0
        }
        val content = body?.takeIf { it.parent?.parent === menu } ?: run {
            clear()
            findBody()?.also { body = it } ?: return 0
        }
        val current = content.layoutParams as? LinearLayout.LayoutParams ?: return 0
        if (current !== appliedParams) nativeParams = current
        val original = nativeParams ?: return 0
        val shell = content.parent as LinearLayout
        hostBounds.set(0, 0, host.width, host.height)
        footer.offsetDescendantRectToMyCoords(host, hostBounds)
        val nativeTop = menu.top + shell.top + shell.paddingTop + original.topMargin
        val top = maxOf(nativeTop, inputBottom + gap - hostBounds.top)
        val topInset = top - nativeTop
        // AppPanel gives this body an explicit height based on the current IME
        // size. Keep that outer reservation and take both gaps out of the body.
        host.getLocationOnScreen(hostLocation)
        val nativeBottom = nativeTop + original.height - gap
        val screenEdge = screenBottom - gap - hostLocation[1] + footerShift
        // Correct physical-pixel rounding without resizing during native IME motion.
        val screenCorrection = (screenEdge - nativeBottom).takeIf { abs(it) <= 2 } ?: 0
        val availableHeight = nativeBottom - top
        if (availableHeight <= 0) {
            clear()
            return 0
        }
        val dots = content.getChildAt(1) as ViewGroup
        val hasDots = dots.visibility == View.VISIBLE && dots.childCount > 0
        val previous = compact?.takeIf {
            it.width == width && it.availableHeight == availableHeight && it.hasDots == hasDots
        }
        if (previous == null && dotPadding != null) {
            dotPadding?.restore()
            dotPadding = null
        }
        val now = SystemClock.uptimeMillis()
        if (prepareUntil == 0L) prepareUntil = now + 100L
        val topMargin = original.topMargin + topInset
        fun laidOut(height: Int): Boolean = content.width == width && content.height == height &&
            content.top == shell.paddingTop + topMargin
        val fit = previous ?: if (laidOut(availableHeight)) {
            measureContent(content, width, availableHeight, hasDots)
                ?: if (now >= prepareUntil) {
                    CompactSize(width, availableHeight, availableHeight, availableHeight, 0, hasDots)
                } else null
        } else null
        compact = fit
        if (fit != null && fit.inset > 0 && fit.hasDots) {
            val padding = dotPadding ?: DotPadding(dots).also { dotPadding = it }
            padding.apply(fit.inset)
        }
        val height = fit?.layoutHeight ?: availableHeight
        val cardHeight = fit?.cardHeight ?: availableHeight
        val shift = availableHeight - cardHeight + screenCorrection
        val resize = appliedParams !== current || current.width != width || current.height != height ||
            current.topMargin != topMargin
        if (resize) {
            val fitted = LinearLayout.LayoutParams(original).apply {
                this.width = width
                this.height = height
                this.topMargin = topMargin
                gravity = (original.gravity.coerceAtLeast(0) and Gravity.VERTICAL_GRAVITY_MASK) or
                    Gravity.CENTER_HORIZONTAL
            }
            appliedParams = fitted
            content.layoutParams = fitted
        }
        if (fit == null || resize || !laidOut(height)) {
            // Before the native pager has measured the final body, a tall or
            // full-width intermediate card would be visible during its fade.
            shadowOpacity = 0f
            selectClip(emptyClip)
            if (!resize) host.postInvalidateOnAnimation()
            return shift
        }
        val left = menu.left + (menu.width - width) / 2
        shadowBounds.set(
            (hostBounds.left + left).toFloat(), (hostBounds.top + top).toFloat(),
            (hostBounds.left + left + width).toFloat(), (hostBounds.top + top + cardHeight).toFloat(),
        )
        shadowOpacity = menu.alpha * host.alpha
        if (cardBounds.left == left.toFloat() && cardBounds.top == top.toFloat() &&
            cardBounds.width() == width.toFloat() && cardBounds.height() == cardHeight.toFloat() &&
            clipRadius == radius && clipSmoothing == smoothing && drawnClips[host] === clip
        ) return shift
        cardBounds.set(left.toFloat(), top.toFloat(), (left + width).toFloat(), (top + cardHeight).toFloat())
        clip.setBottomBarSquircle(cardBounds, radius, smoothing)
        clipRadius = radius
        clipSmoothing = smoothing
        selectClip(clip)
        host.invalidate()
        return shift
    }

    fun updateGlass(footer: FrameLayout, scene: View, settings: GlassConfig, radius: Float): Boolean {
        val content = body
        if (content == null || shadowOpacity <= 0f || shadowBounds.isEmpty) {
            hideGlass()
            return false
        }
        val color = (WeChatChatComposerGlass.nativeBackground(content)?.current as? ColorDrawable)?.color
        if (color == null || Color.alpha(color) == 0) {
            hideGlass()
            return false
        }
        if (settings !== sourceSettings) {
            sourceSettings = settings
            menuSettings = WeChatMenuMaterial.apply(settings, tintOpacity = settings.lightAlpha)
        }
        val style = checkNotNull(menuSettings)
        val width = shadowBounds.width().toInt()
        val height = shadowBounds.height().toInt()
        val corners = (100f * radius / minOf(width, height)).coerceIn(0f, 50f)
        if (surfaceColor != color || surface == null) {
            surface?.let(footer::removeView)
            surfaceColor = color
            surface = WeChatConversationGlassPanel(footer.context, scene, style,
                height / footer.resources.displayMetrics.density, corners, nativeSurfaceColor = color,
                fixedBlurDp = WeChatMenuMaterial.BLUR_DP, darkHighlightColor = WeChatMenuMaterial.DARK_HIGHLIGHT,
                refractionDepth = WeChatMenuMaterial.REFRACTION_DEPTH).also {
                footer.addView(it, 0, FrameLayout.LayoutParams(-1, -1))
            }
        }
        if (maskedBody !== content) {
            maskedBody?.let(WeChatChatComposerGlass::restoreBackground)
            WeChatChatComposerGlass.maskBackground(content)
            WeChatChatComposerGlass.maskBackground(menu)
            WeChatChatComposerGlass.maskBackground(host)
            maskedBody = content
        }
        val glass = checkNotNull(surface)
        glass.visibility = View.VISIBLE
        glass.alpha = shadowOpacity
        glass.update(style, shadowBounds.left.toInt(), shadowBounds.top.toInt(), width, height, corners)
        glass.updateComposerShape(style.glassmioEnabled, true, radius)
        return true
    }

    private fun hideGlass() {
        surface?.visibility = View.INVISIBLE
        maskedBody?.let {
            WeChatChatComposerGlass.restoreBackground(it)
            WeChatChatComposerGlass.restoreBackground(menu)
            WeChatChatComposerGlass.restoreBackground(host)
            maskedBody = null
        }
    }

    private fun selectClip(outline: Path) {
        if (nativeWillNotDraw == null) {
            nativeWillNotDraw = host.willNotDraw()
            if (nativeWillNotDraw == true) host.setWillNotDraw(false)
        }
        if (drawnClips[host] !== outline) {
            drawnClips[host] = outline
            host.invalidate()
        }
    }

    fun hide() {
        hideGlass()
        shadowBounds.setEmpty()
        shadowOpacity = 0f
        prepareUntil = 0L
        if (drawnClips.remove(host) != null) host.invalidate()
    }

    fun clear() {
        hide()
        surface?.let { (it.parent as? ViewGroup)?.removeView(it) }
        surface = null
        dotPadding?.restore()
        dotPadding = null
        compact = null
        nativeWillNotDraw?.let { host.setWillNotDraw(it) }
        nativeWillNotDraw = null
        val content = body
        val native = nativeParams
        if (content != null && native != null && content.layoutParams === appliedParams) {
            content.layoutParams = native
        }
        appliedParams = null
        nativeParams = null
        body = null
    }

    private fun measureContent(content: LinearLayout, width: Int, height: Int, hasDots: Boolean): CompactSize? {
        if (content.width != width || content.height != height || content.isLayoutRequested) return null
        val pager = content.getChildAt(0) as ViewGroup
        val grid = pager.getChildAt(0) as? GridView ?: return null
        if (grid.width != width || grid.firstVisiblePosition != 0 || grid.numColumns <= 0) return null
        val icon = tileColumn(grid.getChildAt(0))?.getChildAt(0) as? ViewGroup ?: return null
        if (icon.getChildAt(0) !is ImageView || icon.width <= 0) return null
        tileBounds.set(0, 0, icon.width, icon.height)
        grid.offsetDescendantRectToMyCoords(icon, tileBounds)
        val inset = tileBounds.left
        val removeFromTop = tileBounds.top - inset
        if (inset <= 0 || removeFromTop <= 0 || removeFromTop > grid.paddingTop) return null
        val rows = (grid.childCount + grid.numColumns - 1) / grid.numColumns
        // AppPanel allocates its spare grid height across rows + 1 gaps. Keep
        // its adaptive row spacing while reducing the spare height.
        val gridHeight = grid.height - removeFromTop * (rows + 1)
        if (gridHeight <= 0) return null
        val dots = content.getChildAt(1)
        if (hasDots) {
            val compactHeight = gridHeight + dots.height - dots.paddingBottom + inset
            if (compactHeight !in 1..height) return null
            return CompactSize(width, height, compactHeight, compactHeight, inset, true)
        }
        val last = tileColumn(grid.getChildAt(grid.childCount - 1))?.getChildAt(1) ?: return null
        tileBounds.set(0, 0, last.width, last.height)
        grid.offsetDescendantRectToMyCoords(last, tileBounds)
        val nextSpacing = (grid.paddingTop - removeFromTop) / 2
        val lastBottom = tileBounds.bottom - removeFromTop - (rows - 1) * (grid.verticalSpacing - nextSpacing)
        val cardHeight = minOf(gridHeight, lastBottom + inset)
        if (cardHeight !in 1..height) return null
        return CompactSize(width, height, gridHeight, cardHeight, inset, false)
    }

    private fun tileColumn(cell: View?): LinearLayout? {
        val frame = (cell as? ViewGroup)?.getChildAt(0) as? ViewGroup ?: return null
        return frame.getChildAt(0) as? LinearLayout
    }

    private class DotPadding(private val view: View) {
        private val original = view.paddingBottom
        private var applied = original

        fun apply(bottom: Int) {
            if (view.paddingBottom != bottom) {
                view.setPaddingRelative(view.paddingStart, view.paddingTop, view.paddingEnd, bottom)
            }
            applied = bottom
        }

        fun restore() {
            if (view.paddingBottom == applied && applied != original) {
                view.setPaddingRelative(view.paddingStart, view.paddingTop, view.paddingEnd, original)
            }
        }
    }

    // The native flipper builds its grid adapters on first measure. Measure
    // only the hidden pager, never show the bottom panel or resize the IME.
    fun listPager(): ViewGroup? {
        val content = findBody() ?: return null
        val pager = content.getChildAt(0) as? ViewGroup ?: return null
        if (pager.childCount == 0) {
            val width = host.rootView.width
            val height = content.layoutParams.height
            if (width <= 0 || height <= 0) return null
            pager.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        }
        return pager.takeIf { it.childCount in 1..12 }
    }

    private fun findBody(): LinearLayout? {
        if (menu.childCount != 1) return null
        val shell = menu.getChildAt(0) as? LinearLayout ?: return null
        if (shell.orientation != LinearLayout.VERTICAL || shell.childCount != 1) return null
        val candidate = shell.getChildAt(0) as? LinearLayout ?: return null
        if (candidate.orientation != LinearLayout.VERTICAL || candidate.childCount != 2 ||
            candidate.getChildAt(0).javaClass.name != "com.tencent.mm.ui.base.MMFlipper" ||
            candidate.getChildAt(1).javaClass.name != "com.tencent.mm.ui.base.MMDotView"
        ) return null
        return candidate
    }

    companion object {
        private val drawnClips = WeakHashMap<View, Path>()
        private val emptyClip = Path()

        fun bind(host: View, view: View?): WeChatChatAttachmentCard? {
            val container = host as? ViewGroup ?: return null
            val menu = view as? ViewGroup ?: return null
            if (menu.parent !== container) return null
            return WeChatChatAttachmentCard(container, menu)
        }

        fun install(loader: ClassLoader) {
            val type = WeChatUiHooks.findClass("com.tencent.mm.pluginsdk.ui.chat.ChatFooterBottom", loader)
            val draw = type.getDeclaredMethod("draw", Canvas::class.java)
            WeChatUiHooks.hookMethod(draw, object : XC_MethodHook() {
                private val saves = WeakHashMap<MethodHookParam, Int>()

                override fun beforeHookedMethod(param: MethodHookParam) {
                    val clip = drawnClips[param.thisObject] ?: return
                    val canvas = param.args[0] as? Canvas ?: return
                    saves[param] = canvas.save()
                    canvas.clipPath(clip)
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val save = saves.remove(param) ?: return
                    (param.args[0] as Canvas).restoreToCount(save)
                }
            })
        }
    }
}
