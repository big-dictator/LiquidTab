package io.github.offlineglass.hook.adapters.apple_classical

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RenderNode
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import kotlin.math.roundToInt

/** Shared glass compositor, with native Compose player artwork and hit targets. */
internal class ClassicalMiniPlayer(private val bottom: GlassHostLayout) {
    private var native: ClassicalNavigationDraw.PlayerBinding? = null
    private var navigation: ClassicalNavigationDraw.Binding? = null
    private var attempted = false
    private var layoutKey: List<Int>? = null
    private var revision: Int? = null
    private val recorded = RenderNode("classical-native-player")
    private val sceneBounds = Rect()
    private val ownerLocation = IntArray(2)
    private val containerLocation = IntArray(2)
    private var panel: GlassHostLayout? = null
    private var foreground: View? = null
    private var material: GlassConfig? = null
    private var visible = false
    private var latestRow: ClassicalNavigationSemantics.Row? = null
    private var playerTop = 0
    private var sourcePlayX = 0
    private var sourceNextX = 0
    private var buttonWidth = 0
    private var targetPlayX = 0f
    private var playingLayoutProgress = 0f
    private val motion = ClassicalPlayerMotion(bottom) { bottom.postInvalidateOnAnimation() }
    private val titleFade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    val progress get() = playingLayoutProgress
    val compactHeight get() = if (visible) sceneBounds.height() else 0

    fun expand() = motion.expand()

    fun observe(event: MotionEvent) {
        if (visible) motion.observe(event, playerTop)
    }

    fun update(binding: ClassicalNavigationDraw.Binding?, row: ClassicalNavigationSemantics.Row?) {
        val player = row?.player
        val container = bottom.parent as? FrameLayout
        if (binding == null || player == null || container == null) {
            clear()
            return
        }
        val key = listOf(player.body, player.artwork, player.touch)
        if (binding !== navigation || key != layoutKey) {
            clear()
            navigation = binding
            layoutKey = key
        }
        if (!attempted) {
            native = binding.bindPlayer(player)
            if (native == null) io.github.offlineglass.hook.compat.XposedBridge.log(
                "[LiquidTab][Classical] player draw rejected: ${ClassicalNavigationDraw.playerTrace}",
            )
            attempted = true
        }
        val playerDraw = native ?: return
        val density = bottom.resources.displayMetrics.density
        val margin = (16f * density).roundToInt()
        val face = Rect(player.bounds).apply { inset(margin, 0) }
        binding.owner.getLocationOnScreen(ownerLocation)
        container.getLocationOnScreen(containerLocation)
        val sample = Rect(face).apply { offset(-ownerLocation[0], -ownerLocation[1]) }
        if (revision != player.revision || sceneBounds != sample || !recorded.hasDisplayList()) {
            if (!playerDraw.capture(recorded, sample)) {
                show(false)
                playerDraw.mask(false)
                return
            }
            sceneBounds.set(sample)
            revision = player.revision
            foreground?.invalidate()
        }
        latestRow = row
        val compactWidth = bottom.bottomBarReferenceWidth - 2 * (face.height() + (10f * density).roundToInt())
        val enoughRoom = compactWidth >= (face.width() * .45f).roundToInt()
        val raw = if (enoughRoom) motion.progress else 0f
        val progress = raw.coerceIn(0f, 1f)
        val width = (face.width() + (compactWidth - face.width()) * raw).roundToInt()
            .coerceIn(1, face.width())
        val normalCenter = face.centerX() - containerLocation[0]
        val compactCenter = bottom.x + bottom.width / 2f
        val center = normalCenter + (compactCenter - normalCenter) * raw
        val left = (center - width / 2f).roundToInt()
        val normalTop = bottom.y - (8f * density) - face.height()
        val compactTop = bottom.y + (bottom.height - face.height()) / 2f
        val top = (normalTop + (compactTop - normalTop) * raw).roundToInt()
        playerTop = top + containerLocation[1]
        sourcePlayX = player.playBounds.left - face.left
        sourceNextX = player.nextBounds.left - face.left
        buttonWidth = player.playBounds.width()
        targetPlayX = sourcePlayX + (width - buttonWidth - sourcePlayX) * progress
        if (playingLayoutProgress != progress) {
            playingLayoutProgress = progress
            foreground?.invalidate()
        }
        val configuration = bottom.config.copy(
            detachedPublish = false,
            hiddenMask = 0,
            barHeight = face.height() / density,
            cornerRadiusPercent = 50f,
            selectedAccent = false,
        )
        val old = material
        material = configuration
        val glass = panel ?: createPanel(container, binding.owner, configuration)
        val artwork = foreground ?: createForeground(container)
        place(glass, left, top, width, face.height())
        place(artwork, left, top, width, face.height())
        show(playerDraw.mask(true))
        if (old != configuration) glass.refreshAdapterDerivedConfig()
    }

    private fun place(view: View, left: Int, top: Int, width: Int, height: Int) {
        if (view.width != width || view.height != height || view.left != left || view.top != top) {
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(left, top, left + width, top + height)
        }
    }

