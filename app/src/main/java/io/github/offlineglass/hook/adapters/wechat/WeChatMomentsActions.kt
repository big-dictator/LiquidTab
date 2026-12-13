package io.github.offlineglass.hook.adapters.wechat

import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.glassHostWidthPx
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Two glass surfaces backed by the native Moments feed and native action views. */
internal class WeChatMomentsActions private constructor(
    private val header: FrameLayout,
    private val toolbar: ViewGroup,
    private val feed: View,
    private val title: TextView,
    private val back: View,
    private val camera: ImageView,
    backBranch: View,
    cameraBranch: View,
    layout: ViewGroup,
) {
    private val backOffset = Offset(backBranch)
    private val cameraOffset = Offset(cameraBranch)
    private val titleOffset = Offset(title)
    private val originalTitleClip = title.clipBounds
    private val outline: ViewOutlineProvider? = header.outlineProvider
    private val clipping = (listOfNotNull(header.parent as? ViewGroup, header, toolbar) +
        generateSequence(title.parent as? ViewGroup) { it.parent as? ViewGroup }
            .takeWhile { it !== toolbar }.toList() + layout).distinct().associateWith {
        it.clipChildren to it.clipToPadding
    }
    private val returnBounds = Rect()
    private val cameraBounds = Rect()
    private val typography = WeChatActionTitleTypography(title)
    private val reveal = Rect()
    private val hitZone = HitZone()
    private var returnGlass: WeChatConversationGlassPanel? = null
    private var cameraGlass: WeChatConversationGlassPanel? = null
    private var showBackground = feed.canScrollVertically(-1)
    private var backgroundOpacity = if (showBackground) 1f else 0f
    private val fade = ValueAnimator().apply {
        interpolator = PathInterpolator(.2f, 0f, .2f, 1f)
        addUpdateListener {
            backgroundOpacity = it.animatedValue as Float
            applyBackgroundOpacity()
        }
    }

    fun valid(): Boolean = toolbar.parent === header &&
        under(title, toolbar) && under(back, toolbar) && under(camera, toolbar)

    fun update(config: GlassConfig, titleProgress: Float) {
        if (!toolbar.isShown || toolbar.height == 0 || header.width == 0) {
            returnGlass?.visibility = View.INVISIBLE
            cameraGlass?.visibility = View.INVISIBLE
            hitZone.cancelGesture()
            hitZone.visibility = View.INVISIBLE
            return
        }
        val density = header.resources.displayMetrics.density
        val side = (44f * density).roundToInt().coerceAtMost(toolbar.height)
        val margin = (header.width - glassHostWidthPx(header.rootView, 5, config, density).coerceAtMost(header.width)) / 2
        val top = toolbar.top + (toolbar.height - side) / 2
        val maxWidth = (header.width - margin * 2 - side - (8f * density).roundToInt()).coerceAtLeast(side)
        val titleInset = side - (4f * density).roundToInt()
        val endInset = (13f * density).roundToInt()
        val expanded = (titleInset + title.width + endInset).coerceIn(side, maxWidth)
        val progress = titleProgress.coerceIn(0f, 1f)
        val eased = progress * progress * (3f - 2f * progress)
        val width = side + ((expanded - side) * eased).roundToInt()
        returnBounds.set(margin, top, margin + width, top + side)
        cameraBounds.set(header.width - margin - side, top, header.width - margin, top + side)
        if (returnGlass == null) {
            clipping.keys.forEach {
                it.clipChildren = false
                it.clipToPadding = false
            }
            header.outlineProvider = null
            returnGlass = addGlass(config, side / density)
            cameraGlass = addGlass(config, side / density)
            header.addView(hitZone, layerParams())
        }

        typography.apply()
        backOffset.move(returnBounds.left + side / 2f - (layoutX(back, header) + back.width / 2f))
        cameraOffset.move(cameraBounds.exactCenterX() - (layoutX(camera, header) + camera.width / 2f))
        titleOffset.move((returnBounds.left + titleInset - layoutX(title, header)).toFloat())
        // The native title retains its alpha and text. Reveal only the portion
        // already inside the changing return surface during a fast snap.
        val available = (width - titleInset - endInset).coerceIn(0, title.width)
        reveal.set(0, 0, available, title.height)
        originalTitleClip?.let { if (!reveal.intersect(it)) reveal.setEmpty() }
        if (title.clipBounds != reveal) title.clipBounds = reveal
        returnGlass?.updatePanel(config, returnBounds, eased)
        cameraGlass?.updatePanel(config, cameraBounds, eased)
        alignLayer(hitZone)
        hitZone.visibility = View.VISIBLE

        // Native pull-to-refresh uses this same list boundary. Title progress
        // still controls shape and tint, which can stay at zero after scrolling starts.
        val show = feed.canScrollVertically(-1)
        if (showBackground != show) {
            showBackground = show
            val target = if (show) 1f else 0f
            fade.cancel()
            fade.setFloatValues(backgroundOpacity, target)
            fade.duration = (180f * abs(target - backgroundOpacity)).roundToLong()
            fade.start()
        }
        applyBackgroundOpacity()
    }

    private fun applyBackgroundOpacity() {
        val visible = backgroundOpacity > 0f && toolbar.isShown && toolbar.height > 0 && header.width > 0
        returnGlass?.alpha = backgroundOpacity
        cameraGlass?.alpha = backgroundOpacity
        returnGlass?.visibility = if (visible && back.isShown) View.VISIBLE else View.INVISIBLE
        cameraGlass?.visibility = if (visible && camera.isShown) View.VISIBLE else View.INVISIBLE
    }

    private fun WeChatConversationGlassPanel.updatePanel(config: GlassConfig, box: Rect, tint: Float) {
        alignLayer(this)
        setSurfaceTintFraction(tint)
        update(config, box.left - left, box.top - top, box.width(), box.height(), 50f)
    }

    private fun addGlass(config: GlassConfig, height: Float) =
        WeChatConversationGlassPanel(
            header.context, feed, config, height, 50f, interactive = true, fadesSurfaceTint = true,
        ).also {
            header.addView(it, 0, layerParams())
        }

    private fun layerParams() = FrameLayout.LayoutParams(-1, toolbar.height).apply {
        topMargin = (toolbar.top - header.paddingTop).coerceAtLeast(0)
    }

    private fun alignLayer(view: View) {
        val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
        val margin = (toolbar.top - header.paddingTop).coerceAtLeast(0)
        if (params.height == toolbar.height && params.topMargin == margin) return
        params.height = toolbar.height
        params.topMargin = margin
        view.layoutParams = params
    }

    fun dispose() {
        if (returnGlass == null) return
        fade.cancel()
        hitZone.cancelGesture()
        header.removeView(hitZone)
        returnGlass?.let(header::removeView)
        cameraGlass?.let(header::removeView)
        returnGlass = null
        cameraGlass = null
        backOffset.restore()
        cameraOffset.restore()
        titleOffset.restore()
        typography.restore()
        if (title.clipBounds == reveal) title.clipBounds = originalTitleClip
        if (header.outlineProvider == null) header.outlineProvider = outline
        clipping.forEach { (view, flags) ->
            if (!view.clipChildren) view.clipChildren = flags.first
            if (!view.clipToPadding) view.clipToPadding = flags.second
        }
    }

    private inner class HitZone : View(header.context) {
        private var target: View? = null
        private var pressed: WeChatConversationGlassPanel? = null
        private var down: MotionEvent? = null
        private var deltaX = 0f
        private var deltaY = 0f

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                cancelGesture()
                val x = event.x
                val y = event.y
                val headerX = x + left
                val headerY = y + top
                val button = when {
                    returnBounds.contains(headerX.toInt(), headerY.toInt()) && back.isShown -> back
                    cameraBounds.contains(headerX.toInt(), headerY.toInt()) && camera.isShown -> camera
                    else -> return false
                }
                target = button
                pressed = (if (button === back) returnGlass else cameraGlass)?.takeIf { it.isShown }
                deltaX = button.width / 2f - x
                deltaY = button.height / 2f - y
                down = MotionEvent.obtainNoHistory(event)
                pressed?.let { it.press(headerX - it.left, headerY - it.top) }
            }
            val action = target ?: return false
            val handled = dispatch(action, event, event.actionMasked)
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> clear(handled)
                MotionEvent.ACTION_CANCEL -> clear(false)
                MotionEvent.ACTION_DOWN -> if (!handled) clear(false)
            }
            return handled || event.actionMasked != MotionEvent.ACTION_DOWN
        }

        fun cancelGesture() {
            val action = target
            val start = down
            if (action != null && start != null) dispatch(action, start, MotionEvent.ACTION_CANCEL)
            clear(false)
        }

        private fun dispatch(action: View, event: MotionEvent, type: Int): Boolean {
            val copy = MotionEvent.obtain(event)
            return try {
                if (type != event.actionMasked) copy.action = type
                copy.offsetLocation(deltaX, deltaY)
                action.dispatchTouchEvent(copy)
            } finally { copy.recycle() }
        }

        private fun clear(tapped: Boolean) {
            pressed?.releasePress(tapped)
            pressed = null
            target = null
            down?.recycle()
            down = null
        }
    }

    private class Offset(private val view: View) {
        private var native = view.translationX
        private var applied = native

        fun move(delta: Float) {
            if (view.translationX != applied) native = view.translationX
            applied = delta
            if (view.translationX != applied) view.translationX = applied
        }

        fun restore() {
            if (view.translationX == applied) view.translationX = native
        }
    }

    companion object {
        fun bind(header: FrameLayout, toolbar: ViewGroup, source: View, title: TextView): WeChatMomentsActions? {
            val layout = (0 until toolbar.childCount).map(toolbar::getChildAt)
                .filterIsInstance<RelativeLayout>().singleOrNull { under(title, it) } ?: return null
            val backId = toolbar.resources.getIdentifier("actionbar_up_indicator", "id", toolbar.context.packageName)
            val iconId = toolbar.resources.getIdentifier("actionbar_up_indicator_btn", "id", toolbar.context.packageName)
            if (backId == 0 || iconId == 0) return null
            val back = layout.findViewById<View>(backId)?.takeIf { it.hasOnClickListeners() } ?: return null
            if (back.findViewById<ImageView>(iconId) == null) return null
            val branches = (0 until layout.childCount).map(layout::getChildAt)
            val backBranch = branches.singleOrNull { under(back, it) } ?: return null
            val trailing = branches.singleOrNull {
                it !== backBranch && !under(title, it) && it.isShown && it.width in 1..(layout.width / 2) &&
                    it.right >= layout.width - 1
            } ?: return null
            val pending = ArrayDeque<View>()
            pending += trailing
            var camera: ImageView? = null
            var visited = 0
            while (pending.isNotEmpty() && visited++ < 64) {
                val view = pending.removeFirst()
                if (!view.isShown || view.width <= 0 || view.height <= 0) continue
                if (view is ImageView && view.hasOnClickListeners() && view.isLongClickable) {
                    if (camera != null) return null
                    camera = view
                }
                if (view is ViewGroup) for (i in 0 until view.childCount) pending += view.getChildAt(i)
            }
            if (pending.isNotEmpty() || camera == null) return null
            return WeChatMomentsActions(header, toolbar, source, title, back, camera, backBranch, trailing, layout)
        }

        private fun under(view: View, ancestor: View): Boolean =
            generateSequence(view) { it.parent as? View }.take(12).any { it === ancestor }

        private fun layoutX(view: View, ancestor: View): Int {
            var x = 0
            var child = view
            while (child !== ancestor) {
                val parent = child.parent as? View ?: break
                x += child.left - parent.scrollX
                child = parent
            }
            return x
        }
    }
}
