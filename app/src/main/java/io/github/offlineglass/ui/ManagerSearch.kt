package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.scaffold.*
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.glasmio.opticalContactProgress

internal val LocalManagerEdgePress = staticCompositionLocalOf<MutableState<State<Float>?>?> { null }

@Composable
internal fun ManagerSearchHost(
    scene: Backdrop,
    joinControls: Boolean,
    results: @Composable (String, PaddingValues, () -> Unit) -> Unit,
    content: @Composable (@Composable (GlassConfig, @Composable () -> Unit) -> Unit) -> Unit,
) {
    var active by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val transition = rememberGlasmioSearchTransition(active)
    val label = managerText("搜索应用或包名")
    val colors = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes
    val typography = MaterialTheme.typography
    GlasmioTheme(isDark = LocalIosDark.current) {
        GlasmioFloatingSearch(
            active = active, query = query, onQueryChange = { query = it },
            onSearch = {}, onDismiss = { active = false }, handleBack = true,
            placeholder = label, cancelLabel = managerText("取消"),
            backdrop = scene, transition = transition, sourceBoundsInWindow = bounds,
            results = { padding ->
                MaterialTheme(colors, shapes, typography) {
                    results(query.text.trim(), padding) { active = false }
                }
            },
        ) {
            MaterialTheme(colors, shapes, typography) {
                content { config, tabs ->
                    val height = managerBottomBarSlotHeight(config).dp
                    val gap = managerDockGap(config)
                    val barHeight = height - gap - 16.dp
                    val side = minOf(barHeight, io.github.neoruaa.glasmio.ui.NavigationBarSurfaceHeight)
                    val buttonGap = gap + (barHeight - side) / 2
                    val hidden by remember { derivedStateOf { transition.progress >= 0.999f } }
                    if (!hidden) {
                        val scale = if (LocalManagerLanguage.current ==
                            io.github.offlineglass.config.ManagerLanguage.CHINESE) 1f else 1.2f
                        val tabWidth = config.tabWidth.coerceIn(64f, 92f).dp
                        val barWidth = 8.dp + (tabWidth * ManagerPage.available.size - 8.dp) * scale
                        val spacing = 8.dp
                        val controls: @Composable RowScope.() -> Unit = {
                            Box(Modifier.weight(1f)) { tabs() }
                            Spacer(Modifier.width(spacing))
                            GlasmioFloatingSearchButton(
                                compactProgress = remember { mutableFloatStateOf(0f) },
                                onClick = { active = true }, contentDescription = label,
                                modifier = Modifier.align(Alignment.Bottom).padding(bottom = buttonGap).size(side)
                                    .onGloballyPositioned { bounds = it.boundsInWindow() },
                                backdrop = scene,
                            )
                        }
                        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            contentAlignment = Alignment.BottomCenter) {
                            val dock = Modifier.width(barWidth + spacing + side)
                                .graphicsLayer { alpha = (1f - transition.progress).coerceIn(0f, 1f) }
                            if (joinControls) {
                                // The native press already expands the bar into the 8 dp gap.
                                // Only vary the union, never move the search hit target.
                                val edge = remember { mutableStateOf<State<Float>?>(null) }
                                val contact = remember { derivedStateOf { opticalContactProgress(edge.value?.value ?: 0f) } }
                                CompositionLocalProvider(LocalManagerEdgePress provides edge) {
                                    io.github.neoruaa.glasmio.glass.BottomNavigationContact(
                                        backdrop = scene, modifier = dock, mergedProgress = contact,
                                        content = controls)
                                }
                            } else {
                                Row(dock, content = controls)
                            }
                        }
                    }
                }
            }
        }
    }
}
