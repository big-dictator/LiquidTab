@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.hook.adapters.xhs

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.*
import io.github.neoruaa.glasmio.glass.render.backdrops.*
import io.github.neoruaa.glasmio.ui.*
import kotlin.math.roundToInt

internal data class ChannelLens(val center: Float, val width: Float, val press: Float, val restingTint: Color? = null)

// TabInk remains the sole text owner. Its measured tab widths also drive the glass.
@Composable
internal fun XhsChannelGlass(scene: Backdrop, lens: State<ChannelLens>) {
    val material = rememberGlassMaterialContext()
    val appearance = LocalGlassAppearance.current
    val own = rememberLayerBackdrop()
    val combined = rememberCombinedBackdrop(scene, own)
    val shadows = rememberNavigationInnerShadows(appearance.usesBackdrop, renderScale = .5f)
    val press = remember(lens) { derivedStateOf { lens.value.press } }
    ProvideGlassMaterialContext(material) {
        Box(Modifier.fillMaxSize().layerBackdrop(own, reuseContent = true)
            .navigationGlassBackground(
                backdrop = scene, shape = { Capsule() }, containerColor = material.colors.container,
                navigationMaterial = appearance.usesBackdrop, innerShadows = shadows,
                isDark = material.isDark, materialContext = material,
                pressProgressState = press, layerBlock = {},
            ))
        val idle by remember(lens) { derivedStateOf {
            lens.value.restingTint?.takeIf { lens.value.press <= 0f }
        } }
        val thumb = if (idle != null) Modifier.background(idle!!, Capsule())
        else Modifier.drawPlainBackdrop(backdrop = combined, shape = { Capsule() }, effects = {
            nativeControlLens(style = NativeControlLensStyle.TabBarIndicator,
                liftProgress = press.value, isDark = material.isDark)
        })
        Box(Modifier.layout { measurable, constraints ->
            val w = lens.value.width.roundToInt().coerceAtLeast(1)
            val h = (constraints.maxHeight - 8.dp.roundToPx()).coerceAtLeast(1)
            val child = measurable.measure(Constraints.fixed(w, h))
            layout(constraints.maxWidth, constraints.maxHeight) {
                child.place((lens.value.center - w / 2f).roundToInt(), (constraints.maxHeight - h) / 2)
            }
        }.then(thumb))
    }
}
