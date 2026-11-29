package io.github.offlineglass.hook.adapters.apple_classical

import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import kotlin.math.roundToInt

/** Two glass buttons and one artwork layer share the mini-player's scroll progress. */
internal class ClassicalCompactNavigation(
    private val bottom: GlassHostLayout,
    private val drawIcon: (Canvas, Boolean, Float, Float, Int, Float) -> Unit,
    private val onClick: (Boolean) -> Unit,
) {
    private var source: View? = null
    private var sides: List<Side> = emptyList()
    private var icons: View? = null
    private var parent: FrameLayout? = null
    private var sideSize = 0
    var fraction = 0f
        private set
    private var iconsOwnArtwork = false
    val ownsIcons get() = iconsOwnArtwork

    fun update(progress: Float, playerHeight: Int, scene: View?, activeLabel: String?, searchLabel: String?) {
        val opacity = progress.coerceIn(0f, 1f)
        val parent = bottom.parent as? FrameLayout
        if (opacity == 0f || playerHeight <= 0 || parent == null || scene == null) {
            showExpanded()
            return
        }
        if (this.parent !== parent) {
            clear()
            this.parent = parent
        }
        val frameChanged = fraction != opacity || sideSize != playerHeight
        fraction = opacity
        source = scene
        sideSize = playerHeight
        if (sides.isEmpty()) sides = listOf(Side(parent, false), Side(parent, true))
        bottom.alpha = 1f - opacity
        val vertical = bottom.y + (bottom.height - playerHeight) / 2f
        sides[0].place(bottom.x, vertical, activeLabel)
        sides[1].place(bottom.x + bottom.width - playerHeight, vertical, searchLabel)

        val artwork = icons ?: object : View(parent.context) {
            override fun onDraw(canvas: Canvas) {
                val centerY = height / 2f
                drawIcon(canvas, false, sideSize / 2f, centerY, sideSize, fraction)
                drawIcon(canvas, true, width - sideSize / 2f, centerY, sideSize, fraction)
            }
        }.also {
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            parent.overlay.add(it)
            icons = it
        }
        val left = bottom.x.roundToInt()
        val top = bottom.y.roundToInt()
        if (artwork.left != left || artwork.top != top || artwork.width != bottom.width || artwork.height != bottom.height) {
            artwork.layout(left, top, left + bottom.width, top + bottom.height)
        }
        if (artwork.visibility != View.VISIBLE || !iconsOwnArtwork) {
            artwork.visibility = View.VISIBLE
            iconsOwnArtwork = true
            bottom.invalidate()
        }
        if (frameChanged) artwork.invalidate()
    }

    private fun showExpanded() {
        if (fraction == 0f) return
        fraction = 0f
        bottom.alpha = 1f
        sides.forEach { it.wrapper.visibility = View.GONE }
        icons?.visibility = View.INVISIBLE
        iconsOwnArtwork = false
        bottom.invalidate()
    }

    fun clear() {
        showExpanded()
        val container = parent
        sides.forEach { container?.removeView(it.wrapper) }
        sides = emptyList()
        icons?.let { container?.overlay?.remove(it) }
        icons = null
        parent = null
        source = null
    }

    private inner class Side(parent: FrameLayout, right: Boolean) {
        val wrapper = FrameLayout(parent.context)
        private var size = 0
        private var baseConfig: GlassConfig? = null
        private var surfaceConfig = bottom.config
        private val view: GlassHostLayout

        init {
            val state = object : AppNavigationState {
                override fun retainNavigationWithoutNativeSource(selectedIndex: Int) = fraction > 0f
                override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) = fraction > 0f
                override fun pauseBackdropWork(host: View) = fraction == 0f
                override fun allowsHostTouch() = false
                override fun drawsNavigationContent() = false
                override fun resolveAutoDarkMode(host: View) = bottom.isDarkGlass()
                override fun resolveBackdropScene(host: View) = source
                override val allowsSoftwareBackdropCapture = false
            }
            val adapter = object : TargetAdapter {
                override val key = "apple_classical_compact_action"
                override val ownsHostLayout = true
                override val skipNavigationSnapshot = true
                override val skipBackdropStableDelay = true
                override fun normalizeConfig(config: GlassConfig) = surfaceConfig
                override fun pushedConfig() = surfaceConfig
                override fun createNavigationState(context: Context) = state
            }
            view = GlassHostLayout(parent.context, surfaceConfig, 1, navigationSource = null,
                sliderEnabled = false, adapterOverride = adapter)
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            wrapper.addView(view, FrameLayout.LayoutParams(-1, -1))
            wrapper.setOnClickListener { onClick(right) }
            parent.addView(wrapper, FrameLayout.LayoutParams(1, 1))
        }

        fun place(x: Float, y: Float, label: String?) {
            if (size != sideSize || baseConfig != bottom.config) {
                size = sideSize
                baseConfig = bottom.config
                surfaceConfig = bottom.config.copy(
                    barHeight = size / bottom.resources.displayMetrics.density,
                    cornerRadiusPercent = 50f, detachedPublish = false, hiddenMask = 0,
                    iconOnly = true, selectedAccent = false,
                )
                wrapper.layoutParams = FrameLayout.LayoutParams(size, size)
                val spec = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
                wrapper.measure(spec, spec)
                wrapper.layout(0, 0, size, size)
                view.refreshAdapterDerivedConfig()
            }
            wrapper.visibility = View.VISIBLE
            wrapper.alpha = fraction
            wrapper.translationX = x - wrapper.left
            wrapper.translationY = y - wrapper.top
            wrapper.isClickable = fraction >= .65f
            wrapper.importantForAccessibility = if (wrapper.isClickable) View.IMPORTANT_FOR_ACCESSIBILITY_YES
                else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            wrapper.contentDescription = label
        }
    }
}

