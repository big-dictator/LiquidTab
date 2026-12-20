package io.github.offlineglass.ui

import io.github.offlineglass.config.GlasmioFace
import androidx.compose.foundation.layout.*
import io.github.neoruaa.glasmio.icons.SfIcon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.*
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.offlineglass.hook.adapters.NavigationColors
import io.github.offlineglass.hook.adapters.xhs.XhsGlassFace
import io.github.offlineglass.hook.adapters.xhs.glasmio.*
import io.github.offlineglass.hook.glasmio.GlasmioCustomItem
import io.github.offlineglass.hook.glasmio.LocalNavigationPalette

@Composable
internal fun rememberManagerGlasmioScene(surface: Color) = rememberLayerBackdrop {
    drawRect(surface)
    drawContent()
}

internal fun Modifier.managerGlasmioSource(scene: LayerBackdrop) =
    layerBackdrop(scene, reuseContent = true).trackBackdropPosition(scene)

internal fun ManagerPage.glassSymbol(selected: Boolean) = when (this) {
    ManagerPage.HOME -> if (selected) SfSymbol.HouseFilled else SfSymbol.House
    ManagerPage.APPS -> SfSymbol.Layers
    ManagerPage.SETTINGS -> SfSymbol.Gearshape
}

// Only the four symbols referenced by the sample tab row, including the filled home variant.
@Composable
internal fun ManagerTabIcon(page: ManagerPage, selected: Boolean, size: Dp, tint: Color) {
    val assets = androidx.compose.ui.platform.LocalContext.current.assets
    val typeface = remember(assets) { android.graphics.Typeface.createFromAsset(assets, "manager_tabs.ttf") }
    io.github.neoruaa.glasmio.icons.GlasmioIconProvider(symbolTypeface = typeface) {
        SfIcon(page.glassSymbol(selected), managerText(page.title), Modifier.requiredSize(size), size = size, tint = tint)
    }
}

private val LocalTabColors = staticCompositionLocalOf { Color.Black to Color.Gray }
private data class PageItem(val page: ManagerPage) : GlasmioCustomItem {
    @Composable override fun Content(selected: Boolean) {
        val scale = LocalXhsBarHeight.current.value / 58f
        val colors = LocalTabColors.current
        val tint = if (selected) colors.first else colors.second
        val label = managerText(page.title)
        ManagerTabIcon(page, selected, 28.dp * scale, tint)
        if (!LocalXhsIconOnly.current) Text(label, Modifier.padding(top = 1.dp), color = tint,
            fontSize = (10f * scale).sp, lineHeight = 12.sp, maxLines = 1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
}

@Composable
internal fun ManagerGlasmioNavigation(
    selected: ManagerPage, select: (ManagerPage) -> Unit, accent: Color, inactive: Color,
    scene: Backdrop, surface: Color?, dark: Boolean, height: Dp, gap: Dp,
    iconOnly: Boolean, face: GlasmioFace,
) {
    DisposableEffect(Unit) {
        onDispose { XhsGlassFace.commit(null) }
    }
    SideEffect { XhsGlassFace.commit(face) }
    val source = remember(scene, XhsGlassFace.face) { object : Backdrop by scene {} }
    val entries = remember { ManagerPage.available.map { GlasmioTabItem(PageItem(it), it.title, it.glassSymbol(false)) } }
    val expanded = remember { mutableFloatStateOf(0f) }
    val palette = surface?.let { NavigationColors(it.toArgb(), accent.toArgb()) }
    Box(Modifier.fillMaxWidth().height(height + gap + 16.dp), contentAlignment = Alignment.BottomCenter) {
        GlasmioTheme(isDark = dark) {
            GlasmioBackdropProvider(source) {
                CompositionLocalProvider(LocalXhsBarHeight provides height, LocalXhsIconOnly provides iconOnly,
                    LocalTabColors provides (accent to inactive), LocalNavigationPalette provides palette) {
                    XhsNavigationBar(items = entries, selectedKey = PageItem(selected),
                        onSelected = { select(it.page) }, onReselect = { select(it.page) }, onExpand = {},
                        compactProgress = expanded, compactSize = height, backdrop = source,
                        trailingPress = LocalManagerEdgePress.current,
                        modifier = Modifier.padding(bottom = gap).fillMaxWidth())
                }
            }
        }
    }
}
