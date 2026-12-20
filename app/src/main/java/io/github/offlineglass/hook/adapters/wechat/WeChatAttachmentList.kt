package io.github.offlineglass.hook.adapters.wechat

import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.*
import android.widget.*
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import io.github.offlineglass.config.GlassConfig
import android.animation.ValueAnimator
import android.graphics.Paint
import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.ui.geometry.Rect as MotionRect
import io.github.neoruaa.glasmio.glass.LiquidMenuMorphMotion
import kotlin.math.roundToInt

/** One conversation, one transient overlay. No popup focus or input connection changes. */
internal class WeChatAttachmentList {
    private var pressed: View? = null
    private val hit = Rect()
    private var close: (() -> Unit)? = null
    private var source: View? = null
    private var transition: MenuTransition? = null

    private class MenuTransition(
        val card: View, val content: View, val start: MotionRect, val end: MotionRect,
        radius: Float, density: Float, val remove: () -> Unit
    ) : Choreographer.FrameCallback {
        private val clock = Choreographer.getInstance()
        private val motion = LiquidMenuMorphMotion().apply {
            initialize(start, end, radius, density)
            setOpeningDirection(true)
        }
        private var last = 0L
        private var action: (() -> Unit)? = null
        private var closing = false

        fun open() {
            card.pivotX = card.paddingLeft.toFloat()
            card.pivotY = card.paddingTop.toFloat()
            motion.retarget(true)
            card.alpha = if (ValueAnimator.areAnimatorsEnabled()) 0f else 1f
            if (card.alpha == 0f) clock.postFrameCallback(this)
        }

        fun exit(selected: (() -> Unit)? = null) {
            if (closing) return
            closing = true
            action = selected
            if (!ValueAnimator.areAnimatorsEnabled()) return finish()
            clock.removeFrameCallback(this)
            last = 0L
            motion.retarget(false)
            clock.postFrameCallback(this)
        }

        fun cancel() {
            clock.removeFrameCallback(this)
            action = null
        }

        private fun finish() {
            val run = action
            remove()
            run?.invoke()
        }

        override fun doFrame(frameTimeNanos: Long) {
            val dt = if (last == 0L) 0f else (frameTimeNanos - last) / 1e9f
            last = frameTimeNanos
            val settled = motion.advanceBy(dt.coerceIn(0f, .1f))
            val frame = motion.frame
            val bounds = frame.bounds
            val progress = frame.contentProgress.coerceIn(0f, 1f)
            card.translationX = bounds.left - end.left
            card.translationY = bounds.top - end.top
            card.scaleX = (bounds.width / end.width).coerceAtLeast(.001f)
            card.scaleY = (bounds.height / end.height).coerceAtLeast(.001f)
            card.alpha = if (settled && !closing) 1f else progress
            content.alpha = progress
            if (closing && (settled || progress <= .01f)) return finish()
            if (!settled) clock.postFrameCallback(this)
        }
    }

    // Match the Glasmio menu selection capsule and its 0.30 s fade spring.
    private class MenuRow(context: android.content.Context, dark: Boolean) : LinearLayout(context) {
        private val tint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.WHITE else 0xff767680.toInt()
        }
        private val inset = 6f * resources.displayMetrics.density
        private var level = 0f
        private var selectedForExit = false
        private var fade: ValueAnimator? = null
        init { setWillNotDraw(false) }

        fun select() {
            selectedForExit = true
            highlight(true)
        }

        override fun setPressed(pressed: Boolean) {
            val changed = pressed != isPressed
            super.setPressed(pressed)
            if (changed && !selectedForExit) highlight(pressed)
        }

        private fun highlight(active: Boolean) {
            fade?.cancel()
            val from = level
            val target = if (active) 1f else 0f
            if (from == target) return
            fade = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs
                interpolator = null
                addUpdateListener {
                    val t = ((it.animatedValue as Float) * nanos).toLong()
                    level = from + (target - from) * spring.getValueFromNanos(t, 0f, 1f, 0f)
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (level <= 0f) return
            tint.alpha = (level * 255f * .12f).roundToInt()
            val r = height / 2f
            canvas.drawRoundRect(inset, 0f, width - inset, height.toFloat(), r, r, tint)
        }

        override fun onDetachedFromWindow() {
            fade?.cancel()
            super.onDetachedFromWindow()
        }

        companion object {
            private val spring = FloatSpringSpec(1f, 438.64908f, .001f)
            private val nanos = spring.getDurationNanos(0f, 1f, 0f)
            private val durationMs = (nanos + 999999L) / 1000000L
        }
    }

    fun validate(plus: View?) {
        val active = source ?: return
        if (active !== plus || !active.isShown || !active.isEnabled) dismiss()
    }

    fun dismiss() {
        pressed?.isPressed = false
        pressed = null
        source = null
        transition?.cancel()
        transition = null
        val cleanup = close
        close = null
        cleanup?.invoke()
    }

