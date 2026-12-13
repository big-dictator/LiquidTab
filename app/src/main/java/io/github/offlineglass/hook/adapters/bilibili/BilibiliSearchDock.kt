package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import io.github.offlineglass.hook.navigation.EdgeNavigationCollapse
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The two Bilibili home adapters supply their own verified bottom bar and search host. */
internal class BilibiliSearchDock {
    var layout: AdapterBarLayout? = null
        private set
    private val bounds = RectF()
    val width: Int get() = bounds.width().toInt()
    val height: Int get() = bounds.height().toInt()

    fun hostHeight(bar: GlassHostLayout?, actionIndex: Int?, expandedHeight: Int): Int {
        if (bar == null || actionIndex == null) return expandedHeight
        val compactMain = EdgeNavigationCollapse.compactHeight(bar.height.toFloat(), bar.resources.displayMetrics.density)
        val compactSide = if (actionIndex < 0) compactMain else bar.feedCompactActionSize()
        return maxOf(expandedHeight, ceil(compactSide).toInt())
    }

    fun update(panel: GlassHostLayout, bar: GlassHostLayout?, actionIndex: Int?,
        barLeft: Int, barTop: Int, searchLeft: Int, searchTop: Int, searchWidth: Int, searchHeight: Int, gap: Int) {
        val envelope = hostHeight(bar, actionIndex, searchHeight)
        if (panel.width != searchWidth || panel.height != envelope) return
        val bottom = bar?.takeIf { actionIndex != null && it.isAttachedToWindow &&
            it.usesFeedCollapseGeometry
        }?.animatedNavigationLayout()?.takeIf { it.actionIndex == actionIndex && it.collapseProgress > 0f }
        if (bottom == null) {
            // Window exit can temporarily detach the source before this panel is hidden.
            if (actionIndex != null && !panel.hasWindowFocus()) return
            showExpanded(panel, searchWidth, searchHeight, envelope)
            return
        }

        val progress = bottom.collapseProgress
        val hasAction = bottom.actionSize > 0f
        val compactAction = if (hasAction) bar.feedCompactActionSize() else 0f
        val referenceLeft = barLeft + bar.bottomBarReferenceLeftOffset
        val dockLeft = referenceLeft + bottom.compactMainWidth + gap
        val dockRight = referenceLeft + bar.bottomBarReferenceWidth - (if (hasAction) compactAction + gap else 0f)
        val dockWidth = (dockRight - dockLeft).coerceAtMost(searchWidth.toFloat())
        val compactSideHeight = if (hasAction) compactAction else bottom.compactMainWidth
        val dockHeight = compactSideHeight
        if (dockHeight <= 0f || dockHeight > envelope || dockWidth < dockHeight) {
            showExpanded(panel, searchWidth, searchHeight, envelope)
            return
        }

        // Follow the bottom bar's eased fraction for the entire rectangle.
        // The panels may overlap in transit; their final edges keep the existing gap.
        val sideBottom = if (hasAction) bottom.actionBottomY(bar.height.toFloat()) else bottom.mainBottomY(bar.height.toFloat())
        val dockTop = barTop + sideBottom - dockHeight
        val width = mix(searchWidth.toFloat(), dockWidth, progress).toInt()
        val height = mix(searchHeight.toFloat(), dockHeight, progress).roundToInt()
        val left = mix(searchLeft.toFloat(), (dockLeft + dockRight - dockWidth) / 2f, progress).roundToInt()
        val top = mix(searchTop.toFloat(), dockTop, progress).roundToInt()
        present(panel, searchWidth, width, height, (left - searchLeft).toFloat(), (top - searchTop).toFloat(), progress)
    }

    private fun showExpanded(panel: GlassHostLayout, width: Int, height: Int, envelope: Int) {
        if (height == envelope) reset(panel)
        else present(panel, width, width, height, 0f, 0f, 0f)
    }

    private fun present(panel: GlassHostLayout, searchWidth: Int, width: Int, height: Int,
        dx: Float, dy: Float, progress: Float) {
        val moved = panel.translationX != dx || panel.translationY != dy
        if (moved) {
            panel.translationX = dx
            panel.translationY = dy
        }
        val previous = layout
        if (this.width == width && this.height == height && previous?.collapseProgress == progress) {
            // The retained scene is recorded in the new panel coordinates.
            if (moved) panel.invalidate()
            return
        }
        bounds.set(0f, 0f, width.toFloat(), height.toFloat())
        panel.pivotX = bounds.centerX()
        panel.pivotY = bounds.centerY()
        layout = AdapterBarLayout(bounds.width(), searchWidth.toFloat(), 0f, -1, slots,
            localMainOptics = true, collapseProgress = progress, mainHeight = bounds.height(),
            anchoredMainBottom = bounds.height())
        panel.refreshAnimatedBarGeometry()
    }

    fun touch(host: View, event: MotionEvent, feedback: BilibiliSearchFeedback): Boolean? {
        val local = bounds.takeUnless { it.isEmpty }
        if (local != null && event.actionMasked == MotionEvent.ACTION_DOWN && !local.contains(event.x, event.y)) return false
        feedback.touch(host, event, localBounds = local)
        return null
    }

    fun reset(panel: GlassHostLayout?) {
        if (layout == null) return
        layout = null
        bounds.setEmpty()
        if (panel == null) return
        panel.resetPivot()
        panel.translationX = 0f
        panel.translationY = 0f
        panel.refreshAnimatedBarGeometry()
    }

    private fun mix(start: Float, end: Float, fraction: Float) = start + (end - start) * fraction

    private companion object {
        val slots = listOf(0)
    }
}
