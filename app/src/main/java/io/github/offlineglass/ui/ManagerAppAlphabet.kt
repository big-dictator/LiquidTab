package io.github.offlineglass.ui

import android.icu.text.Transliterator
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.rendering.GlassEdgeHighlight
import io.github.offlineglass.rendering.NativeBackdropBlur
import io.github.offlineglass.targets.TargetSpec
import java.util.Locale
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop

internal data class ManagerAppSection(val letter: String?, val apps: List<TargetSpec>)

internal fun managerAppSections(
    apps: List<TargetSpec>,
    appEnabled: Map<String, Boolean>,
    insideHyperOs: Boolean,
): List<ManagerAppSection> {
    val (pinned, ordinary) = apps.partition { it.key == HyperOsApps.route }
    val (enabled, disabled) = ordinary.partition { appEnabled[it.packageName] != false }
    if (insideHyperOs) return listOf(ManagerAppSection(null, enabled + disabled))

    val pinyin = Transliterator.getInstance("Han-Latin; Latin-ASCII")
    val names = enabled.map { target ->
        pinyin.transliterate(target.displayName.trim()).uppercase(Locale.ROOT) to target
    }.sortedWith(compareBy({ it.first }, { it.second.packageName }))
    val sections = names.groupBy { (name, _) ->
        name.firstOrNull()?.takeIf { it in 'A'..'Z' }?.toString() ?: "#"
    }
    return buildList {
        if (pinned.isNotEmpty()) add(ManagerAppSection(null, pinned))
        for ((letter, rows) in sections) {
            if (letter != "#") add(ManagerAppSection(letter, rows.map { it.second }))
        }
        sections["#"]?.let { add(ManagerAppSection("#", it.map { row -> row.second })) }
        if (disabled.isNotEmpty()) add(ManagerAppSection(null, disabled))
    }
}

internal data class ManagerAppIndexEntry(val label: String, val itemIndex: Int)

internal fun managerAppIndex(sections: List<ManagerAppSection>, leadingItems: Int): List<ManagerAppIndexEntry> =
    buildList {
        var item = leadingItems
        if (sections.firstOrNull()?.apps?.firstOrNull()?.key == HyperOsApps.route) {
            add(ManagerAppIndexEntry("↑", item))
        }
        for (section in sections) {
            section.letter?.let { add(ManagerAppIndexEntry(it, item)) }
            item += section.apps.size
        }
    }

@Composable
internal fun ManagerAppAlphabet(
    entries: List<ManagerAppIndexEntry>,
    state: LazyListState,
    settings: ManagerSettings,
    backdrop: Backdrop,
    surface: Color,
    ink: Color,
    accent: Color,
    onAccent: Color,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) return
    val view = LocalView.current
    var selected by remember(entries) { mutableIntStateOf(-1) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterEnd) {
        val rowHeight = minOf(20.dp, maxHeight / entries.size)
        val railHeight = rowHeight * entries.size
        val railTop = (maxHeight - railHeight) / 2
        Box(
            Modifier.fillMaxHeight().width(30.dp)
                .pointerInput(entries, state, rowHeight, railTop) {
                    fun move(y: Float) {
                        val index = ((y - railTop.toPx()) / rowHeight.toPx())
                            .toInt().coerceIn(entries.indices)
                        if (index == selected) return
                        selected = index
                        state.requestScrollToItem(entries[index].itemIndex)
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    detectVerticalDragGestures(
                        onDragStart = { move(it.y) },
                        onDragEnd = { selected = -1 },
                        onDragCancel = { selected = -1 },
                    ) { change, _ -> move(change.position.y) }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (selected >= 0) Column(Modifier.fillMaxWidth()) {
                entries.forEachIndexed { index, entry ->
                    Box(Modifier.fillMaxWidth().height(rowHeight), contentAlignment = Alignment.Center) {
                        val active = index == selected
                        if (active) Box(Modifier.size(minOf(18.dp, rowHeight)).background(accent, CircleShape))
                        BasicText(entry.label, style = TextStyle(color = if (active) onAccent else ink, fontSize = 11.sp))
                    }
                }
            }
        }
        if (selected >= 0) {
            val diameter = minOf(54.dp, maxHeight)
            val top = (railTop + rowHeight * (selected + .5f) - diameter / 2)
                .coerceIn(0.dp, maxHeight - diameter)
            ManagerAppAlphabetBubble(
                entries[selected].label, settings, backdrop, surface, ink,
                Modifier.align(Alignment.TopEnd).offset(x = (-34).dp, y = top).size(diameter),
            )
        }
    }
}

@Composable
private fun ManagerAppAlphabetBubble(
    label: String,
    settings: ManagerSettings,
    backdrop: Backdrop,
    surface: Color,
    ink: Color,
    modifier: Modifier,
) {
    val solid = settings.solidBarEnabled
    val liquid = settings.liquidGlassEnabled && !solid
    val shape = CircleShape
    val dark = LocalIosDark.current
    val edge = remember { ManagerGlassEdge() }
    val material = if (solid) Modifier.background(surface, shape) else Modifier.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            val blurPx = settings.glass.blurRadius.dp.toPx()
            renderEffect = NativeBackdropBlur.effect(blurPx).asComposeRenderEffect()
            padding = NativeBackdropBlur.padding(blurPx, padding)
            if (liquid) managerLens(12.dp.toPx(), 10.dp.toPx())
        },
        highlight = { iosIndicatorSpecular.copy(alpha = 0f) },
        onDrawSurface = {
            drawRect(surface.copy(alpha = managerGlassTintAlpha(settings.glass.lightAlpha)))
            if (settings.outlineEnabled) edge.draw(
                this, shape, dark, GlassEdgeHighlight.panelLightAlpha(dark, settings.glass.darkBarHighlightStrength),
            )
        },
    )
    Box(
        modifier.dropShadow(shape, Shadow(radius = 8.dp, color = Color.Black, alpha = .15f))
            .then(material).clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = TextStyle(color = ink, fontSize = 30.sp, fontWeight = FontWeight.Medium))
    }
}
