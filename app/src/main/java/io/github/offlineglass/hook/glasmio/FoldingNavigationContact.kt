// SPDX-License-Identifier: Apache-2.0
// Fixed-viewport adaptation of Glasmio 0.1.6 BottomNavigationContact.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.hook.glasmio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.ProvideGlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.sampleBackdropLuminance

/**
 * Our injected navigation only samples the material plane. Its selection
 * lens owns a separate artwork plane, so there is no transformed neighbor
 * source to measure. Never resize the material layer to each union's AABB:
 * apply that offset to Glasmio's contour and optical field together instead.
 */
@Composable
internal fun FoldingNavigationContact(
    backdrop: Backdrop,
    mergedProgress: State<Float>?,
    reserveHairline: Boolean,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val material = rememberLayerBackdrop()
    val neighbor = rememberLayerBackdrop()
    val contact = remember(density, material, neighbor, mergedProgress) {
        BottomControlContact(with(density) { 4.dp.roundToPx().toFloat() }).apply {
            maximumRefractionHeight = with(density) { 24.dp.toPx() }
            nativeSmoothness = with(density) { 6.dp.toPx() }
            this.mergedProgress = mergedProgress
            bindSources(material, neighbor, Modifier)
        }
    }
    val context = rememberGlassMaterialContext()
    val appearance = LocalGlassAppearance.current
    val shadows = rememberNavigationInnerShadows(appearance.usesBackdrop, renderScale = .5f)
    val ready by remember(contact) { derivedStateOf(structuralEqualityPolicy()) { contact.surface.value != null } }
    val probe = context.probe
    val sample = context.luminanceState != null && ready
    val probeModifier = remember(sample, probe, backdrop, contact) {
        if (!sample) Modifier else Modifier.sampleBackdropLuminance(backdrop = backdrop, luminanceState = probe,
            sampleBounds = { contact.surface.value?.bounds ?: Rect.Zero })
    }
    val hostSize = remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.fillMaxSize().onSizeChanged { hostSize.value = it }
        .onGloballyPositioned(contact::updateCoordinates).then(probeModifier)) {
        if (ready) {
            // The pressed platter grows by up to 8 dp per side plus a 4 dp
            // horizontal displacement and spring overshoot. Use smaller steps
            // vertically to keep the material's short-edge profile close to the
            // real contour. The live union, including any action, sets the limit.
            val outset = remember(contact, density, reserveHairline) {
                val dx = with(density) { 16.dp.roundToPx() }
                val dy = with(density) { 2.dp.roundToPx() }
                val rim = if (reserveHairline) contactHairlinePadding(density.density) else 0
                derivedStateOf(structuralEqualityPolicy()) {
                    val bounds = contact.surface.value?.bounds ?: Rect.Zero
                    val size = hostSize.value
                    IntOffset(rim + contactOutset(bounds.left, bounds.right, size.width, dx),
                        rim + contactOutset(bounds.top, bounds.bottom, size.height, dy))
                }
            }
            val origin = remember(contact) { mutableStateOf(Offset.Zero) }
            val shape = remember(contact, origin) {
                derivedStateOf {
                    val surface = contact.surface.value
                    val local = surface?.shape as? LiquidContactShape
                    if (surface == null || local == null) Capsule()
                    else local.withOutlineTransform(Offset(1f, 1f), surface.bounds.topLeft - origin.value)
                }
            }
            val press = remember(contact) { derivedStateOf { contact.pressProgress() } }
            val background = remember(contact, context, appearance, shadows, backdrop) {
                Modifier.navigationGlassBackgroundResolved(
                    backdrop = backdrop, shape = { shape.value },
                    containerColor = context.environmentColors.container,
                    navigationMaterial = appearance.usesBackdrop, innerShadows = shadows,
                    isDark = context.isDark, darkFraction = context.darkFraction,
                    pressProgressState = press, appearance = appearance,
                    opticalCenter = { contact.referenceCenter() - origin.value },
                    pressOverlay = { contact.drawPressHighlight(this, origin.value, isDark = context.isDark) },
                    sampledPressHighlight = { contact.sampledPressHighlight(origin.value) },
                    fusePressOverlayIntoCompletion = true,
                )
            }
            // Only the material owns the overscan. Give its backdrop a real
            // child coordinate space so the lens samples the same screen pixels.
            Layout(modifier = Modifier.matchParentSize(), content = {
                Box(Modifier.layerBackdrop(material, reuseContent = true).then(background))
            }) { children, constraints ->
                val pad = outset.value
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                origin.value = Offset((-pad.x).toFloat(), (-pad.y).toFloat())
                val layer = children.single().measure(Constraints.fixed(w + 2 * pad.x, h + 2 * pad.y))
                layout(w, h) { layer.place(-pad.x, -pad.y) }
            }
        }
        ProvideGlassMaterialContext(context) {
            CompositionLocalProvider(LocalBottomControlContact provides contact) { content() }
        }
    }
}
