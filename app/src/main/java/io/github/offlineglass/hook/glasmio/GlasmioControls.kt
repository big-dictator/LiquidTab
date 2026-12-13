package io.github.offlineglass.hook.glasmio

import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.RenderNode
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.graphics.Color
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.hook.adapters.xhs.XhsGlassFace

/** Non-ViewGroup controls and native Compose draw nodes retain their original drawing order.
 * Never insert children into a target layout. Only the original draw pass paints the material. */
internal class GlasmioControls : View.OnAttachStateChangeListener {
    private var mount: Mount? = null
    private var glass: GlasmioPanel? = null
    private var node: RenderNode? = null
    private var dx = 0f
    private var dy = 0f
    private var percent = Float.NaN
    // A nested renderer can cache its own drawing independently of its View.
    // Consume overlay damage separately so it cannot schedule itself forever.
    fun prepareEmbeddedFrame(target: View): Boolean {
        val owner = mount ?: return false
        if (owner.target !== target || !target.isShown) return false
        val internal = owner.pendingDraw
        owner.pendingDraw = false
        if (!target.isDirty && !internal) return false
        if (!internal) {
            // This traversal is already repainting the embedded control.
            // Its synchronous texture invalidation must not queue another one.
            owner.refreshing = true
            try { glass?.refreshTexture() } finally { owner.refreshing = false }
        }
        return true
    }

    private class Mount(val target: View, val group: ViewGroup) : FrameLayout(target.context), AdapterOwnedOverlay {
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isTransitionGroup = false
        }
        var painting = false
        var pendingDraw = false
        var refreshing = false
        override fun onDescendantInvalidated(child: View, source: View) {
            if (refreshing) return
            if (!painting && !pendingDraw) {
                pendingDraw = true
                target.invalidate()
            }
            super.onDescendantInvalidated(child, source)
        }
        override fun dispatchDraw(canvas: Canvas) = Unit
    }

    fun draw(target: View, canvas: Canvas, config: GlassConfig, dark: Boolean,
             input: RenderNode?, x: Float, y: Float, w: Int, h: Int,
             boxes: Array<RectF>? = null, tint: Int? = null, signature: Long = 0L, contour: androidx.compose.ui.graphics.Shape? = null,
             pageTint: Float = 1f): Boolean {
        if (!config.glassmioEnabled || !config.liquidGlassEnabled || config.solidBarEnabled) {
            release()
            return false
        }
        if (!target.isAttachedToWindow || !canvas.isHardwareAccelerated || w <= 0 || h <= 0) return false
        val group = target as? ViewGroup ?: target.parent as? ViewGroup ?: return false
        if (mount?.target !== target || mount?.group !== group) release()
        val changed = input !== node || x != dx || y != dy
        node = input
        dx = x
        dy = y
        val owner = mount ?: Mount(target, group).also {
            mount = it
            group.overlay.add(it)
            target.addOnAttachStateChangeListener(this)
        }
        if (owner.width != w || owner.height != h) {
            owner.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            owner.layout(0, 0, w, h)
        }
        val panel = glass ?: GlasmioPanel(owner, dark, drawScene = { c ->
            c.drawColor(if (glass?.dark == true) 0xff17171a.toInt() else android.graphics.Color.WHITE)
            node?.takeIf { it.hasDisplayList() }?.let {
                c.translate(dx, dy)
                c.drawRenderNode(it)
            }
        }).also { glass = it }
        panel.setTheme(dark)
        panel.pageTint = pageTint.coerceIn(0f, 1f)
        panel.button(contour = contour)
        if (percent != config.glasmioTransparency) {
            percent = config.glasmioTransparency
            XhsGlassFace.commit(percent)
        }
        if (boxes != null || tint != null) {
            val bounds = boxes ?: arrayOf(RectF(0f, 0f, w.toFloat(), h.toFloat()))
            val next = bounds.mapIndexed { i, rect ->
                GlasmioButton(RectF(rect), 1f, if (i == bounds.lastIndex && tint != null) Color(tint) else null, true)
            }
            panel.buttons?.update(next) ?: run { panel.buttons = GlasmioButtons(next) }
        } else panel.buttons = null
        panel.sceneReady(input?.hasDisplayList() == true, signature, changed)
        owner.pendingDraw = false
        owner.painting = true
        try { panel.drawMaterial(canvas) } finally { owner.painting = false }
        return true
    }
    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) = release()
    fun release() {
        glass?.dispose()
        glass = null
        node = null
        mount?.let {
            it.target.removeOnAttachStateChangeListener(this)
            it.group.overlay.remove(it)
        }
        mount = null
        percent = Float.NaN
    }
}
