package io.github.offlineglass.hook.glasmio

import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import io.github.neoruaa.glasmio.glass.GlassSurfaceStyle
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import kotlin.math.roundToInt

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ButtonTint(color: Color, controlled: Boolean) {
    Canvas(Modifier.matchParentSize()) {
        val radius = size.minDimension / 2f
        val alpha = if (controlled) 1f - io.github.offlineglass.hook.adapters.xhs.XhsGlassFace.transparency / 100f else .15f
        drawRoundRect(color.copy(alpha = alpha),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
    }
}

internal data class GlasmioButton(val bounds: RectF, val scale: Float, val tint: Color? = null, val controlled: Boolean = false)

/**
 * Bind a complete geometry snapshot before the first composition. A click or
 * optional button becoming visible must not replace the other surfaces.
 */
internal class GlasmioButtons(initial: List<GlasmioButton>) {
    private val layout = mutableStateOf(initial)

    fun update(next: List<GlasmioButton>) { layout.value = next }

    @Composable
    fun Content() {
        val density = LocalDensity.current
        layout.value.forEachIndexed { slot, button ->
            val r = button.bounds
            if (!r.isEmpty) key(slot) {
                GlasmioIconButton(
                    onClick = {},
                    style = GlassSurfaceStyle.Navigation,
                    modifier = Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                        .requiredSize(with(density) { r.width().toDp() }, with(density) { r.height().toDp() })
                        .graphicsLayer { scaleX = button.scale; scaleY = button.scale },
                ) {
                    button.tint?.let { ButtonTint(it, button.controlled) }
                }
            }
        }
    }
}
