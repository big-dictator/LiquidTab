package io.github.offlineglass.hook.adapters.mihome

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.localizeNavigationLabel

/** Mi Home's APK-owned icon views and labels, drawn without scaling its native row. */
internal class MiHomeNavigationState : AppNavigationState {
    private var bar: MiHomeBar? = null
    private var tintAnimator: android.animation.ValueAnimator? = null
    private var tintTarget: Float? = null
    private var tintFraction = 1f

    override fun surfaceTintFraction(): Float = tintFraction
    override val appliesPageTintToSolidFill = true
    override fun panelShadowOpacity(): Float =
        HOME_SHADOW_OPACITY + (1f - HOME_SHADOW_OPACITY) * tintFraction

    private fun updatePageTint(host: View, nativeIndex: Int) {
        val target = if (nativeIndex == 0) 0f else 1f
        if (tintTarget == target) return
        val initial = tintTarget == null
        tintTarget = target
        tintAnimator?.cancel()
        tintAnimator = null
        if (initial || tintFraction == target) {
            applyPageTint(host, target)
            return
        }
        tintAnimator = android.animation.ValueAnimator.ofFloat(tintFraction, target).apply {
            duration = 220L
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener {
                applyPageTint(host, it.animatedValue as Float)
            }
            start()
        }
    }

    private fun applyPageTint(host: View, fraction: Float) {
        tintFraction = fraction
        host.invalidateOutline()
        host.invalidate()
    }
    private var observedRoot: View? = null
    private var editor: MiHomeDeviceEditor? = null
    private var editorLayoutChanged = true
    private val editorLayout = android.view.ViewTreeObserver.OnGlobalLayoutListener {
        editorLayoutChanged = true
    }

    private fun observeEditor(root: View) {
        if (observedRoot === root) return
        stopObservingEditor()
        observedRoot = root
        root.viewTreeObserver.addOnGlobalLayoutListener(editorLayout)
    }

