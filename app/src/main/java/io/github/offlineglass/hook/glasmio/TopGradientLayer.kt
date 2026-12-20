package io.github.offlineglass.hook.glasmio

import android.content.Context
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.geometry.Size
import io.github.neoruaa.glasmio.glass.createProgressiveBackdropBlurRenderEffect
import io.github.offlineglass.hook.adapters.home_glass.HomeEdgeColorGradient

internal fun View.edgeGradientEffect(width: Int, height: Int, scale: Float = 1f, bottomEdge: Boolean = false) = runCatching {
    createProgressiveBackdropBlurRenderEffect(
        size = Size(width.toFloat(), height.toFloat()),
        maxRadius = 10f * resources.displayMetrics.density * scale,
        // Match Glasmio progressiveBlurBackdrop(bottomEdge) without flipping the scene.
        startYFraction = if (bottomEdge) 0f else .42f,
        endYFraction = if (bottomEdge) .58f else 1f,
        startIntensity = if (bottomEdge) 0f else 1f,
        endIntensity = if (bottomEdge) 1f else 0f,
    )?.asAndroidRenderEffect()
}.onFailure { android.util.Log.w("LiquidTabEdgeBlur", "Progressive effect unavailable", it) }.getOrNull()

/** Only the projected page is filtered. Titles and actions stay in their own layers. */
internal abstract class TopGradientLayer(context: Context) : View(context) {
    private val tint = HomeEdgeColorGradient(top = true)
    private var dark = false
    private var blur = false
    private var filtering = false

    init {
        setWillNotDraw(false)
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setAppearance(progressive: Boolean, night: Boolean) {
        if (dark != night) {
            dark = night
            tint.setDark(night)
            if (!filtering) invalidate()
        }
        if (blur == progressive) return
        blur = progressive
        updateEffect()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        tint.setBounds(0, 0, w, h)
        if (blur) updateEffect()
    }

    private fun updateEffect() {
        // The shader extents are in local pixels. Rebuild only on resize or mode change.
        val effect = if (blur && width > 0 && height > 0) edgeGradientEffect(width, height) else null
        filtering = effect != null
        setRenderEffect(effect)
        invalidate()
    }

    final override fun onDraw(canvas: Canvas) {
        drawPage(canvas)
        if (!blur) tint.draw(canvas)
    }

    protected abstract fun drawPage(canvas: Canvas)
}
