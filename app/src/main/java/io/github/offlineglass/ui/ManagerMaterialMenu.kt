package io.github.offlineglass.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.rendering.GlassEdgeHighlight
import io.github.offlineglass.rendering.NativeBackdropBlur
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop
import kotlin.math.roundToInt

internal val LocalOpenManagerMaterialMenu = staticCompositionLocalOf<(Rect) -> Unit> { {} }

@Composable
internal fun managerMaterialShape(): BottomBarSquircleShape {
    val smoothing = LocalIosSmoothing.current
    return remember(smoothing) { BottomBarSquircleShape(CornerSize(22.dp), smoothing) }
}

@Composable
internal fun ManagerMaterialSettingsRow(
    settings: ManagerSettings, ink: Color, selectMaterial: (Int) -> Unit,
) {
    if (settings.solidBarEnabled || !settings.liquidGlassEnabled) {
        WindowDropdownPreference(
            modifier = Modifier.fillMaxWidth(),
            title = managerText("材质"),
            summary = managerText("选择模块与适配应用的玻璃材质。"),
            items = managerMaterialItems.map { managerText(it) },
            selectedIndex = settings.managerMaterialIndex,
            onSelectedIndexChange = { index ->
                if (index != settings.managerMaterialIndex) selectMaterial(index)
            },
        )
        return
    }
    val open = LocalOpenManagerMaterialMenu.current
    val anchor = remember { arrayOf(Rect.Zero) }
    Row(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { anchor[0] = it.boundsInRoot() }
            .clickable(role = Role.Button) { if (!anchor[0].isEmpty) open(anchor[0]) }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ManagerMaterialText("材质", color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            ManagerMaterialText("选择模块与适配应用的玻璃材质。", color = ink.copy(alpha = .65f), fontSize = 13.sp)
        }
        ManagerMaterialText(
            managerMaterialItems.getOrNull(settings.managerMaterialIndex) ?: "无模糊",
            color = ink.copy(alpha = .72f), fontSize = 14.sp,
        )
        ManagerMaterialText("›", color = ink.copy(alpha = .72f), fontSize = 18.sp)
    }
}

@Composable
internal fun ManagerMaterialMenu(
    settings: ManagerSettings,
    backdrop: Backdrop,
    anchor: Rect,
    dark: Boolean,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val opacity = remember { Animatable(0f) }
    LaunchedEffect(Unit) { opacity.animateTo(1f, tween(180)) }
    val edge = remember { ManagerGlassEdge() }
    val shape = managerMaterialShape()
    val config = settings.glass
    val tint = MiuixTheme.colorScheme.surfaceContainer
    val insets = WindowInsets.safeDrawing
    val provider = ListPopupDefaults.DropdownPositionProvider

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()
            .graphicsLayer { alpha = opacity.value }
            .background(MiuixTheme.colorScheme.windowDimming)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ))
        Layout(content = {
            Box(
                Modifier.graphicsLayer { alpha = opacity.value }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { shape },
                        effects = {
                            val blurPx = config.blurRadius.dp.toPx()
                            renderEffect = NativeBackdropBlur.effect(blurPx).asComposeRenderEffect()
                            downscaleFactor = 1
                            padding = NativeBackdropBlur.padding(blurPx, padding)
                            managerLens(20.dp.toPx(), 32.dp.toPx(), depthEffect = true)
                        },
                        highlight = { iosIndicatorSpecular.copy(alpha = 0f) },
                        onDrawSurface = {
                            drawRect(tint.copy(alpha = (if (dark) config.darkAlpha else config.lightAlpha).coerceIn(0f, 1f)))
                            if (config.outlineEnabled) edge.draw(
                                this, shape, dark, GlassEdgeHighlight.panelLightAlpha(dark, config.darkBarHighlightStrength),
                            )
                        },
                    ).clip(shape),
            ) {
                ListPopupColumn {
                    managerMaterialItems.forEachIndexed { index, label ->
                        DropdownImpl(
                            text = managerText(label),
                            optionSize = managerMaterialItems.size,
                            isSelected = index == settings.managerMaterialIndex,
                            index = index,
                            onSelectedIndexChange = onSelect,
                        )
                    }
                }
            }
        }) { measurables, constraints ->
            val safeArea = IntRect(
                insets.getLeft(this, layoutDirection), insets.getTop(this),
                constraints.maxWidth - insets.getRight(this, layoutDirection),
                constraints.maxHeight - insets.getBottom(this),
            )
            val margin = 8.dp.roundToPx()
            val popup = measurables.single().measure(constraints.copy(
                minWidth = 0, minHeight = 0,
                maxWidth = safeArea.width.coerceAtLeast(0),
                maxHeight = (safeArea.height - 2 * margin).coerceAtLeast(0),
            ))
            val position = provider.calculatePosition(
                IntRect(anchor.left.roundToInt(), anchor.top.roundToInt(), anchor.right.roundToInt(), anchor.bottom.roundToInt()),
                safeArea, layoutDirection, IntSize(popup.width, popup.height),
                IntRect(0, margin, 0, margin), PopupPositionProvider.Align.End,
            )
            layout(constraints.maxWidth, constraints.maxHeight) { popup.place(position.x, position.y) }
        }
    }
}
