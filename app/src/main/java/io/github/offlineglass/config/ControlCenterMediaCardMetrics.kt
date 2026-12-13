package io.github.offlineglass.config

import android.content.res.Resources

/** Shared player geometry in physical pixels. */
internal data class ControlCenterMediaCardMetrics(
    val coverInset: Int,
    val coverSize: Int,
    val deviceSize: Int,
) {
    fun maxRadius(cardWidth: Float, cardHeight: Float, wide: Boolean = false): Float =
        minOf(cardWidth * .5f, cardHeight * .5f, coverInset + (if (wide) deviceSize else coverSize) * .5f)

    fun compactRadiusLimit(card: ControlCenterLayout.Control) =
        maxRadius((card.mediaCompactWidth ?: card.width).toFloat(), card.height.toFloat())

    fun coverRadius(cardRadius: Float, side: Int = coverSize): Float =
        (cardRadius - coverInset).coerceIn(0f, side * .5f)

    fun deviceCenterInset(cardRadius: Float): Float = maxOf(cardRadius, deviceSize * .5f)

    data class WideLayout(val inset: Int, val cover: Int, val start: Int, val width: Int, val headerWidth: Int,
        val lineHeight: Int, val controlsTop: Int, val controlsHeight: Int, val progressTop: Int, val progressHeight: Int)

    fun wideLayout(width: Int, height: Int): WideLayout? {
        val cover = height - 2 * coverInset
        val gap = (deviceSize * .38f).toInt()
        val start = coverInset + cover + gap
        val contentWidth = width - start - coverInset
        val headerWidth = contentWidth - deviceSize - gap
        if (cover < deviceSize * 2 || headerWidth < deviceSize || contentWidth < deviceSize * 4) return null
        return WideLayout(coverInset, cover, start, contentWidth, headerWidth,
            (cover * .18f).toInt(), coverInset + (cover * .41f).toInt(), (cover * .33f).toInt(),
            coverInset + (cover * .77f).toInt(), cover - (cover * .77f).toInt())
    }

    companion object {
        const val PROGRESS_TRACK_DP = 4f
        const val PROGRESS_INSET_DP = 4f
        const val PROGRESS_REMAINING_ALPHA = .32f

        private const val PLUGIN = "miui.systemui.plugin"

        fun read(resources: Resources?): ControlCenterMediaCardMetrics? = runCatching {
            val res = resources ?: return null
            fun dimension(name: String): Int {
                val id = res.getIdentifier(name, "dimen", PLUGIN)
                require(id != 0) { "Missing media card dimension $name" }
                return res.getDimensionPixelSize(id)
            }
            ControlCenterMediaCardMetrics(dimension("media_player_cover_margin"),
                dimension("media_player_cover_size"), dimension("media_player_device_icon_size"))
                .takeIf { it.coverInset >= 0 && it.coverSize > 0 && it.deviceSize > 0 }
        }.getOrNull()
    }
}
