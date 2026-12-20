package io.github.offlineglass.hook.adapters.xhs

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.offlineglass.hook.glasmio.GlasmioButton
import io.github.offlineglass.hook.glasmio.GlasmioButtons
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.hook.adapters.setGlasmioContour
import io.github.offlineglass.rendering.GlassEdgeHighlight

// One scene for the whole row. Keep native touch, accessibility and live counts above it.
internal class XhsNoteButtons(
    private val row: ViewGroup,
    private val plate: android.view.View? = null,
    private val gutter: Int = 0,
    private val paintScene: (Canvas) -> Unit) :
    FrameLayout(row.context), AdapterOwnedOverlay {
    override fun dispatchTouchEvent(event: MotionEvent) = false
    private var glass: XhsGlasmio? = null
    private val rim = if (plate != null && gutter > 0) PlateRim(resources.displayMetrics.density) else null

    // Isolated video and editor plates have a single capsule. The sampled edge
    // can lose its outside pixel or retain a dark fringe at tangent points.
    // Replace only this narrow band, keeping the optical face and outer shadow.
    private class PlateRim(density: Float) {
        private val band = Path()
        private val edge = RectF()
        private val contour = Path()
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = GlassEdgeHighlight.BLACK_HAIRLINE_STROKE_DP * .5f * density
            color = android.graphics.Color.BLACK
        }
        private var lastWidth = 0
        private var lastHeight = 0
        fun clip(canvas: Canvas, width: Int, height: Int, gutter: Int) {
            if (lastWidth != width || lastHeight != height) {
                lastWidth = width
                lastHeight = height
                val margin = gutter.toFloat()
                val trim = maxOf(1f, stroke.strokeWidth) + .5f
                edge.set(margin, margin, width - margin, height - margin)
                val r = minOf(edge.width(), edge.height()) * .5f
                edge.inset(-trim, -trim)
                band.setGlasmioContour(edge, r + trim)
                band.fillType = Path.FillType.EVEN_ODD
                edge.inset(2f * trim, 2f * trim)
                contour.setGlasmioContour(edge, r - trim)
                band.addPath(contour)
                edge.inset(-stroke.strokeWidth * .5f, -stroke.strokeWidth * .5f)
                contour.setGlasmioContour(edge, r - trim + stroke.strokeWidth * .5f)
            }
            canvas.clipOutPath(band)
        }
        fun draw(canvas: Canvas, dark: Boolean) {
            stroke.alpha = if (dark) 78 else GlassEdgeHighlight.LIGHT_BLACK_HAIRLINE_ALPHA
            canvas.drawPath(contour, stroke)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        val outline = rim
        if (outline == null || glass == null || minOf(width, height) <= gutter * 2 + 4) {
            super.dispatchDraw(canvas)
            return
        }
        val save = canvas.save()
        outline.clip(canvas, width, height, gutter)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
        outline.draw(canvas, glass?.isDarkTheme == true)
    }
    private fun bind(buttons: List<GlasmioButton>, dirty: Boolean) {
        val target = if (plate == null) row else this
        if (target.width <= 0 || target.height <= 0) return
        val current = glass
        if (current == null) {
            if (buttons.none { !it.bounds.isEmpty }) return
            glass = XhsGlasmio(target, paintScene, {}, buttons = GlasmioButtons(buttons))
        } else {
            current.buttons?.update(buttons)
            current.sceneReady(true, 0L, dirty)
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        clipChildren = false
        // Empty native plates must remain childless for subsequent binding checks.
        if (plate === row) row.overlay.add(this)
        else if (plate != null) row.addView(this, 0, ViewGroup.LayoutParams(0, 0))
    }
    fun sync(buttons: List<GlasmioButton>, dirty: Boolean) {
        if (plate == null) return bind(buttons, dirty)
        val anchor = plate
        val sibling = anchor !== row
        val x = (if (sibling) anchor.left else 0) - gutter
        val y = (if (sibling) anchor.top else 0) - gutter
        val w = anchor.width + 2 * gutter
        val h = anchor.height + 2 * gutter
        if (sibling) {
            translationX = anchor.translationX
            translationY = anchor.translationY
            alpha = anchor.alpha
        }
        if (width != w || height != h || isLayoutRequested || left != x || top != y) {
            measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            layout(x, y, x + w, y + h)
        }
        bind(buttons, dirty)
    }
    fun drawMaterial(canvas: Canvas) { glass?.drawMaterial(canvas) }
    fun refreshScene() { glass?.sceneReady(true, 0L, true) }
    fun release() {
        glass?.dispose()
        glass = null
        if (plate === row) row.overlay.remove(this) else if (plate != null) row.removeView(this)
    }
}
