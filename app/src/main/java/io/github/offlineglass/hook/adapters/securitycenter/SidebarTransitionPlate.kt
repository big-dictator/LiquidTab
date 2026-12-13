package io.github.offlineglass.hook.adapters.securitycenter

import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.RelativeLayout

/** One backdrop behind the two native layers when their crossfade uses the same geometry. */
internal class SidebarTransitionPlate(
    private val parent: FrameLayout,
    private val panel: RelativeLayout,
    private val dock: View,
    private val preview: View,
    private val sampler: SidebarBackdropScale,
    private val prepare: (View) -> Boolean,
    private val onShared: () -> Unit,
) : ViewTreeObserver.OnPreDrawListener {
    private val contour = Rect()
    private val previewContour = Rect()
    private val contourCheck = Rect()
    private val outline = Outline()
    private val previewOutline = Outline()
    private val localBounds = RectF()
    private val transform = Matrix()
    private val appliedTransform = Matrix()
    private var radius = -1f
    private var shared = false
    private var closed = false
    private val view = View(panel.context).apply {
        alpha = 0f
        clipToOutline = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (!contour.isEmpty && radius >= 0f) outline.setRoundRect(contour, radius)
            }
        }
    }

    fun attach(): Boolean {
        if (panel.parent !== parent || !panel.isAttachedToWindow) return false
        parent.addView(view, parent.indexOfChild(panel),
            FrameLayout.LayoutParams(0, 0))
        return try {
            sampler.attach(view, panel, plate = true)
            if (sampler.owns(view)) {
                panel.viewTreeObserver.addOnPreDrawListener(this)
                true
            } else {
                parent.removeView(view)
                false
            }
        } catch (e: Exception) {
            close()
            false
        }
    }

    override fun onPreDraw(): Boolean {
        if (dock.parent !== panel || preview.parent !== panel || panel.parent !== parent ||
            !dock.isShown || !preview.isShown || panel.alpha != 1f ||
            dock.alpha <= 0f || dock.alpha > 1f || preview.alpha <= 0f || preview.alpha > 1f ||
            !sameGeometry() || !prepare(view)
        ) {
            clear()
            return true
        }

        if (view.width != dock.width || view.height != dock.height) view.layout(0, 0, dock.width, dock.height)
        transform.set(panel.matrix)
        transform.preTranslate((dock.left - panel.scrollX).toFloat(), (dock.top - panel.scrollY).toFloat())
        transform.preConcat(dock.matrix)
        transform.postTranslate(panel.left.toFloat(), panel.top.toFloat())
        if (transform != appliedTransform) {
            appliedTransform.set(transform)
            view.animationMatrix = transform
        }
        view.alpha = dock.alpha + preview.alpha * (1f - dock.alpha)
        if (!shared) {
            sampler.useSharedPlate(dock, true)
            sampler.useSharedPlate(preview, true)
            shared = true
            onShared()
        }
        return true
    }

    private fun sameGeometry(): Boolean {
        if (dock.left != preview.left || dock.top != preview.top || dock.width != preview.width ||
            dock.height != preview.height || dock.matrix != preview.matrix ||
            dock.clipBounds != null || preview.clipBounds != null ||
            !transparentBackground(dock) || !transparentBackground(preview)
        ) return false
        outline.setEmpty()
        previewOutline.setEmpty()
        dock.outlineProvider?.getOutline(dock, outline)
        preview.outlineProvider?.getOutline(preview, previewOutline)
        if (!outline.getRect(previewContour) || previewContour.isEmpty ||
            !previewOutline.getRect(contourCheck) || contourCheck != previewContour ||
            outline.radius < 0f || previewOutline.radius != outline.radius
        ) return false
        localBounds.set(0f, 0f, dock.width.toFloat(), dock.height.toFloat())
        if (!dock.matrix.mapRect(localBounds)) return false
        localBounds.offset((dock.left - panel.scrollX).toFloat(), (dock.top - panel.scrollY).toFloat())
        if (panel.clipChildren && (localBounds.left < 0 || localBounds.top < 0 ||
                localBounds.right > panel.width || localBounds.bottom > panel.height)) return false
        if (panel.clipToPadding && (localBounds.left < panel.paddingLeft || localBounds.top < panel.paddingTop ||
                localBounds.right > panel.width - panel.paddingRight ||
                localBounds.bottom > panel.height - panel.paddingBottom)) return false
        if (contour != previewContour || radius != outline.radius) {
            contour.set(previewContour)
            radius = outline.radius
            view.invalidateOutline()
        }
        return true
    }

    private fun transparentBackground(host: View): Boolean {
        val bg = host.background ?: return true
        return bg is ColorDrawable && bg.alpha == 0
    }

    private fun clear() {
        if (!shared) return
        sampler.useSharedPlate(dock, false)
        sampler.useSharedPlate(preview, false)
        view.alpha = 0f
        shared = false
    }

    fun close() {
        if (closed) return
        closed = true
        panel.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        clear()
        sampler.detach(view)
        // A child may call this during the parent's detach traversal.
        Handler(Looper.getMainLooper()).post {
            if (view.parent === parent) parent.removeView(view)
        }
    }
}
