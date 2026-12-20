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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import top.yukonga.miuix.kmp.window.WindowListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop
import kotlin.math.roundToInt

internal data class ManagerPopupMenu(
    val anchor: Rect,
    val items: List<String>,
    val onSelect: (Int) -> Unit,
    val selectedIndex: Int? = null,
)

internal val LocalOpenManagerPopupMenu = staticCompositionLocalOf<(ManagerPopupMenu) -> Unit> { {} }

@Composable
internal fun managerMaterialShape(): BottomBarSquircleShape {
    val smoothing = LocalIosSmoothing.current
    return remember(smoothing) { BottomBarSquircleShape(CornerSize(22.dp), smoothing) }
}

@Composable
internal fun ManagerMaterialSettingsRow(
    settings: ManagerSettings, ink: Color, selectMaterial: (Int) -> Unit,
    items: List<String> = managerMaterialItems,
    selected: Int = settings.managerMaterialIndex,
    summary: String = "选择模块与适配应用的玻璃材质。",
) {
    val choose: (Int) -> Unit = { if (it in items.indices && it != selected) selectMaterial(it) }
    if (LocalDemoScene.current != null) {
        DemoChoice("材质", items, selected, choose)
        return
    }
    if (settings.solidBarEnabled || !settings.liquidGlassEnabled) {
        WindowDropdownPreference(
            modifier = Modifier.fillMaxWidth(),
            title = managerText("材质"),
            summary = managerText(summary),
            items = items.map { managerText(it) },
            selectedIndex = selected,
            onSelectedIndexChange = choose,
        )
        return
    }
    val open = LocalOpenManagerPopupMenu.current
    val anchor = remember { arrayOf(Rect.Zero) }
    Row(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { anchor[0] = it.boundsInRoot() }
            .clickable(role = Role.Button) {
                if (!anchor[0].isEmpty) open(ManagerPopupMenu(
                    anchor = anchor[0],
                    items = items,
                    selectedIndex = selected,
                    onSelect = choose,
                ))
            }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ManagerMaterialText("材质", color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            ManagerMaterialText(summary, color = ink.copy(alpha = .65f), fontSize = 13.sp)
        }
        ManagerMaterialText(
            items.getOrNull(selected) ?: "无模糊",
            color = ink.copy(alpha = .72f), fontSize = 14.sp,
        )
        ManagerMaterialText("›", color = ink.copy(alpha = .72f), fontSize = 18.sp)
    }
}

@Composable
internal fun ManagerGlassPopupMenu(
    settings: ManagerSettings,
    backdrop: Backdrop,
    menu: ManagerPopupMenu,
    dark: Boolean,
    onDismiss: () -> Unit,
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
                ManagerPopupMenuItems(menu.items, menu.selectedIndex) { index ->
                    onDismiss()
                    menu.onSelect(index)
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
                IntRect(
                    menu.anchor.left.roundToInt(), menu.anchor.top.roundToInt(),
                    menu.anchor.right.roundToInt(), menu.anchor.bottom.roundToInt(),
                ),
                safeArea, layoutDirection, IntSize(popup.width, popup.height),
                IntRect(0, margin, 0, margin), PopupPositionProvider.Align.End,
            )
            layout(constraints.maxWidth, constraints.maxHeight) { popup.place(position.x, position.y) }
        }
    }
}


@Composable
internal fun ManagerPopupMenuItems(items: List<String>, selectedIndex: Int? = null, onSelect: (Int) -> Unit) {
    ListPopupColumn {
        items.forEachIndexed { index, label ->
            DropdownImpl(
                text = managerText(label),
                optionSize = items.size,
                isSelected = index == selectedIndex,
                index = index,
                onSelectedIndexChange = onSelect,
            )
        }
    }
}

@Composable
internal fun ManagerAnchoredPopup(
    settings: ManagerSettings,
    items: List<String>,
    onSelect: (Int) -> Unit,
    selectedIndex: Int? = null,
    choiceTitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    content: @Composable (openMenu: () -> Unit) -> Unit,
) {
    if (LocalDemoScene.current != null) {
        if (choiceTitle != null && selectedIndex != null && selectedIndex in items.indices) {
            DemoChoice(choiceTitle, items, selectedIndex, onSelect, leading)
        } else DemoMenu(items, selectedIndex, onSelect, content)
        return
    }
    val liquid = settings.liquidGlassEnabled && !settings.solidBarEnabled
    val open = LocalOpenManagerPopupMenu.current
    val anchor = remember { arrayOf(Rect.Zero) }
    var expanded by remember(liquid) { mutableStateOf(false) }

    Box(Modifier.onGloballyPositioned { anchor[0] = it.boundsInRoot() }) {
        content {
            if (!liquid) expanded = true
            else if (!anchor[0].isEmpty) open(ManagerPopupMenu(anchor[0], items, onSelect, selectedIndex))
        }
        if (!liquid) {
            WindowListPopup(
                show = expanded,
                popupPositionProvider = ListPopupDefaults.DropdownPositionProvider,
                alignment = PopupPositionProvider.Align.End,
                onDismissRequest = { expanded = false },
            ) {
                ManagerPopupMenuItems(items, selectedIndex) { index ->
                    expanded = false
                    onSelect(index)
                }
            }
        }
    }
}

