package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.Outline
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewOutlineProvider

/** Follows the card's native clipping owner through reparenting and RemoteViews updates. */
internal class AssistantWidgetContour(private val native: ViewOutlineProvider) : ViewOutlineProvider() {
    internal fun nativeProvider() = native
    private val bounds = Rect()
    private val pathBounds = Rect()
    private val shape = Path()
    private val corners = AssistantDesktopWidgetCurve()
    private val rect = RectF()
    private var radiusScale = 1f
    private var curveStrength = 1f
    private var pathRadius = Float.NaN
    private var usesContinuousPath = false

    fun configure(radiusPercent: Float, curvePercent: Float): Boolean {
        val scale = radiusPercent / 100f
        val curve = (curvePercent / 100f).coerceIn(0f, 2f)
        if (radiusScale == scale && curveStrength == curve) return false
        if (curveStrength != curve) pathRadius = Float.NaN
        radiusScale = scale
        curveStrength = curve
        return true
    }

    override fun getOutline(view: View, outline: Outline) {
        usesContinuousPath = false
        val radius = readRadius(view, outline)
        if (!radius.isFinite()) return
        val alpha = outline.alpha
        if (radius == 0f || curveStrength == 0f) {
            outline.setRoundRect(bounds, radius)
        } else {
            if (pathBounds != bounds || pathRadius != radius) {
                pathBounds.set(bounds)
                pathRadius = radius
                rect.set(bounds)
                corners.setPath(shape, rect, radius, curveStrength)
            }
            outline.setPath(shape)
            usesContinuousPath = true
        }
        outline.alpha = alpha
    }

    fun restore(view: View) {
        if (view.outlineProvider === this) view.outlineProvider = native
    }

    internal fun opticalGeometry(view: View, outline: Outline): AssistantDesktopWidgetEffect.Geometry? {
        val radius = readRadius(view, outline)
        if (!radius.isFinite()) return null
        return AssistantDesktopWidgetEffect.Geometry(bounds.left, bounds.top, bounds.right, bounds.bottom,
            radius, if (radius == 0f) 0f else curveStrength)
    }

    private fun readRadius(view: View, outline: Outline): Float {
        outline.setEmpty()
        native.getOutline(view, outline)
        val radius = outline.radius
        if (!outline.getRect(bounds) || bounds.isEmpty || !radius.isFinite() || radius < 0f) return Float.NaN
        return (radius * radiusScale).coerceIn(0f, minOf(bounds.width(), bounds.height()) / 2f)
    }

    fun copyShape(view: View, outline: Outline, out: Path): Boolean {
        outline.setEmpty()
        getOutline(view, outline)
        if (outline.getRect(bounds) && !bounds.isEmpty) {
            val radius = outline.radius.coerceAtLeast(0f)
            rect.set(bounds)
            out.rewind()
            out.addRoundRect(rect, radius, radius, Path.Direction.CW)
            return true
        }
        // A continuous path is available only when this outline calculation produced it.
        if (outline.isEmpty || !usesContinuousPath) return false
        out.set(shape)
        return true
    }

    fun radiusFor(view: View, outline: Outline): Float {
        outline.setEmpty()
        native.getOutline(view, outline)
        return outline.radius.takeIf { it.isFinite() && it > 0f }?.times(radiusScale) ?: 0f
    }
}
