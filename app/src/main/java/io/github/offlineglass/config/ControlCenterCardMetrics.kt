package io.github.offlineglass.config

import android.content.res.Resources

/** Geometry shared by native-size cards and the outline editor. */
internal data class ControlCenterCardMetrics(
    val iconSize: Int,
    val iconStart: Int,
    val labelStart: Int,
    val labelEnd: Int,
    val titleSize: Int,
    val subtitleSize: Int,
    val innerIconSize: Int,
) {
    fun labelLeft(width: Int) = (iconStart + iconSize + labelStart).coerceIn(0, width / 2)
    fun wideIconExtent(viewport: Int, paintedShare: Float): Int =
        minOf(viewport, (innerIconSize / paintedShare.coerceIn(.05f, 1f)).toInt())

    companion object {
        fun read(resources: Resources?): ControlCenterCardMetrics {
            val density = resources?.displayMetrics?.density ?: 1f
            fun dimension(name: String, dp: Int): Int {
                val id = resources?.getIdentifier(name, "dimen", "miui.systemui.plugin") ?: 0
                return if (id != 0) resources!!.getDimensionPixelSize(id) else
                    kotlin.math.round(density * dp).toInt()
            }
            return ControlCenterCardMetrics(
                dimension("qs_tile_item_icon_size", 68),
                dimension("qs_card_item_icon_margin_start", -1),
                dimension("qs_card_item_label_container_margin_start", -11),
                dimension("qs_card_item_label_container_margin_end", 17),
                dimension("qs_card_item_title_text_size", 15),
                dimension("qs_card_item_sub_title_text_size", 12),
                dimension("qs_tile_item_icon_inner_size", 34),
            )
        }
    }
}
