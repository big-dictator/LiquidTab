package io.github.offlineglass.hook.adapters.xhs

import android.graphics.Canvas
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.offlineglass.hook.glasmio.GlasmioButton
import io.github.offlineglass.hook.glasmio.GlasmioButtons
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay

// One scene for the whole row. Keep native touch, accessibility and live counts above it.
internal class XhsNoteButtons(
    private val row: ViewGroup,
    private val plate: android.view.View? = null,
    private val paintScene: (Canvas) -> Unit) :
    FrameLayout(row.context), AdapterOwnedOverlay {
    override fun dispatchTouchEvent(event: MotionEvent) = false
    private var glass: XhsGlasmio? = null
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
        val x = if (sibling) anchor.left else 0
        val y = if (sibling) anchor.top else 0
        if (sibling) {
            translationX = anchor.translationX
            translationY = anchor.translationY
            alpha = anchor.alpha
        }
        if (width != anchor.width || height != anchor.height || isLayoutRequested || left != x || top != y) {
            measure(MeasureSpec.makeMeasureSpec(anchor.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(anchor.height, MeasureSpec.EXACTLY))
            layout(x, y, x + anchor.width, y + anchor.height)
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