    private fun show(value: Boolean) {
        if (visible == value) return
        visible = value
        val visibility = if (value) View.VISIBLE else View.INVISIBLE
        panel?.visibility = visibility
        foreground?.visibility = visibility
    }

    private fun createPanel(parent: FrameLayout, owner: View, config: GlassConfig): GlassHostLayout {
        val state = object : AppNavigationState {
            override fun retainNavigationWithoutNativeSource(selectedIndex: Int) = visible
            override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) = visible
            override fun pauseBackdropWork(host: View) = !visible
            override fun allowsHostTouch() = false
            override fun drawsNavigationContent() = false
            override fun resolveAutoDarkMode(host: View) = bottom.isDarkGlass()
            override fun resolveBackdropScene(host: View) = owner
            override val allowsSoftwareBackdropCapture = false
        }
        val adapter = object : TargetAdapter {
            override val key = "apple_classical_player"
            override val ownsHostLayout = true
            override val managesHostSiblingOrder = true
            override val skipNavigationSnapshot = true
            override val skipBackdropStableDelay = true
            override fun normalizeConfig(config: GlassConfig) = material ?: config
            override fun pushedConfig() = material
            override fun createNavigationState(context: android.content.Context) = state
        }
        return GlassHostLayout(parent.context, config, 1, navigationSource = null,
            sliderEnabled = false, adapterOverride = adapter).apply {
            isFocusable = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            visibility = View.INVISIBLE
            parent.addView(this, parent.indexOfChild(this@ClassicalMiniPlayer.bottom), FrameLayout.LayoutParams(1, 1))
            panel = this
        }
    }

    private fun createForeground(parent: FrameLayout): View {
        return object : View(parent.context) {
            private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(event: MotionEvent) = true
                override fun onSingleTapUp(event: MotionEvent) = perform(event, false)
                override fun onLongPress(event: MotionEvent) { perform(event, true) }
            })

            private fun perform(event: MotionEvent, longClick: Boolean): Boolean {
                val set = latestRow ?: return false
                val action = when {
                    event.x < targetPlayX -> 0
                    event.x < targetPlayX + buttonWidth -> 1
                    playingLayoutProgress < .65f -> 2
                    else -> 1
                }
                return set.playerAction(action, longClick)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                gestures.onTouchEvent(event)
                return true
            }
            override fun onDraw(canvas: Canvas) {
                if (!canvas.isHardwareAccelerated || !recorded.hasDisplayList()) return
                drawForeground(canvas, width, height)
            }
        }.apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            visibility = View.INVISIBLE
            parent.addView(this, parent.indexOfChild(this@ClassicalMiniPlayer.bottom), FrameLayout.LayoutParams(1, 1))
            this@ClassicalMiniPlayer.foreground = this
        }
    }

    private fun drawForeground(canvas: Canvas, width: Int, height: Int) {
        val progress = playingLayoutProgress
        if (progress <= 0f) {
            canvas.drawRenderNode(recorded)
            return
        }
        val playX = targetPlayX.coerceIn(0f, width.toFloat())
        val titleEdge = minOf(playX, sourcePlayX.toFloat())
        if (titleEdge > 0f) {
            val layer = canvas.saveLayer(0f, 0f, titleEdge, height.toFloat(), null)
            canvas.clipRect(0f, 0f, titleEdge, height.toFloat())
            canvas.drawRenderNode(recorded)
            if (playX < sourcePlayX) {
                val fade = (16f * bottom.resources.displayMetrics.density).coerceAtMost(playX)
                titleFade.shader = LinearGradient(playX - fade, 0f, playX, 0f, -1, 0, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, playX, height.toFloat(), titleFade)
            }
            canvas.restoreToCount(layer)
        }
        val play = canvas.save()
        canvas.clipRect(playX, 0f, playX + buttonWidth, height.toFloat())
        canvas.translate(playX - sourcePlayX, 0f)
        canvas.drawRenderNode(recorded)
        canvas.restoreToCount(play)
        val nextX = playX + buttonWidth
        if (progress < 1f && nextX < width) {
            val layer = canvas.saveLayerAlpha(nextX, 0f, width.toFloat(), height.toFloat(),
                ((1f - progress) * 255).roundToInt())
            canvas.clipRect(nextX, 0f, width.toFloat(), height.toFloat())
            canvas.translate(nextX - sourceNextX, 0f)
            canvas.drawRenderNode(recorded)
            canvas.restoreToCount(layer)
        }
    }

    fun clear() {
        if (navigation == null && panel == null) return
        native?.mask(false)
        native = null
        navigation = null
        attempted = false
        layoutKey = null
        revision = null
        latestRow = null
        motion.reset()
        visible = false
        material = null
        recorded.discardDisplayList()
        foreground?.let { (it.parent as? ViewGroup)?.removeView(it) }
        foreground = null
        panel?.let { (it.parent as? ViewGroup)?.removeView(it) }
        panel = null
    }
}








