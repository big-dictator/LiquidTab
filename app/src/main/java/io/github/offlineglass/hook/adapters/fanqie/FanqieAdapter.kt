package io.github.offlineglass.hook.adapters.fanqie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.adapters.localizeNavigationLabel
import io.github.offlineglass.hook.navigation.TextNavigationStyle
import io.github.offlineglass.targets.TargetSpec

internal object FanqieAdapter : TargetAdapter {
    override val key = targetSpec.key
    override val ownsNavigationFinding = true
    override val ownsNavigationDrawing = true
    override val managesNativeTabVisibility = true
    override val ownsNavigationTap = true
    override val usesNavigationOpticalMix = true
    override val nativeSelectionReliable = true
    override val skipNavigationSnapshot = true
    override val managesNavigationSourceAppearance = true
    override val preserveNativeSourceMetrics = true
    override val recheckNavigationBindingOnLayout = true
    override val hasPerFrameScene = true
    override val defersColdTapUntilMotionSettles = false

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val home = FanqieBinding.discover(root) ?: return null
        return NavigationCandidate(home.frame, home.tabs.size, 1000)
    }
    override fun acceptsNavigationSource(navigation: ViewGroup) = FanqieBinding.bind(navigation)?.active() == true
    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec) = FanqieBinding.bind(group)?.tabs?.size ?: 0
    override fun createNavigationState(context: Context): AppNavigationState = FanqieState()
}

private class FanqieState : AppNavigationState {
    private val labels = io.github.offlineglass.hook.adapters.ReaderTabLabels()
    private var home: FanqieBinding? = null
    private val viewport = FanqieViewport()
    private val paint = TextNavigationStyle.labelPaint()
    private var originalAlpha = 1f
    private var nextProbe = 0L
    private var artwork = 0

    override fun onHostPreDraw(
        host: View, source: ViewGroup?, selected: () -> Int, enabled: Boolean,
        density: Float, barHeightPx: Int, surfaceColor: () -> Int,
    ) {
        if (home != null && (!enabled || home?.frame !== source || home?.valid() != true)) release()
        if (!enabled || source == null || !source.isAttachedToWindow) return
        if (home == null) {
            val now = SystemClock.uptimeMillis()
            if (now < nextProbe) return
            val bound = FanqieBinding.bind(source)
            if (bound == null || !bound.active() || bound.selected() == null ||
                bound.inner.visibility != View.VISIBLE) {
                nextProbe = now + 400
                Log.w("LiquidTabFanqie", "Missing unique active home row, clickable titles or selection")
                return
            }
            home = bound
            originalAlpha = source.alpha
            Log.i("LiquidTabFanqie", "Bound ${bound.tabs.size} native home tabs")
        }
        val current = home ?: return
        if (!current.active()) {
            viewport.video.restore()
            return
        }
        if (source.alpha != 0f) source.alpha = 0f
        if (current.inner.visibility == View.VISIBLE) current.inner.visibility = View.INVISIBLE
        val gap = (host.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
        viewport.update(current, barHeightPx + gap)
        viewport.video.update(current.pages, host, current.selected(), density)
        var signature = 1
        for (tab in current.tabs) {
            signature = signature * 31 + tab.title.text.hashCode()
            signature = signature * 31 + tab.title.currentTextColor
            signature = signature * 31 + (tab.dot?.visibility ?: 0)
            signature = signature * 31 + (tab.badge?.visibility ?: 0)
            signature = signature * 31 + tab.badge?.text.hashCode()
        }
        if (signature != artwork) {
            labels.update(source.context, current.tabs.map { it.title.text.toString().trim() })
            artwork = signature
            host.invalidate()
        }
    }

    override fun suppressRedrawnSource() = false
    override fun setNativeBarTouchable(view: View?, touchable: Boolean) = true
    override fun pageAllowsNavigation(root: View?) = home?.active() == true
    override fun allowsHostTouch() = pageAllowsNavigation(null)
    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int) =
        home?.takeIf { it.frame === source && it.valid() }?.selected()
    // The native artwork is already a text label. Publishing a caption duplicates it in Glasmio.
    override fun resolveAutoDarkMode(host: View): Boolean? {
        val color = (home?.frame?.background as? ColorDrawable)?.color ?: return null
        return if (Color.alpha(color) == 255) Color.luminance(color) < .4f else null
    }
    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        val current = home?.takeIf { it.frame === source && it.active() } ?: return false
        val cell = current.tabs.getOrNull(index)?.cell ?: return false
        return cell.isEnabled && cell.performClick()
    }

    override fun draw(canvas: Canvas, frame: AdapterNavigationFrame): Unit = with(frame) {
        val current = home ?: return
        paint.textSize = TextNavigationStyle.expandedTextSize(scaledDensity)
        val cy = height / 2f
        val baseline = cy - (paint.ascent() + paint.descent()) / 2
        val normal = if (darkGlass) Color.rgb(232, 230, 235) else Color.rgb(40, 40, 40)
        for ((slot, index) in enabledIndices.withIndex()) {
            val tab = current.tabs.getOrNull(index) ?: continue
            val label = localizeNavigationLabel(tab.title.text.toString())
            val cx = channelCenter(slot)
            val width = paint.measureText(label).coerceAtLeast(1f)
            val scale = minOf(TextNavigationStyle.labelScale(extraScale, 0f), slotWidth * .88f / width)
            val save = canvas.save()
            canvas.scale(scale, scale, cx, cy)
            paint.color = if (if (glasmio) hideSelectedForOptics else usesSelectedArtwork(index)) accentColor else normal
            canvas.drawText(label, cx, baseline, paint)
            canvas.restoreToCount(save)
            val badge = tab.badge?.takeIf { it.visibility == View.VISIBLE }
                ?: tab.dot?.takeIf { it.visibility == View.VISIBLE } ?: continue
            val mark = canvas.save()
            canvas.translate(minOf(cx + width * scale / 2, cx + slotWidth / 2 - badge.width),
                maxOf(badgeTopLimit, cy + paint.ascent() * scale - badge.height * .25f))
            try { badge.draw(canvas) } finally { canvas.restoreToCount(mark) }
        }
    }

    private fun release() {
        viewport.restore()
        home?.let {
            if (it.frame.alpha == 0f) it.frame.alpha = originalAlpha
            if (it.inner.visibility == View.INVISIBLE) it.inner.visibility = View.VISIBLE
        }
        home = null
        nextProbe = 0
    }
    override fun onHostDetached() = release()
    override fun dispose() = release()
}
