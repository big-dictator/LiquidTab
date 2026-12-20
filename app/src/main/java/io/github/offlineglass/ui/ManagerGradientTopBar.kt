package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.progressiveBlurBackdrop

/** Keep the header outside its own sampling layer. Share the page recording with
 * Glasmio menus and navigation, independently of the selected bar material. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ManagerPageScene(
    scene: io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop,
    padding: PaddingValues,
    bottomBlur: Boolean,
    pageModifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().managerGlasmioSource(scene).then(pageModifier)) { content() }
        Box(Modifier.fillMaxWidth().height(padding.calculateTopPadding() + 12.dp)
            .progressiveBlurBackdrop(scene, active = true, alpha = { 1f }))
        if (bottomBlur) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBarsIgnoringVisibility)
                .progressiveBlurBackdrop(scene, active = true, alpha = { 1f }, bottomEdge = true))
        }
    }
}
