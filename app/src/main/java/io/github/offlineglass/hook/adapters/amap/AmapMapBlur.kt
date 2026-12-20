package io.github.offlineglass.hook.adapters.amap

import android.graphics.RectF
import android.util.Log
import android.view.RoundedRectBlurRegion
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View

/** API 37. The map is a separate compositor layer. Never draw its ancestor into HWUI. */
internal class AmapMapBlur : SurfaceHolder.Callback {
    private val location = IntArray(2)
    private val target = RectF()
    private val previous = RectF()
    private var map: SurfaceView? = null
    private var mapWidth = 0
    private var mapHeight = 0
    private var applied: RoundedRectBlurRegion? = null
    private var corner = -1f
    private var unavailable = false
    private var reported = false

    fun sync(owner: View, surface: SurfaceView?, radius: Float, blur: Float) {
        if (unavailable) return
        if (surface == null || blur <= 0f || !surface.isShown || !surface.holder.surface.isValid)
            return clear()
        if (map !== surface) clear()
        owner.getLocationInWindow(location)
        val x = location[0]
        val y = location[1]
        surface.getLocationInWindow(location)
        val left = (x - location[0]).toFloat()
        val top = (y - location[1]).toFloat()
        target.set(left, top, left + owner.width, top + owner.height)
        if (!target.intersect(0f, 0f, surface.width.toFloat(), surface.height.toFloat())) return clear()
        if (applied?.blurRadius == blur && radius == corner && previous == target &&
            mapWidth == surface.width && mapHeight == surface.height) return
        runCatching {
            val region = RoundedRectBlurRegion(RectF(target), FloatArray(8) { radius }, 1f, blur)
            val regions = surface.blurRegions.toMutableList()
            applied?.let { regions.remove(it) }
            regions.add(region)
            surface.setBlurRegions(regions)
            if (map == null) {
                map = surface
                surface.holder.addCallback(this)
            }
            applied = region
            previous.set(target)
            corner = radius
            mapWidth = surface.width
            mapHeight = surface.height
            if (!reported) {
                reported = true
                Log.i(AmapHomeSearch.TAG, "Map blur submitted $target radius=$blur")
            }
        }.onFailure {
            unavailable = true
            clear()
            Log.w(AmapHomeSearch.TAG, "Map blur unavailable", it)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) { previous.setEmpty() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        previous.setEmpty()
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) = clear()

    fun clear() {
        val surface = map ?: return
        surface.holder.removeCallback(this)
        val region = applied ?: return
        runCatching {
            val regions = surface.blurRegions.toMutableList()
            if (regions.remove(region)) surface.setBlurRegions(regions)
        }.onFailure { Log.w(AmapHomeSearch.TAG, "Could not remove map region", it) }
        applied = null
        map = null
    }
}
