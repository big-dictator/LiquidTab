package io.github.offlineglass.hook.glasmio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RenderNode
import android.view.SurfaceView
import android.view.View
import android.webkit.WebView
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import java.lang.ref.WeakReference

/** The adapter supplies its own disjoint page roots. Never draw the window or
 * ask a native view to run its drawing code again from a glass overlay. */
internal class EdgeBlurBackdrop(private val bottomEdge: Boolean = false) {
    private class Input(view: View) {
        val source = WeakReference(view)
        val matrix = Matrix()
    }

    private val inputs = ArrayList<Input>()
    private var retainedScene: RenderNode? = null
    private val retainedTransform = Matrix()
    private val location = IntArray(2)
    private val inverse = Matrix()
    private val transform = Matrix()
    private var revision = -1L
    private var filtered: RenderNode? = null
    private var effectReady = false
    private var retry = false
    private var reported = false

    fun clear(): Boolean {
        if (inputs.isEmpty() && filtered == null && retainedScene == null) return false
        retainedScene = null
        inputs.clear()
        filtered?.discardDisplayList()
        filtered = null
        retry = false
        return true
    }

    /** Compose and isolated web pages already supply a safe retained page node. */
    fun syncRetained(owner: View, node: RenderNode?, toScreen: Matrix?): Boolean {
        if (node == null || toScreen == null || !node.hasDisplayList()) return clear()
        owner.getLocationOnScreen(location)
        transform.set(toScreen)
        transform.postTranslate(-location[0].toFloat(), -location[1].toFloat())
        if (retainedScene === node && retainedTransform == transform) return false
        inputs.clear()
        retainedScene = node
        retainedTransform.set(transform)
        retry = false
        return true
    }

    /** Called by the existing page observer, including for solid and frosted bars. */
    fun sync(owner: View, source: View?, layers: List<View>? = null): Boolean {
        if ((source == null && layers.isNullOrEmpty()) || !owner.isAttachedToWindow) return clear()
        val replacingRetained = retainedScene != null
        retainedScene = null
        inverse.reset()
        owner.transformMatrixToGlobal(inverse)
        if (!inverse.invert(inverse)) return clear()
        val current = SurfaceSafeScene.revision()
        var changed = replacingRetained || revision != current
        revision = current
        var count = 0
        for (i in 0 until (layers?.size ?: 1)) {
            val v = layers?.get(i) ?: source ?: continue
            if (v is GlassHostLayout || v is AdapterOwnedOverlay || v is SurfaceView || (v is WebView && (v !== source || v.layerType != View.LAYER_TYPE_HARDWARE)) ||
                !v.isShown || v.alpha <= 0f || v.rootView !== owner.rootView) continue
            val parent = v.parent as? View ?: continue
            // A root containing this overlay would create a cycle in HWUI.
            var ancestor: View? = owner
            while (ancestor != null && ancestor !== v) ancestor = ancestor.parent as? View
            if (ancestor != null) continue
            var input = inputs.getOrNull(count)
            if (input == null || input.source.get() !== v) {
                input = Input(v)
                if (count == inputs.size) inputs.add(input) else inputs[count] = input
                changed = true
            }
            // A retained child node already includes its own position and matrix.
            transform.reset()
            parent.transformMatrixToGlobal(transform)
            transform.preTranslate(-parent.scrollX.toFloat(), -parent.scrollY.toFloat())
            transform.setConcat(inverse, transform)
            if (transform != input.matrix) {
                input.matrix.set(transform)
                changed = true
            }
            if (v.isDirty || retry && SurfaceSafeScene.retained(v) != null) changed = true
            count++
        }
        if (count == 0) return clear()
        while (inputs.size > count) { inputs.removeAt(inputs.lastIndex); changed = true }
        return changed
    }

    fun draw(canvas: Canvas, owner: View, bounds: Rect, alpha: Float = 1f): Boolean {
        val retainedPage = retainedScene
        if (bounds.isEmpty || !canvas.isHardwareAccelerated ||
            (retainedPage == null && (inputs.isEmpty() || !SurfaceSafeScene.canReplay()))) return false
        // Match Glasmio's half-resolution sampling, with a full-size output.
        val w = (bounds.width() + 1) / 2
        val h = (bounds.height() + 1) / 2
        val node = filtered ?: RenderNode("LiquidTabEdgeBlur").also { filtered = it }
        if (node.width != w || node.height != h) {
            node.setPosition(0, 0, w, h)
            val effect = owner.edgeGradientEffect(w, h, .5f, bottomEdge)
            node.setRenderEffect(effect)
            effectReady = effect != null
        }
        if (!effectReady) return false
        val sx = w.toFloat() / bounds.width()
        val sy = h.toFloat() / bounds.height()
        var recorded = false
        try {
            val paths = if (retainedPage == null) SurfaceSafeScene.paths(owner) else null
            val c = node.beginRecording(w, h)
            try {
                c.scale(sx, sy)
                c.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                if (retainedPage != null && retainedPage.hasDisplayList()) {
                    c.concat(retainedTransform)
                    c.drawRenderNode(retainedPage)
                    recorded = true
                }
                for (i in inputs.indices) {
                    val input = inputs[i]
                    val v = input.source.get() ?: continue
                    if (!v.isAttachedToWindow || v.rootView !== owner.rootView) continue
                    val retained = SurfaceSafeScene.retained(v) ?: continue
                    val save = c.save()
                    c.concat(input.matrix)
                    SurfaceSafeScene.draw(c, v, retained, paths)
                    c.restoreToCount(save)
                    recorded = true
                }
            } finally { node.endRecording() }
        } catch (failure: Exception) {
            if (!reported) android.util.Log.w("LiquidTabEdgeBlur", "Page replay unavailable", failure)
            reported = true
            return false
        }
        if (!recorded) {
            if (!retry) owner.postInvalidateOnAnimation()
            retry = true
            return false
        }
        retry = false
        node.alpha = alpha.coerceIn(0f, 1f)
        val save = canvas.save()
        canvas.clipRect(bounds)
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(1f / sx, 1f / sy)
        canvas.drawRenderNode(node)
        canvas.restoreToCount(save)
        return true
    }
}

/** Only blur the part of the visible status bar inside this content root. */
internal fun statusStripHeight(content: View, windowY: Int): Int {
    val bottom = content.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0
    return statusStripOverlap(bottom, windowY)
}

/** Source availability must not switch the selected material during a transition. */
internal open class TopGradientView(context: Context) : View(context), AdapterOwnedOverlay {
    private val blur = EdgeBlurBackdrop()
    private val area = Rect()
    private var progressive = false

    fun updateBlur(enabled: Boolean, source: View?, layers: List<View>? = null) {
        val changed = if (enabled) blur.sync(this, source, layers) else blur.clear()
        if (changed || progressive != enabled) invalidate()
        progressive = enabled
    }

    override fun draw(canvas: Canvas) {
        if (!progressive) return super.draw(canvas)
        area.set(0, 0, width, height)
        blur.draw(canvas, this, area)
    }

    override fun onDetachedFromWindow() {
        blur.clear()
        super.onDetachedFromWindow()
    }
}