    fun touch(event: MotionEvent, plus: View?, scene: View, config: GlassConfig, pager: () -> ViewGroup?): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (plus == null || !plus.isEnabled || !plus.isShown || !plus.getGlobalVisibleRect(hit)) return false
            val xy = IntArray(2)
            plus.getLocationOnScreen(xy)
            hit.set(xy[0], xy[1], xy[0] + plus.width, xy[1] + plus.height)
            if (!hit.contains(event.rawX.toInt(), event.rawY.toInt())) return false
            pressed = plus
            plus.isPressed = true
            return true
        }
        val anchor = pressed ?: return false
        val inside = hit.contains(event.rawX.toInt(), event.rawY.toInt())
        when (event.actionMasked) {
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> dismiss()
            MotionEvent.ACTION_MOVE -> if (!inside) anchor.isPressed = false
            MotionEvent.ACTION_UP -> {
                val open = inside && anchor.isPressed && anchor.isShown && anchor === plus
                dismiss()
                if (open) {
                    val shown = runCatching { show(anchor, scene, config, checkNotNull(pager())) }
                        .onFailure { android.util.Log.w("LiquidTabWeChat", "Attachment menu unavailable", it) }
                        .getOrDefault(false)
                    if (!shown) {
                        dismiss()
                        android.util.Log.w("LiquidTabWeChat", "No unique usable attachment grid or space, retaining native action")
                        anchor.performClick()
                    }
                }
            }
        }
        return true
    }

    // WeChat assets have different transparent borders. Measure just the
    // detached icon at first layout, then keep the original high-resolution art.
    private class ArtworkBounds(private val size: Int, private val extent: Int) : View.OnLayoutChangeListener {
        private val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(bitmap)
        private val pixels = IntArray(size * size)

        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int,
                                    ol: Int, ot: Int, or: Int, ob: Int) {
            if (r - l != size || b - t != size) return
            v.removeOnLayoutChangeListener(this)
            val icon = v as ImageView
            // Network artwork may arrive after layout or use a hardware bitmap.
            val inset = (size - extent) / 2
            if (icon.drawable == null) {
                icon.setPadding(inset, inset, inset, inset)
                return
            }
            bitmap.eraseColor(Color.TRANSPARENT)
            val save = canvas.save()
            try {
                icon.draw(canvas)
            } catch (_: RuntimeException) {
                icon.scaleX = extent.toFloat() / size
                icon.scaleY = icon.scaleX
                return
            } finally {
                canvas.restoreToCount(save)
            }
            bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
            var left = size
            var top = size
            var right = 0
            var bottom = 0
            for (i in pixels.indices) {
                if ((pixels[i] ushr 24) < 32) continue
                val x = i % size
                val y = i / size
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x + 1)
                bottom = maxOf(bottom, y + 1)
            }
            val span = maxOf(right - left, bottom - top)
            if (span <= 0) return
            val scale = (extent.toFloat() / span).coerceAtMost(3f)
            icon.scaleX = scale
            icon.scaleY = scale
            icon.translationX = (size - left - right) * .5f * scale
            icon.translationY = (size - top - bottom) * .5f * scale
        }
    }

    private fun show(anchor: View, scene: View, config: GlassConfig, pager: ViewGroup): Boolean {
        val root = anchor.rootView as? FrameLayout ?: return false
        if (pager.rootView !== root || scene.rootView !== root) return false
        val context = anchor.context
        val density = context.resources.displayMetrics.density
        fun dp(n: Int) = (n * density).roundToInt()
        val xy = IntArray(2)
        anchor.getLocationInWindow(xy)
        val safe = root.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val available = xy[1] - (safe?.top ?: 0) - dp(18)
        val w = minOf(dp(214), root.width - (safe?.left ?: 0) - (safe?.right ?: 0) - dp(24))
        if (available < dp(68) || w < dp(128)) return false
        val content = (pager.parent as? View) ?: return false
        val color = (WeChatChatComposerGlass.nativeBackground(content)?.current as? android.graphics.drawable.ColorDrawable)
            ?.color?.takeIf { Color.alpha(it) > 0 }
        val dark = color?.let { Color.red(it) < 128 } ?: context.resources.configuration.isNightModeActive
        val ink = if (dark) Color.WHITE else 0xff181818.toInt()
        val artwork = ArtworkBounds(dp(28), (14f * 1.3f * density).roundToInt())
        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        for (page in 0 until pager.childCount) {
            val grid = pager.getChildAt(page) as? GridView ?: return false
            val adapter = grid.adapter ?: return false
            val listener = grid.onItemClickListener ?: return false
            val count = adapter.count
            if (count !in 1..64 || rows.childCount + count > 64) return false
            for (index in 0 until count) {
                // Bind detached native cells so the original holder/tag and page-local index survive.
                val cell = adapter.getView(index, null, grid) as? ViewGroup ?: return false
                val frame = cell.getChildAt(0) as? ViewGroup ?: return false
                val column = frame.getChildAt(0) as? LinearLayout ?: return false
                val images = column.getChildAt(0) as? ViewGroup ?: return false
                val label = (column.getChildAt(1) as? TextView)?.text?.takeIf { it.isNotBlank() } ?: return false
                // getView makes the background-only plate visible underneath
                // both the local icon and the asynchronously loaded alternative.
                val icon = (0 until images.childCount).asSequence().map(images::getChildAt)
                    .filterIsInstance<ImageView>().filter { it.visibility == View.VISIBLE }
                    .filterNot { it === images.getChildAt(0) && it.drawable == null && it.background != null }
                    .singleOrNull() ?: return false
                val row = MenuRow(context, dark).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(48)
                    setPadding(dp(18), dp(5), dp(16), dp(5))
                }
                // The cell was inflated with null convertView and belongs only to this
                // menu. Keep its live image view for asynchronously populated artwork.
                if (cell.parent != null || cell.tag == null) return false
                images.removeView(icon)
                row.addView(icon.apply {
                    background = null
                    setPadding(0, 0, 0, 0)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    translationY = 0f
                    if (drawable != null) setColorFilter(ink)
                    addOnLayoutChangeListener(artwork)
                }, dp(28), dp(28))
                row.addView(TextView(context).apply {
                    text = label
                    setTextColor(ink)
                    textSize = 16f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(13), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.setOnClickListener {
                    val current = transition ?: return@setOnClickListener
                    row.select()
                    current.exit {
                        if (anchor.isShown && anchor.rootView === root && pager.rootView === root &&
                        pager.getChildAt(page) === grid && grid.adapter === adapter && adapter.count == count &&
                        grid.onItemClickListener === listener && adapter.isEnabled(index)) {
                            grid.performItemClick(cell, index, adapter.getItemId(index))
                        }
                    }
                }
                row.isEnabled = adapter.isEnabled(index)
                rows.addView(row, -1, -2)
            }
        }
        if (rows.childCount == 0) return false
        rows.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val h = minOf(available, rows.measuredHeight)
        val left = (xy[0] + anchor.width - w).coerceIn((safe?.left ?: 0) + dp(12),
            root.width - (safe?.right ?: 0) - dp(12) - w)
        val radius = minOf(dp(26).toFloat(), h / 2f)
        val metrics = Density(density)
        val shape = com.kyant.capsule.ContinuousRoundedRectangle(with(metrics) { radius.toDp() })
        val outline = shape.createOutline(androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()),
            androidx.compose.ui.unit.LayoutDirection.Ltr, metrics)
        val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }.asAndroidPath()
        val overlay = FrameLayout(context).apply {
            clipChildren = false
            isFocusable = false
            setOnClickListener { transition?.exit() }
        }
        // HWUI bounds the temporary alpha layer even with clipChildren disabled.
        // Include the exterior shadow in that layer throughout the morph.
        val halo = dp(36)
        val card = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(halo, halo, halo, halo)
        }
        val percent = 100f * radius / minOf(w, h)
        val glass = WeChatConversationGlassPanel(context, scene, config, h / density, percent,
            nativeSurfaceColor = color, fixedBlurDp = WeChatMenuMaterial.BLUR_DP, darkHighlightColor = WeChatMenuMaterial.DARK_HIGHLIGHT)
        card.addView(glass, -1, -1)
        // The scroll canvas moves with the content. Clip its stationary parent
        // in the same coordinate space as the glass, leaving the shadow outside.
        val viewport = object : FrameLayout(context) {
            override fun dispatchDraw(canvas: Canvas) {
                val save = canvas.save()
                canvas.clipPath(path)
                super.dispatchDraw(canvas)
                canvas.restoreToCount(save)
            }
        }
        viewport.addView(ScrollView(context).apply {
            isFocusable = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(rows, -1, -2)
        }, -1, -1)
        card.addView(viewport, -1, -1)
        overlay.addView(card, FrameLayout.LayoutParams(w + 2 * halo, h + 2 * halo).apply {
            leftMargin = left - halo
            topMargin = xy[1] - dp(8) - h - halo
        })
        val dispatcher = anchor.findOnBackInvokedDispatcher()
        val resize = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) dismiss()
        }
        val back = OnBackInvokedCallback { transition?.exit() }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { if (!it) dismiss() }
        source = anchor
        close = {
            root.removeOnLayoutChangeListener(resize)
            dispatcher?.unregisterOnBackInvokedCallback(back)
            if (root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            root.removeView(overlay)
        }
        root.addOnLayoutChangeListener(resize)
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        root.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        dispatcher?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, back)
        glass.setPanelContour(path, null, WeChatMenuMaterial.REFRACTION_DEPTH)
        glass.update(config, 0, 0, w, h, percent)
        val start = MotionRect(xy[0].toFloat(), xy[1].toFloat(),
            (xy[0] + anchor.width).toFloat(), (xy[1] + anchor.height).toFloat())
        val bottom = xy[1] - dp(8)
        val end = MotionRect(left.toFloat(), (bottom - h).toFloat(), (left + w).toFloat(), bottom.toFloat())
        transition = MenuTransition(card, viewport, start, end, radius, density, ::dismiss).also { it.open() }
        return true
    }
}
