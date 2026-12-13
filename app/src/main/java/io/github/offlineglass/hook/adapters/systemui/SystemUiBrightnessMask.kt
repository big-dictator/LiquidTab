package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Path
import android.graphics.Rect
import android.view.View
import java.lang.ref.WeakReference

/** Exclude exactly the progress shape published by the native brightness controller. */
internal class SystemUiBrightnessMask(view: View) {
    val fill = WeakReference(view)
    private val outline = Outline()
    private val bounds = Rect()
    private val previous = Rect()
    private val path = Path()
    private val matrix = Matrix()
    private var left = 0
    private var top = 0
    private var radius = Float.NaN

    fun update(): Boolean {
        val view = fill.get() ?: return false
        outline.setEmpty()
        if (view.isShown && view.alpha > 0f) view.outlineProvider?.getOutline(view, outline)
        if (!outline.getRect(bounds) || !bounds.intersect(0, 0, view.width, view.height)) bounds.setEmpty()
        val r = outline.radius.coerceAtLeast(0f)
        if (bounds == previous && radius == r && left == view.left && top == view.top && matrix == view.matrix) return false
        previous.set(bounds)
        radius = r
        left = view.left
        top = view.top
        matrix.set(view.matrix)
        path.rewind()
        if (!bounds.isEmpty) {
            path.addRoundRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
                r, r, Path.Direction.CW)
            path.transform(matrix)
            path.offset(left.toFloat(), top.toFloat())
        }
        return true
    }

    fun exclude(canvas: Canvas, view: View) {
        if (fill.get() !== view) return
        update()
        if (!path.isEmpty) canvas.clipOutPath(path)
    }
}