    private fun stopObservingEditor() {
        observedRoot?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(editorLayout)
        observedRoot = null
        editor = null
        editorLayoutChanged = true
    }
    private val edgeMask = android.graphics.Path()
    private val edgeBounds = RectF()
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        blendMode = android.graphics.BlendMode.DST_OUT
    }

    override fun drawSelectionBackdrop(
        canvas: Canvas, path: android.graphics.Path, selectedIndex: Int, drawContent: () -> Unit,
    ): Boolean {
        if (selectedIndex != 0) return false
        path.computeBounds(edgeBounds, true)
        edgeBounds.inset(-1f, -1f)
        edgeMask.set(path)
        edgeMask.fillType = android.graphics.Path.FillType.INVERSE_WINDING
        // Erase outside with fractional coverage rather than hard-clipping the RenderNode.
        val layer = canvas.saveLayer(edgeBounds, null)
        try {
            drawContent()
            canvas.drawPath(edgeMask, edgePaint)
        } finally {
            canvas.restoreToCount(layer)
        }
        return true
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }

    override fun onHostPreDraw(
        host: View, source: ViewGroup?, selected: () -> Int, enabled: Boolean,
         density: Float, barHeightPx: Int,
        surfaceColor: () -> Int,
    ) {
        if (bar?.source !== source || bar?.isCurrent() != true) {
            bar = source?.let(MiHomeBar::bind)
        }
        bar?.selectedIndex()?.let { updatePageTint(host, it) }
    }

    override fun suppressNativeChrome(source: ViewGroup?) {
        val binding = bar?.takeIf { it.source === source && it.isCurrent() } ?: return
        binding.source.alpha = 0f
    }

    override fun onHostDetached() = dispose()

    override fun dispose() {
        stopObservingEditor()
        tintAnimator?.cancel()
        tintAnimator = null
        tintTarget = null
        tintFraction = 1f
        bar = null
    }

    override fun adjustFloatingActions(host: View, source: ViewGroup?) {
        (host as? io.github.offlineglass.hook.GlassHostLayout)?.adjustMiHomeBottomActions()
    }

    // Runs on the root pre-draw even while the bar is GONE; no stale host or visibility timer.
    override fun hostPageAllowsNavigation(
        host: io.github.offlineglass.hook.GlassHostLayout, root: View?,
    ): Boolean {
        val window = root ?: return true
        observeEditor(window)
        if (editorLayoutChanged || editor?.isVisible() == false) {
            editorLayoutChanged = false
            editor = MiHomeDeviceEditor.find(window)
        }
        return editor?.isVisible() != true
    }


    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        val binding = bar?.takeIf { it.source === source && it.isCurrent() } ?: return false
        val tab = binding.tabs.getOrNull(index)?.view ?: return false
        // The native item listener handles both switching and tapping the current tab again.
        if (!tab.isEnabled || !tab.performClick()) return false
        host.postInvalidateOnAnimation()
        return true
    }

    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? {
        val binding = bar?.takeIf { it.source === source && it.isCurrent() } ?: return null
        return binding.selectedIndex()
    }

    override fun glasmioArtworkAccent(index: Int, dark: Boolean): Int? {
        val current = bar?.takeIf { it.isCurrent() } ?: return null
        val tab = current.tabs.getOrNull(current.selectedIndex() ?: return null) ?: return null
        val tint = tab.icon.imageTintList
        return tint?.getColorForState(tab.icon.drawableState, tint.defaultColor) ?: tab.label.currentTextColor
    }

    override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
        if (frame.slotCount !in 4..5) return
        val iconSize = 26f * 1.265f * frame.density
        val iconCenterY = if (frame.iconOnly) frame.height / 2f else 20f * frame.density
        val labelBaseline = 45.5f * frame.density
        val horizontalPadding = 4f * frame.density
        val labels = if (frame.slotCount == 4) LABELS_FOUR else LABELS_FIVE
        val normalColor = if (frame.darkGlass) 0xFFE5E5E5.toInt() else 0xFF8A8A8A.toInt()
        labelPaint.textSize = 11f * frame.scaledDensity
        frame.enabledIndices.forEachIndexed { visualIndex, index ->
            val item = bar?.tabs?.getOrNull(index)
            val centerX = horizontalPadding + (visualIndex + .5f) * frame.slotWidth
            canvas.save(); canvas.scale(frame.iconScale * frame.extraScale, frame.iconScale * frame.extraScale,
                centerX, frame.height / 2f)
            val icon = item?.icon?.takeIf { it.width > 0 && it.height > 0 }
            if (icon != null) {
                val destination = RectF(centerX - iconSize / 2f, iconCenterY - iconSize / 2f,
                    centerX + iconSize / 2f, iconCenterY + iconSize / 2f)
                val save = canvas.save(); canvas.translate(destination.left, destination.top)
                canvas.scale(destination.width() / icon.width.coerceAtLeast(1),
                    destination.height() / icon.height.coerceAtLeast(1))
                val alpha = icon.alpha
                try {
                    icon.alpha = 1f
                    icon.draw(canvas)
                } finally {
                    icon.alpha = alpha
                    canvas.restoreToCount(save)
                }
            }
            val text = item?.label
            val label = text?.text?.toString()?.trim().orEmpty().ifEmpty { labels.getOrElse(index) { "" } }
            labelPaint.color = text?.currentTextColor ?: if (index == frame.selectedIndex) 0xFF2587E8.toInt() else normalColor
            if (!frame.iconOnly || icon == null) canvas.drawText(frame.localizeNavigationLabel(label), centerX, labelBaseline, labelPaint)
            canvas.restore()
        }
    }

    private companion object {
        const val HOME_SHADOW_OPACITY = 0.15f
        val LABELS_FOUR = arrayOf("米家", "智能", "产品", "我的")
        val LABELS_FIVE = arrayOf("米家", "智能", "产品", "商城", "我的")
    }
}
