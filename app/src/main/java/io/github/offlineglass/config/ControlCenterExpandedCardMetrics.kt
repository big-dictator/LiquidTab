package io.github.offlineglass.config

import android.content.res.Resources

/** Shared radius and native row geometry for 4×2 control-center cards, in pixels. */
internal data class ControlCenterExpandedCardMetrics(
    val rowHeight: Int,
    val rowPadding: Int,
    val buttonSize: Int,
    val nativeRadius: Float,
) {
    val fusionHeight get() = 2 * (rowHeight + rowPadding)
    val fusionButtonCenter get() = rowPadding + rowHeight * .5f
    val radiusLimit get() = fusionButtonCenter
    val fusionButtonInset get() = fusionButtonCenter - buttonSize * .5f

    fun buttonCenters(edge: Int, diameters: List<Float>, singleAtEnd: Boolean = false): List<Float> {
        if (diameters.isEmpty()) return emptyList()
        val first = fusionButtonInset + diameters.first() * .5f
        val last = edge - fusionButtonInset - diameters.last() * .5f
        if (diameters.size == 1) return listOf(if (singleAtEnd) last else first)
        return List(diameters.size) { first + (last - first) * it / (diameters.size - 1) }
    }

    fun maxRadius(width: Float, height: Float) = minOf(radiusLimit, width * .5f, height * .5f)

    companion object {
        fun buttonDiameter(res: Resources?): Int? = res?.let {
            val id = it.getIdentifier("device_center_device_item_container_size", "dimen", "miui.systemui.plugin")
            if (id == 0) null else it.getDimensionPixelSize(id).takeIf { size -> size > 0 }
        }

        fun read(res: Resources?): ControlCenterExpandedCardMetrics? = runCatching {
            res ?: return null
            fun dimension(name: String): Int {
                val id = res.getIdentifier(name, "dimen", "miui.systemui.plugin")
                require(id != 0)
                return res.getDimensionPixelSize(id)
            }
            ControlCenterExpandedCardMetrics(
                dimension("device_center_item_height"),
                dimension("device_center_entry_padding_vertical"),
                requireNotNull(buttonDiameter(res)),
                dimension("control_center_universal_corner_radius").toFloat(),
            ).takeIf { it.buttonSize in 1..it.rowHeight && it.rowPadding >= 0 && it.nativeRadius > 0f }
        }.getOrNull()
    }
}
