package io.github.offlineglass.hook.adapters.hongguo

import android.view.View
import io.github.offlineglass.hook.GlassHostLayout
import kotlin.math.abs

/** A reference to Android's own scene RenderNode remains live across feed frames. */
internal class HongguoBackdrop {
    private var host: GlassHostLayout? = null
    private var candidate: View? = null
    private var recorded: View? = null
    private var sourceParent: View? = null
    private var sceneWidth = 0
    private var sceneHeight = 0
    private var relativeX = 0
    private var relativeY = 0
    private var dark = false
    private val hostLocation = IntArray(2)
    private val parentLocation = IntArray(2)

    fun resolve(view: View, scene: View?): View? {
        host = view as? GlassHostLayout
        candidate = scene
        return scene
    }

    fun canReuse(scene: View?): Boolean {
        val glass = host ?: return false
        val parent = sourceParent ?: return false
        if (scene == null || scene !== recorded || scene.parent !== parent ||
            scene.visibility != View.VISIBLE || scene.alpha <= 0.001f ||
            scene.width != sceneWidth || scene.height != sceneHeight || dark != glass.isDarkGlass()
        ) return false
        glass.getLocationInWindow(hostLocation)
        parent.getLocationInWindow(parentLocation)
        return abs(parentLocation[0] - hostLocation[0] - relativeX) <= 1 &&
            abs(parentLocation[1] - hostLocation[1] - relativeY) <= 1
    }

    fun recorded() {
        val glass = host ?: return
        val scene = candidate ?: return
        val parent = scene.parent as? View ?: return
        glass.getLocationInWindow(hostLocation)
        parent.getLocationInWindow(parentLocation)
        recorded = scene
        sourceParent = parent
        sceneWidth = scene.width
        sceneHeight = scene.height
        relativeX = parentLocation[0] - hostLocation[0]
        relativeY = parentLocation[1] - hostLocation[1]
        dark = glass.isDarkGlass()
    }

    fun clear() {
        host = null
        candidate = null
        recorded = null
        sourceParent = null
    }
}
