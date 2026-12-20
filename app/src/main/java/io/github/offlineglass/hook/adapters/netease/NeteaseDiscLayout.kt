package io.github.offlineglass.hook.adapters.netease

import android.view.View
import android.view.ViewGroup
import kotlin.math.abs

/** Transform the shared rotation wrapper only. Other items in the disk area can be FM or voice. */
internal class NeteaseDiscLayout private constructor(
    private val player: View,
    private val wrapper: ViewGroup,
) {
    private val scaleX = wrapper.scaleX
    private val scaleY = wrapper.scaleY
    private val offsetX = wrapper.translationX
    private val offsetY = wrapper.translationY
    val attached get() = wrapper.isAttachedToWindow

    fun align() {
        if (!attached || wrapper.width <= 0 || wrapper.width != wrapper.height || player.height <= 0) return
        // Measure from layout coordinates, independent of the current rotation and our previous offset.
        val radius = player.height * .5f
        var dx = radius - wrapper.width * .5f - wrapper.left + player.scrollX
        var dy = radius - wrapper.height * .5f - wrapper.top + player.scrollY
        var parent = wrapper.parent as? View ?: return
        while (parent !== player) {
            dx -= parent.left - parent.scrollX
            dy -= parent.top - parent.scrollY
            parent = parent.parent as? View ?: return
        }
        val scale = player.height * NETEASE_DISC_RADIUS_SCALE / wrapper.height
        if (wrapper.scaleX != scale) wrapper.scaleX = scale
        if (wrapper.scaleY != scale) wrapper.scaleY = scale
        if (abs(dx - wrapper.translationX) > .01f) wrapper.translationX = dx
        if (abs(dy - wrapper.translationY) > .01f) wrapper.translationY = dy
    }

    fun restore() {
        wrapper.scaleX = scaleX
        wrapper.scaleY = scaleY
        wrapper.translationX = offsetX
        wrapper.translationY = offsetY
    }

    companion object {
        fun bind(previous: NeteaseDiscLayout?, player: View, area: View?, album: View?, disc: View?): NeteaseDiscLayout? {
            val wrapper = album?.parent as? ViewGroup
            if (area == null || wrapper == null || disc?.parent !== wrapper || album === disc ||
                !wrapper.isAttachedToWindow ||
                !inside(wrapper, area) || !inside(area, player)) {
                previous?.restore()
                return null
            }
            if (previous?.wrapper === wrapper && previous.player === player) return previous
            previous?.restore()
            return NeteaseDiscLayout(player, wrapper)
        }

        private fun inside(child: View, owner: View): Boolean {
            var node = child
            repeat(8) {
                node = node.parent as? View ?: return false
                if (node === owner) return true
            }
            return false
        }
    }
}