private enum class ShortcutOption(val label: String) {
    OFF("关闭"), SEARCH("搜索"), PUBLISH("发布"), CAMERA("拍照"), CREATE("创作"),
}

internal val shortcutMenuTargets = setOf("xianyu", "zhihu", "tieba", "youtube", "wechat")

@Composable
internal fun ManagerShortcutMenu(
    settings: ManagerSettings,
    target: io.github.offlineglass.targets.TargetSpec,
    config: io.github.offlineglass.config.GlassConfig,
    actions: UiActions,
    content: @Composable (selected: String, openMenu: () -> Unit) -> Unit,
) {
    if (target.key == "wechat") {
        val items = listOf("无", "折叠置顶聊天")
        val selected = if (config.wechatDetachedFoldButton) 1 else 0
        ManagerAnchoredPopup(
            settings = settings,
            items = items,
            selectedIndex = selected,
            choiceTitle = "独立快捷键",
            onSelect = { index ->
                if (index != selected) {
                    actions.setAppConfig(target.packageName, config.copy(wechatDetachedFoldButton = index == 1))
                }
            },
        ) { openMenu -> content(items[selected], openMenu) }
        return
    }
    val postOption = when (target.key) {
        "bilibili_in", "hongguo" -> null
        "xianyu" -> ShortcutOption.CAMERA
        "youtube" -> ShortcutOption.CREATE
        else -> ShortcutOption.PUBLISH
    }
    val searchSupported = target.key in setOf("bilibili", "bilibili_in", "douyin", "tiktok", "hongguo", "xhs")
    val options = if (target.key == "xhs") {
        listOf(ShortcutOption.OFF, ShortcutOption.PUBLISH, ShortcutOption.SEARCH)
    } else listOfNotNull(ShortcutOption.OFF, ShortcutOption.SEARCH.takeIf { searchSupported }, postOption)
    val searchEnabled = when (target.key) {
        "bilibili" -> config.bilibiliDetachedSearch
        "bilibili_in" -> config.bilibiliInDetachedSearch
        "douyin" -> config.douyinTopBar && config.douyinDetachedSearch
        "tiktok" -> config.tiktokDetachedSearch
        "hongguo" -> config.hongguoDetachedSearch
        "xhs" -> config.xhsDetachedSearch
        else -> false
    }
    val selected = when {
        searchEnabled -> ShortcutOption.SEARCH
        config.detachedPublish && postOption != null -> postOption
        else -> ShortcutOption.OFF
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val searchNeedsSlot = managerText("请至少关闭一个页面开关")
    val searchNeedsTopBar = managerText("请先开启液态玻璃顶栏")
    val publishNeedsPage = managerText("请至少开启一个其他页面开关")
    // The existing five-slot adapters reserve slot 2 for their native action.
    val publishBit = 1 shl 2
    val navigationMask = 31 xor publishBit
    ManagerAnchoredPopup(
        settings = settings,
        items = options.map(ShortcutOption::label),
        selectedIndex = options.indexOf(selected),
        choiceTitle = "独立快捷键",
        onSelect = { index ->
            val option = options[index]
            if (option != selected) {
                val search = option == ShortcutOption.SEARCH
                val publish = option == postOption
                val problem = when {
                    search && target.key == "bilibili" && config.hiddenMask and 31 == 0 -> searchNeedsSlot
                    search && target.key == "douyin" && !config.douyinTopBar -> searchNeedsTopBar
                    publish && config.hiddenMask and navigationMask == navigationMask -> publishNeedsPage
                    else -> null
                }
                if (problem != null) {
                    android.widget.Toast.makeText(context, problem, android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    val hiddenMask = if (publish) config.hiddenMask and publishBit.inv() else config.hiddenMask
                    val next = when (target.key) {
                        "bilibili_in" -> config.copy(bilibiliInDetachedSearch = search)
                        "bilibili" -> config.copy(bilibiliDetachedSearch = search, detachedPublish = publish, hiddenMask = hiddenMask)
                        "douyin" -> config.copy(douyinDetachedSearch = search, detachedPublish = publish, hiddenMask = hiddenMask)
                        "tiktok" -> config.copy(tiktokDetachedSearch = search, detachedPublish = publish, hiddenMask = hiddenMask)
                        "hongguo" -> config.copy(hongguoDetachedSearch = search)
                        "xhs" -> config.copy(xhsDetachedSearch = search, detachedPublish = publish, hiddenMask = hiddenMask)
                        "tieba", "youtube" -> config.copy(
                            detachedPublish = publish,
                            hiddenMask = hiddenMask,
                            showPostButton = publish || config.showPostButton,
                        )
                        else -> config.copy(detachedPublish = publish, hiddenMask = hiddenMask)
                    }
                    actions.setAppConfig(target.packageName, next)
                }
            }
        },
    ) { openMenu -> content(selected.label, openMenu) }
}
