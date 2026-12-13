package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.Matrix
import android.graphics.RectF
import android.view.View
import android.widget.ImageView
import kotlin.math.roundToInt

/** The already configured lens in the coordinate system that the native preview replays. */
internal data class AssistantDragMaterial(
    private val bounds: RectF, private val radius: Float, private val smoothing: Float,
    private val sourceWidth: Int, private val sourceHeight: Int,
) {
    fun geometry(image: ImageView, bitmap: Boolean): AssistantDesktopWidgetEffect.Geometry? {
        val matrix = Matrix()
        if (bitmap) {
            // ImageView draws the bitmap drawable through its image matrix. Direct page.draw()
            // bypasses ImageView's drawable scaling and padding.
            val drawable = image.drawable ?: return null
            val dst = RectF(drawable.bounds)
            if (dst.isEmpty) return null
            matrix.setRectToRect(RectF(0f, 0f, sourceWidth.toFloat(), sourceHeight.toFloat()), dst, Matrix.ScaleToFit.FILL)
            matrix.postConcat(image.imageMatrix)
            matrix.postTranslate(image.paddingLeft.toFloat(), image.paddingTop.toFloat())
        }
        matrix.postTranslate(-image.scrollX.toFloat(), -image.scrollY.toFloat())
        matrix.postConcat(image.matrix)
        matrix.postTranslate(image.left.toFloat(), image.top.toFloat())
        if (!matrix.rectStaysRect()) return null
        val dst = RectF(bounds)
        matrix.mapRect(dst)
        if (dst.isEmpty) return null
        return AssistantDesktopWidgetEffect.Geometry(dst.left.roundToInt(), dst.top.roundToInt(),
            dst.right.roundToInt(), dst.bottom.roundToInt(), matrix.mapRadius(radius), smoothing)
    }

    companion object {
        fun capture(layer: View, shape: AssistantDesktopWidgetEffect.Geometry, source: View): AssistantDragMaterial? {
            if (source.width <= 0 || source.height <= 0 || layer.rootView !== source.rootView) return null
            // Walk only the source's own widget branch. Ancestor page rotation/scale cancels
            // out, including a stack page that is already rotated on the overlay.
            val matrix = Matrix()
            var node = layer
            while (node !== source) {
                val parent = node.parent as? View ?: return null
                matrix.postConcat(node.matrix)
                matrix.postTranslate((node.left - parent.scrollX).toFloat(), (node.top - parent.scrollY).toFloat())
                node = parent
            }
            if (!matrix.rectStaysRect()) return null
            val rect = RectF(shape.left.toFloat(), shape.top.toFloat(), shape.right.toFloat(), shape.bottom.toFloat())
            matrix.mapRect(rect)
            val radius = matrix.mapRadius(shape.radius)
            if (!radius.isFinite() || !rect.intersect(0f, 0f, source.width.toFloat(), source.height.toFloat())) return null
            return AssistantDragMaterial(rect, radius, shape.smoothing, source.width, source.height)
        }
    }
}
