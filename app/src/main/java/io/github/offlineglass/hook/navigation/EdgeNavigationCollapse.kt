package io.github.offlineglass.hook.navigation

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.view.animation.LinearInterpolator
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** Shared timing and geometry for bottom controls that collapse toward the screen edges. */
internal object EdgeNavigationCollapse {
    fun animate(from: Float, to: Float, update: (Float) -> Unit): ValueAnimator =
        ValueAnimator.ofFloat(from, to).apply {
            duration = (720f * abs(to - from)).toLong().coerceIn(300L, 760L)
            interpolator = android.animation.TimeInterpolator { springFraction(it) }
            addUpdateListener { update(it.animatedValue as Float) }
        }

    fun springFraction(fraction: Float): Float {
        if (fraction <= 0f) return 0f
        if (fraction >= 1f) return 1f
        val phase = 7.2 * fraction
        return (1 - exp(-9.6 * fraction) * (cos(phase) + 4.0 / 3 * sin(phase))).toFloat()
    }

    /** Feed panels approach their final size on one clock, with a fixed bottom edge. */
    fun animatePanels(from: Float, to: Float, update: (Float) -> Unit): ValueAnimator =
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (400f * abs(to - from)).toLong().coerceIn(250L, 400L)
            interpolator = LinearInterpolator()
            addUpdateListener { update(panelProgress(from, to, it.animatedFraction)) }
        }

    private fun panelFraction(time: Float): Double {
        // Keep the existing easing (derivative 20 * t * (1 - t)^3).
        // Double intermediates avoid float cancellation near the endpoints.
        val t = time.toDouble()
        val remaining = 1.0 - t
        return 1.0 - remaining * remaining * remaining * remaining * (1.0 + 4.0 * t)
    }

    fun panelProgress(from: Float, to: Float, time: Float): Float = when {
        time <= 0f -> from
        time >= 1f -> to
        else -> (from.toDouble() + (to.toDouble() - from.toDouble()) * panelFraction(time)).toFloat()
    }

    /** X's compact-panel size: prefer 48 dp, never larger than the expanded control. */
    fun compactHeight(expanded: Float, density: Float): Float =
        minOf(expanded, maxOf((48f * density).roundToInt(), (expanded * .78f).roundToInt()).toFloat())

    /** Fixed-host variant for a panel with the original spring overshoot. */
    fun springExtent(expanded: Float, compact: Float, progress: Float): Float = when {
        progress < 0f -> expanded * (1f + minOf(-progress, .025f))
        progress > 1f -> compact * (1f - minOf((progress - 1f) * 1.5f, .025f))
        else -> mix(expanded, compact, progress)
    }

    fun anchoredSpringLayout(width: Int, height: Int, compact: Int, progress: Float, slots: List<Int>): AdapterBarLayout {
        val w = springExtent(width.toFloat(), compact.toFloat(), progress).roundToInt().toFloat()
        val h = springExtent(height.toFloat(), compact.toFloat(), progress).roundToInt().toFloat()
        return AdapterBarLayout(w, width.toFloat(), 0f, -1, slots,
            localMainOptics = true, collapseProgress = progress.coerceIn(0f, 1f),
            mainHeight = h, anchoredMainBottom = height.toFloat(),
            expandedMainWidth = width.toFloat(), compactMainWidth = compact.toFloat())
    }

    fun layout(
        base: AdapterBarLayout, width: Int, height: Int, progress: Float,
        compactMainWidth: Float?, density: Float,
    ): AdapterBarLayout {
        val p = progress.coerceIn(0f, 1f)
        val initialHeight = base.mainHeight ?: height.toFloat()
        val compactHeight = compactHeight(initialHeight, density)
        // Text-only bars supply their measured pill width; an icon uses the
        // same diameter as the independent action, never a stretched pill.
        val compact = minOf(base.mainWidth, compactMainWidth ?: compactHeight)
        val compactMainHeight = if (compactMainWidth != null) compactHeight else compact
        val mainHeight = if (p >= 1f) compactMainHeight else mix(initialHeight, compactMainHeight, p)
        val main = if (p >= 1f) compact else mix(base.mainWidth, compact, p)
        val compactActionHeight = compactHeight(base.actionSize, density)
        val action = if (p >= 1f) compactActionHeight else mix(base.actionSize, compactActionHeight, p)
        val mainBottom = base.mainBottomY(height.toFloat())
        val actionBottom = base.actionBottomY(height.toFloat())
        return base.copy(
            mainWidth = main,
            actionLeft = width - action,
            actionSize = action,
            mainHeight = mainHeight,
            localMainOptics = true,
            // The compound shader assumes a vertically centred action. Use
            // the already available per-action lens for the shifted circle.
            localActionOptics = base.localActionOptics || (p > 0f && action > 0f),
            collapseProgress = p,
            expandedMainWidth = base.mainWidth,
            compactMainWidth = compact,
            collapsesToIconCircle = compactMainWidth == null,
            // Anchor both controls to their expanded bottom edges, even if
            // their expanded heights differ. No host re-layout or new layers.
            anchoredMainBottom = mainBottom,
            anchoredActionBottom = actionBottom,
        )
    }

    // Both endpoints are fixed. Interpolating toward the current panel center
    // sends the leading slot right before the shrinking panel pulls it left.
    fun selectedCenter(layout: AdapterBarLayout, slotFraction: Float, inset: Float): Float {
        val expandedCenter = inset + slotFraction * innerWidth(layout.expandedMainWidth, inset)
        return mix(expandedCenter, layout.compactMainWidth / 2f, layout.collapseProgress)
    }

    fun selectedWidth(layout: AdapterBarLayout, slotCount: Float, inset: Float): Float =
        mix(innerWidth(layout.expandedMainWidth, inset) / slotCount,
            innerWidth(layout.compactMainWidth, inset), layout.collapseProgress)

    fun artworkSlotWidth(layout: AdapterBarLayout?, slots: Int, inset: Float, fallback: Float): Float =
        if (layout == null) fallback else innerWidth(layout.expandedMainWidth, inset) / slots.coerceAtLeast(1)

    fun artworkScale(progress: Float) = 1f - .22f * progress

    fun labelFraction(layout: AdapterBarLayout?, active: Boolean): Float =
        if (active && layout?.collapsesToIconCircle == true) (1f - 2f * layout.collapseProgress).coerceAtLeast(0f)
        else 1f

    fun containsMain(layout: AdapterBarLayout, hostHeight: Int, x: Float, y: Float): Boolean {
        val h = layout.mainHeight ?: hostHeight.toFloat()
        val dy = y - layout.mainCenterY(hostHeight.toFloat())
        if (x < layout.mainLeft || x > layout.mainRight || abs(dy) > h / 2f) return false
        if (!layout.isSettledMainCircle) return true
        val r = layout.mainWidth / 2f
        val dx = x - layout.mainLeft - r
        return dx * dx + dy * dy <= r * r
    }

    /** Projects the existing artwork; only briefly faded, non-selected slots need a layer. */
    fun beginArtwork(
        canvas: Canvas, layout: AdapterBarLayout?, visual: Int, slots: Int,
        active: Boolean, centerX: Float, centerY: Float, slotWidth: Float, inset: Float,
    ): Int {
        val p = layout?.collapseProgress ?: 0f
        val alpha = if (active) 255 else ((1f - 2f * p) * 255f).toInt()
        if (alpha <= 0) return -1
        val save = canvas.save()
        if (layout != null && p > 0f) {
            val x = if (active) selectedCenter(layout, (visual + .5f) / slots, inset)
                else inset + (visual + .5f) * innerWidth(layout.mainWidth, inset) / slots
            val yOffset = layout.mainCenterY(centerY * 2f) - centerY
            if (alpha < 255) canvas.saveLayerAlpha(x - slotWidth / 2f, 0f,
                x + slotWidth / 2f, centerY * 2f, alpha)
            canvas.translate(x - centerX, yOffset)
            val scale = artworkScale(p)
            canvas.scale(scale, scale, centerX, centerY)
        }
        return save
    }

    private fun innerWidth(width: Float, inset: Float): Float = (width - 2f * inset).coerceAtLeast(1f)

    private fun mix(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction
}
