package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewOutlineProvider
import io.github.offlineglass.hook.setBottomBarSquircle
import java.lang.ref.WeakReference

/** Native progress owns both its animated rectangle and the small radius of its leading edge. */
internal class SystemUiFillClip(host: View) {
    val host = WeakReference(host)
    private val native = Outline()
    val bounds = Rect()
    var radius = 0f
        private set
    private val backdrop = Path()
    private val edgeCoverage = SystemUiEdgeCoverage()
    private val fullBounds = RectF()
    private var fullWidth = -1
    private var fullHeight = -1
    private var fullRadius = -1f
    private var fullSmoothing = 0f

    fun backdrop(width: Int, height: Int, radius: Float, smoothing: Float): Path {
        val fitted = SystemUiMaterial.fittedRadius(width.toFloat(), height.toFloat(), radius)
        val smooth = when (smoothing) {
            0f, SystemUiGlass.GLASMIO_CURVE, SystemUiGlass.SHADE_MIUIX_CURVE, SystemUiGlass.SLIDER_CURVE -> smoothing
            else -> -if (smoothing.isFinite()) kotlin.math.abs(smoothing).coerceIn(.5f, 1f) else 1f
        }
        if (fullWidth != width || fullHeight != height || fullRadius != fitted || fullSmoothing != smooth) {
            fullWidth = width; fullHeight = height; fullRadius = fitted; fullSmoothing = smooth
            fullBounds.set(0f, 0f, width.toFloat(), height.toFloat())
            if (smooth == 0f) { backdrop.reset(); backdrop.addRoundRect(fullBounds, fitted, fitted, Path.Direction.CW) }
            else if (smooth == SystemUiGlass.GLASMIO_CURVE)
                SystemUiGlasmioCurve.setContour(backdrop, width.toFloat(), height.toFloat(), fitted)
            else if (smooth == SystemUiGlass.SHADE_MIUIX_CURVE || smooth == SystemUiGlass.SLIDER_CURVE)
                backdrop.set(SystemUiGlassCurve.contour(width.toFloat(), height.toFloat(), fitted, slider = smooth == SystemUiGlass.SLIDER_CURVE))
            else backdrop.setBottomBarSquircle(fullBounds, fitted, smooth)
        }
        return backdrop
    }

    fun clipBackdrop(canvas: Canvas, width: Int, height: Int, radius: Float, smoothing: Float) {
        val contour = backdrop(width, height, radius, smoothing)
        canvas.clipPath(contour)
        if ((smoothing == SystemUiGlass.SLIDER_CURVE || smoothing == SystemUiGlass.GLASMIO_CURVE) && radius > 0f)
            edgeCoverage.clip(canvas, contour, width, height)
    }

    fun read(view: View, source: ViewOutlineProvider?): Boolean {
        bounds.setEmpty()
        if (source == null) return false
        native.setEmpty()
        source.getOutline(view, native)
        radius = readNative(native, view.width, view.height, bounds)
        return !bounds.isEmpty
    }
    fun key(view: View, source: ViewOutlineProvider?): String {
        read(view, source)
        return "${bounds.left}:${bounds.top}:${bounds.right}:${bounds.bottom}:$radius"
    }
    companion object {
        private fun readNative(native: Outline, width: Int, height: Int, bounds: Rect): Float {
            bounds.setEmpty()
            if (native.isEmpty) return 0f
            check(native.getRect(bounds)) { "Native progress outline is not a rectangle" }
            if (!bounds.intersect(0, 0, width, height)) bounds.setEmpty()
            return native.radius.also { check(it.isFinite() && it >= 0f) }
        }
        fun verify(): Int {
            var cases = 0
            for ((width, height) in listOf(160 to 440, 160 to 160, 320 to 80)) {
                for (smallRadius in listOf(0f, 4f)) for (percent in listOf(0, 5, 50, 100)) {
                    val top = height - height * percent / 100
                    val native = Outline().apply { setRoundRect(0, top, width, height, smallRadius) }
                    val actual = Rect()
                    val actualRadius = readNative(native, width, height, actual)
                    if (percent == 0) check(actual.isEmpty) else {
                        check(actual == Rect(0, top, width, height)) { "Native fill range changed" }
                        check(actualRadius == smallRadius) { "Native leading-edge radius changed" }
                    }
                    cases++
                }
            }
            return cases
        }
    }
}
