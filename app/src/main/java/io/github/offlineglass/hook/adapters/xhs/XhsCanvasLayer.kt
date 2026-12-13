package io.github.offlineglass.hook.adapters.xhs

import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay

/**
 * Keep the Compose renderer attached to the window, outside the native child
 * list. The overlay itself paints nothing. The same Drawable/onDraw callback
 * as the other materials composites the renderer below the original artwork.
 */
internal class XhsCanvasLayer(private val owner: ViewGroup) :
    FrameLayout(owner.context), AdapterOwnedOverlay, ViewTreeObserver.OnPreDrawListener {

    private var painting = false
    private var mounted = false

    init {
        clipChildren = false
        clipToPadding = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        isTransitionGroup = false
    }

    fun mount(renderer: View) {
        addView(renderer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        mounted = true
        owner.overlay.add(this)
        fitOwner()
    }

    fun unmount(renderer: View) {
        mounted = false
        owner.overlay.remove(this)
        removeView(renderer)
        owner.invalidate()
    }

    private fun fitOwner() {
        val w = owner.width
        val h = owner.height
        if (!mounted || w <= 0 || h <= 0 || (w == width && h == height && !isLayoutRequested)) return
        measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        layout(0, 0, w, h)
        owner.invalidate()
    }

    override fun onPreDraw(): Boolean {
        fitOwner()
        return true
    }

    override fun onDescendantInvalidated(child: View, target: View) {
        // The display list belongs to the native plate, not to the overlay.
        if (mounted && !painting) owner.invalidate()
        super.onDescendantInvalidated(child, target)
    }

    override fun dispatchDraw(canvas: Canvas) = Unit

    fun paintInto(canvas: Canvas) {
        if (!mounted || painting || width == 0 || height == 0) return
        val save = canvas.save()
        painting = true
        try {
            super.dispatchDraw(canvas)
        } finally {
            painting = false
            canvas.restoreToCount(save)
        }
    }
}
