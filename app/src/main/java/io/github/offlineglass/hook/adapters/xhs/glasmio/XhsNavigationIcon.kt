package io.github.offlineglass.hook.adapters.xhs.glasmio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.offlineglass.hook.adapters.xhs.XhsNavigationRenderer
import kotlin.math.roundToInt

internal val LocalXhsBarHeight = staticCompositionLocalOf {
    io.github.neoruaa.glasmio.ui.NavigationBarSurfaceHeight
}
internal val LocalXhsIconOnly = staticCompositionLocalOf { false }
internal val XhsSelectedIconColor = Color(XhsNavigationRenderer.BRAND_RED)
// Identity separates successive gestures even when they target the same page.
internal class GlasmioColdRequest(val index: Int, val settled: () -> Unit)
internal val LocalXhsColdRequest = androidx.compose.runtime.compositionLocalOf<GlasmioColdRequest?> { null }
internal val LocalXhsIcon = staticCompositionLocalOf<(Int) -> ImageBitmap?> { { null } }

@Composable
internal fun <T> XhsNavigationIcon(
    item: GlasmioTabItem<T>, tint: Color, size: Dp, modifier: Modifier, detached: Boolean = false,
) {
    val scale = LocalXhsBarHeight.current.value / 58f
    val index = item.key as? Int
    val symbol = when (index) {
        1 -> "bag"
        3 -> "bubble.left"
        4 -> "person"
        else -> null
    }
    val native = if (symbol == null) index?.let { LocalXhsIcon.current(it) } else null
    when {
        symbol != null -> SfIcon(symbol, item.contentDescription, modifier.requiredSize(size), tint = tint, size = size)
        index == 2 -> Canvas(modifier.requiredSize(40.dp * scale)) {
            if (!detached) drawRoundRect(
                Color(XhsNavigationRenderer.BRAND_RED), cornerRadius = CornerRadius((12.dp * scale).toPx()),
            )
            val plus = if (detached) tint else Color.White
            val half = (7.dp * scale).toPx()
            val stroke = (3.2.dp * scale).toPx()
            drawLine(plus, center - Offset(half, 0f), center + Offset(half, 0f), stroke, StrokeCap.Round)
            drawLine(plus, center - Offset(0f, half), center + Offset(0f, half), stroke, StrokeCap.Round)
        }
        native != null -> Canvas(modifier.requiredSize(size)) {
            val ratio = minOf(this.size.width / native.width, this.size.height / native.height)
            val w = (native.width * ratio).roundToInt()
            val h = (native.height * ratio).roundToInt()
            val x = ((this.size.width - w) / 2f).roundToInt()
            val y = ((this.size.height - h) / 2f).roundToInt()
            drawImage(native, dstOffset = IntOffset(x, y), dstSize = IntSize(w, h))
        }
        else -> SfIcon(item.symbol, item.contentDescription, modifier.requiredSize(size), tint = tint, size = size)
    }
}
