package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.progressiveBlurBackdrop

/** Keep the header outside its own sampling layer. Share the page recording with
 * Glasmio menus and navigation, independently of the selected bar material. */
@Composable
internal fun ManagerPageScene(
    surface: Color,
    padding: PaddingValues,
    pageModifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val scene = LocalDemoScene.current ?: rememberManagerGlasmioScene(surface)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().managerGlasmioSource(scene).then(pageModifier)) { content() }
        Box(Modifier.fillMaxWidth().height(padding.calculateTopPadding() + 12.dp)
            .progressiveBlurBackdrop(scene, active = true, alpha = { 1f }))
    }
}
