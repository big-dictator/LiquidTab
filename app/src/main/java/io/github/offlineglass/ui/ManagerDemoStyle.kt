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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Text
import io.github.neoruaa.glasmio.preference.GlasmioPreferenceEntry
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.ui.*

internal val LocalDemoScene = staticCompositionLocalOf<LayerBackdrop?> { null }
private val LocalDemoThemeActive = staticCompositionLocalOf { false }
internal val demoCardShape = com.kyant.capsule.ContinuousRoundedRectangle(26.dp)

@Composable
internal fun DemoSurface(content: @Composable () -> Unit) {
    if (LocalDemoScene.current == null) return
    if (LocalDemoThemeActive.current) return content()
    GlasmioTheme(isDark = LocalIosDark.current) {
        // Glasmio 0.1.6 combines LocalGlassBackdrop with each control's track.
        // The page records these controls, so sampling it here would make a RenderNode cycle.
        val base = LocalGlassColors.current
        val accent = LocalIosAccentColor.current
        val palette = remember(base, accent) {
            if (accent == null) base else base.copy(
                accent = accent,
                elevatedBackground = androidx.compose.ui.graphics.lerp(base.elevatedBackground, accent, 0.085f),
            )
        }
        val cardFill = rememberCanvasBackdrop(palette.elevatedBackground)
        CompositionLocalProvider(LocalDemoThemeActive provides true, LocalGlassColors provides palette) {
            GlasmioBackdropProvider(cardFill, content)
        }
    }
}

@Composable
internal fun DemoTitle(title: String, back: (() -> Unit)?, endPadding: androidx.compose.ui.unit.Dp, actions: @Composable () -> Unit) {
    val scene = LocalDemoScene.current ?: return
    DemoSurface {
        Row(Modifier.fillMaxWidth().statusBarsPadding()
            .padding(start = 16.dp, end = endPadding, top = 6.dp, bottom = 4.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (back != null) {
                GlasmioIconButton(onClick = back, backdrop = scene, size = 44.dp) {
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
    val scene = LocalDemoScene.current ?: return
    var expanded by remember { mutableStateOf(false) }
    DemoSurface {
        GlasmioMenu(expanded, { expanded = it }, items.size, backdrop = scene, exportChildBackdrop = false,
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
internal fun DemoChoice(title: String, items: List<String>, index: Int, select: (Int) -> Unit,
    leading: (@Composable () -> Unit)? = null) {
    DemoSurface {
        val row: @Composable () -> Unit = {
            ExcludeControlCardTilt()
            DemoMenu(items, index, select) { open ->
                GlasmioListRow(managerText(title), leading = leading, onClick = open, showDisclosure = false,
                    modifier = if (leading != null) Modifier.padding(top = 5.dp) else Modifier,
                    showTopSeparator = leading == null,
                    trailing = {
                        val accent = LocalGlassColors.current.accent
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.widthIn(max = 210.dp)) {
                            Text(managerText(items[index]), style = IosTypography.body, color = accent,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            io.github.neoruaa.glasmio.icons.SfIcon("chevron.up.chevron.down", null, size = 18.dp,
                                fontSize = 18.sp, tint = accent, modifier = Modifier.size(14.dp, 18.dp))
                        }
                    })
            }
        }
        if (LocalCardFeedbackPolicies.current.isEmpty()) GlasmioGroupedList { row() } else row()
    }
}

@Composable
internal fun DemoSwitchRow(title: String, summary: String?, checked: Boolean, enabled: Boolean,
    onChange: (Boolean) -> Unit, leading: (@Composable () -> Unit)? = null) {
    ExcludeControlCardTilt()
    val view = androidx.compose.ui.platform.LocalView.current
    DemoSurface {
        val change: (Boolean) -> Unit = {
            if (enabled && it != checked) {
                view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                onChange(it)
            }
        }
        GlasmioPreferenceEntry(
            title = { Text(managerText(title)) },
            description = summary?.takeIf { it.isNotBlank() }?.let { managerText(it) },
            icon = leading, isEnabled = enabled, showTopSeparator = true,
            trailingContent = { DemoSwitch(checked, change, enabled) },
            onClick = { change(!checked) },
        )
    }
}

// Glasmio 0.1.6 measures the track between the centers of a 37 dp thumb.
internal const val DemoSliderInset = 18.5f

@Composable
internal fun DemoSlider(value: Float, onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit,
    range: ClosedFloatingPointRange<Float>, detents: List<SliderDetent>, accent: Color? = null) {
    DemoSurface {
        val colors = LocalGlassColors.current
        val tint = accent ?: LocalIosAccentColor.current
        CompositionLocalProvider(LocalGlassColors provides (if (tint == null) colors else colors.copy(accent = tint))) {
            GlasmioSlider(value, onValueChange, valueRange = range, onValueChangeFinished = onValueChangeFinished,
                modifier = Modifier.fillMaxWidth().managerSliderGesture()
                    .sliderDetentTicks(detents, range, value, DemoSliderInset))
        }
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
    // The demo's Settings headings align 4 dp inside the card, in primary ink.
    // The library's generic section title instead aligns with the inset row labels.
    DemoSurface {
        Text(managerText(title), style = IosTypography.body, fontWeight = FontWeight(590),
            color = LocalGlassColors.current.content,
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 12.dp))
    }
}

@Composable
internal fun SystemToolbarButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit) {
    val scene = LocalDemoScene.current ?: return
    DemoSurface {
        GlasmioButton(onClick = onClick, backdrop = scene) {
            androidx.compose.material3.Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(5.dp))
            Text(managerText(label), fontSize = 14.sp, maxLines = 1)
        }
    }
}

@Composable
internal fun DemoSwitch(checked: Boolean, change: (Boolean) -> Unit, enabled: Boolean = true) {
    GlasmioSwitch(checked, change, enabled = enabled, onTintColor = LocalIosAccentColor.current ?: Color.Unspecified)
}
