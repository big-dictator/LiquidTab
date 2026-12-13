package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop
import io.github.neoruaa.glasmio.ui.*

internal val LocalDemoScene = staticCompositionLocalOf<LayerBackdrop?> { null }
internal val demoCardShape = com.kyant.capsule.ContinuousRoundedRectangle(26.dp)

@Composable
internal fun DemoSurface(content: @Composable () -> Unit) {
    val scene = LocalDemoScene.current ?: return
    GlasmioTheme(isDark = LocalIosDark.current) { GlasmioBackdropProvider(scene, content) }
}

@Composable
internal fun DemoTitle(title: String, back: (() -> Unit)?, endPadding: androidx.compose.ui.unit.Dp, actions: @Composable () -> Unit) {
    DemoSurface {
        Row(Modifier.fillMaxWidth().statusBarsPadding()
            .padding(start = 16.dp, end = endPadding, top = 6.dp, bottom = 4.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (back != null) {
                GlasmioIconButton(onClick = back, size = 44.dp) {
                    io.github.neoruaa.glasmio.icons.SfIcon("chevron.left", managerText("返回上一页"))
                }
            }
            androidx.compose.material3.Text(managerText(title), style = IosTypography.largeTitle,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = if (back == null) 4.dp else 8.dp))
            actions()
        }
    }
}

@Composable
internal fun DemoMenu(items: List<String>, selected: Int?, select: (Int) -> Unit,
    anchor: @Composable (() -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    DemoSurface {
        GlasmioMenu(expanded, { expanded = it }, items.size, exportChildBackdrop = false,
            anchor = anchor) { backdrop, close ->
            Column(Modifier.verticalScroll(rememberScrollState())) {
                items.forEachIndexed { index, label ->
                    GlasmioMenuItem(title = managerText(label), checked = selected?.let { it == index },
                        backdrop = backdrop, onClick = { close(); select(index) })
                }
            }
        }
    }
}

@Composable
internal fun DemoChoice(title: String, summary: String, items: List<String>, index: Int, select: (Int) -> Unit) {
    DemoSurface {
        GlasmioListRow(managerText(title), subtitle = managerText(summary), showTopSeparator = false,
            trailing = { GlasmioPopUpButton(index, items.indices.toList(), select, { managerText(items[it]) }) })
    }
}

@Composable
internal fun managerInset() = if (LocalDemoScene.current != null) 16.dp else 12.dp

@Composable
internal fun ManagerGroupHeading(title: String, standard: @Composable () -> Unit) {
    if (LocalDemoScene.current == null) {
        standard()
        Spacer(Modifier.height(12.dp))
        return
    }
    DemoSurface { GlasmioSectionTitle(managerText(title)) }
}
