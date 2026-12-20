package io.github.offlineglass.ui

import androidx.compose.foundation.layout.offset

import kotlin.math.roundToInt

import io.github.offlineglass.hook.adapters.mi_home.HomeMenuBlurControl
import io.github.offlineglass.hook.adapters.securitycenter.SECURITY_KEY
import io.github.offlineglass.hook.adapters.securitycenter.SIDEBAR_TITLE
import io.github.offlineglass.config.SidebarMode
import io.github.offlineglass.config.SidebarGlassSettings
import io.github.offlineglass.hook.adapters.personalassistant.ASSISTANT_TARGET_KEY
import io.github.offlineglass.hook.adapters.personalassistant.ASSISTANT_TARGET_SUMMARY

import io.github.offlineglass.rendering.postureDropShadow

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import io.github.offlineglass.hook.adapters.systemui.formatSystemUiButtonBlurPx
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.offlineglass.config.ColorMode
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.DouyinTopChannels
import io.github.offlineglass.config.TikTokTopChannels
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.config.UiMode
import io.github.offlineglass.targets.AppCatalog
import io.github.offlineglass.targets.TargetSpec
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import io.github.offlineglass.ui.ManagerStyleCard as Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TextButton
import io.github.offlineglass.ui.ManagerStyleSlider as Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import io.github.offlineglass.ui.ManagerMiuixText as Text
import io.github.offlineglass.ui.ManagerArrowPreference as ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import io.github.offlineglass.ui.ManagerStyleSwitchPreference as SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

@Composable
fun MiuixManager(
    settings: ManagerSettings,
    selectedPage: ManagerPage,
    onSelectedPage: (ManagerPage) -> Unit,
    actions: UiActions,
) {
    var previewGlass by remember { mutableStateOf(settings.glass) }
    LaunchedEffect(settings.glass) { previewGlass = settings.glass }
    val previewActions = actions.copy(previewGlassConfig = {
        val next = it.normalized()
        if (next.glassmioEnabled && next.glasmioFace != previewGlass.glasmioFace)
            actions.previewGlassConfig(next)
        previewGlass = next
    })
    var homeSubpageName by rememberSaveable { mutableStateOf(ManagerHomeSubpage.NONE.name) }
    val homeSubpage = ManagerHomeSubpage.entries.firstOrNull { it.name == homeSubpageName }
        ?: ManagerHomeSubpage.NONE
    BackHandler(enabled = selectedPage == ManagerPage.HOME && homeSubpage != ManagerHomeSubpage.NONE) {
        homeSubpageName = ManagerHomeSubpage.NONE.name
    }
    var entryTargetKey by rememberSaveable { mutableStateOf<String?>(null) }
    val detailRoute = entryTargetKey?.removePrefix("${HyperOsApps.route}/")
    val outlineToolbar = LocalOutlineToolbar.current?.value
    val stackPage = LocalControlCenterStackPage.current
    val editingStack = detailRoute == SystemUiSection.SHADE.route && stackPage?.value != null
    val entryTarget = detailRoute?.let(HyperOsApps::targetForRoute)
    val scrollBehavior = MiuixScrollBehavior()
    val surfaceColor = MiuixTheme.colorScheme.surface
    // Both liquid modes share the page. Only the bottom bar chooses a renderer.
    val scene = rememberManagerGlasmioScene(surfaceColor)
    val pageScene = scene.takeIf { settings.liquidGlassEnabled && !settings.solidBarEnabled }
    val glasmioScene = pageScene.takeIf { settings.glass.glassmioEnabled }
    val glassBackdrop = rememberLayerBackdrop {
        // Keep the scene opaque before recording it.  Without the explicit
        // surface the transparent Scaffold layer is composited as black by
        // RenderEffect, which is what produced the dead-black manager bar.
        drawRect(surfaceColor)
        drawContent()
    }
    val pagerState = rememberManagerPagerState(selectedPage) { page ->
        if (page != ManagerPage.HOME) homeSubpageName = ManagerHomeSubpage.NONE.name
        onSelectedPage(page)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalDemoScene provides pageScene) {
    ManagerSearchHost(scene, joinControls = glasmioScene != null, results = { query, padding, dismiss ->
        MiuixAppList(settings, padding, actions, query, { key ->
            dismiss()
            entryTargetKey = key
            homeSubpageName = ManagerHomeSubpage.NONE.name
            onSelectedPage(ManagerPage.APPS)
        })
    }) { dock ->
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            ManagerPagerTopBar(pagerState) { page ->
                val appDetail = entryTarget.takeIf { page == ManagerPage.APPS }
                ManagerCompactTopBar(
                    stacked = appDetail != null,
                    versionWarning = appDetail?.let { settings.mismatchedVersion(it.packageName) },
                    title = when {
                        page == ManagerPage.HOME && homeSubpage != ManagerHomeSubpage.NONE -> homeSubpage.title
                        page == ManagerPage.APPS && editingStack -> "叠放组件"
                        page == ManagerPage.APPS && detailRoute == "mi_home/shortcut-menu" -> "长按菜单"
                        page == ManagerPage.APPS && entryTargetKey in setOf(DouyinTopChannels.SETTINGS_ROUTE, TikTokTopChannels.ROUTE) -> "选择常驻顶栏页面"
                        page == ManagerPage.APPS -> HomeParameterSection.forRoute(detailRoute)?.title
                            ?: SystemUiSection.forRoute(detailRoute)?.title
                            ?: entryTarget?.displayName ?: page.title
                        else -> page.title
                    },
                    onBack = when {
                        page == ManagerPage.HOME && homeSubpage != ManagerHomeSubpage.NONE -> ({ homeSubpageName = ManagerHomeSubpage.NONE.name })
                        page == ManagerPage.APPS && editingStack -> ({ stackPage?.value = null })
                        page == ManagerPage.APPS && entryTarget != null -> ({
                            entryTargetKey = SystemUiSection.parentRoute(entryTargetKey)
                        })
                        else -> null
                    },
                    hint = outlineToolbar?.hint.takeIf { page == ManagerPage.APPS && detailRoute == SystemUiSection.SHADE.route && !editingStack },
                    endPadding = if (page == ManagerPage.APPS && detailRoute == SystemUiSection.SHADE.route && !editingStack)
                        outlineToolbar?.end ?: 16.dp else 16.dp,
                    trailingAction = {
                        if (page == ManagerPage.SETTINGS) {
                            RestoreParametersButton { restoreSettingsSliders(settings, previewActions) }
                        } else if (page == ManagerPage.APPS && !editingStack) {
                            if (detailRoute == SystemUiSection.SHADE.route || detailRoute == SystemUiSection.LOCKSCREEN.route) ShadeMaterialAction {
                                entryTargetKey = entryTargetKey?.let { "$it/material" }
                            } else if (detailRoute == SystemUiSection.SHADE_MATERIAL.route && entryTarget != null) {
                                RestoreShadeMaterialAction(entryTarget.packageName, settings, actions)
                            } else if (detailRoute == ASSISTANT_TARGET_KEY) {
                                RestoreParametersButton(actions.restoreAssistant)
                            } else if (detailRoute == SECURITY_KEY) {
                                if (settings.sidebarSelection == SidebarMode.LEGACY) RestoreParametersButton(actions.restoreSidebar)
                            } else if (entryTarget != null && (detailRoute == HomeParameterSection.MATERIAL.route ||
                                detailRoute == "mi_home/shortcut-menu")) {
                                RestoreDesktopParameters(entryTarget.packageName, detailRoute == "mi_home/shortcut-menu", settings, actions)
                            } else if (detailRoute == HomeParameterSection.DOCK.route) {
                                RestoreDockAction(settings, actions)
                            } else if (detailRoute != SystemUiSection.LOCK_MATERIAL.route) {
                                if (entryTarget != null && detailRoute == entryTarget.key)
                                    DefaultOrderButton(entryTarget, settings, actions)
                                HyperOsRestartAction(entryTargetKey, entryTarget, settings)
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (selectedPage != ManagerPage.APPS || detailRoute != SystemUiSection.SHADE.route) ManagerBottomBarVisibility(
                visible = !(selectedPage == ManagerPage.APPS && entryTarget != null),
                heightDp = managerBottomBarSlotHeight(previewGlass),
            ) {
            if (selectedPage != ManagerPage.HOME || homeSubpage == ManagerHomeSubpage.NONE) dock(previewGlass) { ManagerGlassBottomBar(
                selectedPage = selectedPage,
                onSelectedPage = { page ->
                    if (page != ManagerPage.HOME) homeSubpageName = ManagerHomeSubpage.NONE.name
                    onSelectedPage(page)
                },
                selectedColor = MiuixTheme.colorScheme.primary,
                unselectedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                backdrop = glassBackdrop,
                glasmioScene = glasmioScene,
                glasmioFace = previewGlass.glasmioFace,
                containerColor = MiuixTheme.colorScheme.surfaceContainer,
                dynamicColor = settings.dynamicColor,
                liquidGlassEnabled = settings.liquidGlassEnabled,
                solidBarEnabled = settings.solidBarEnabled,
                postureEffectsEnabled = settings.glass.postureEffectsEnabled,
                indicatorInteractionLightEnabled = settings.glass.indicatorInteractionLightEnabled,
                simplifyTabSwitch = settings.glass.simplifyTabSwitch,
                outlineEnabled = settings.outlineEnabled,
                blurRadius = previewGlass.blurRadius,
                cornerRadiusPercent = previewGlass.cornerRadiusPercent,
                cornerSmoothing = previewGlass.cornerSmoothing,
                barHeight = previewGlass.managerBarHeight,
                darkBarHighlightStrength = previewGlass.darkBarHighlightStrength,
                lightAlpha = previewGlass.managerFaceAlpha,
                darkAlpha = previewGlass.darkAlpha,
                classicNavigation = previewGlass.classicNavigation,
                bottomBarMarginPercent = previewGlass.bottomBarMarginPercent,
                iconOnly = previewGlass.bottomBarIconOnly,
            ) }
            }
        },
        popupHost = {},
    ) { innerPadding ->
        ManagerPageScene(scene, innerPadding,
            bottomBlur = settings.glass.bottomGradientBlurEnabled &&
                (selectedPage != ManagerPage.HOME || homeSubpage == ManagerHomeSubpage.NONE) &&
                (selectedPage != ManagerPage.APPS || (entryTarget == null && detailRoute != SystemUiSection.SHADE.route)),
            pageModifier = if (glasmioScene == null) Modifier.layerBackdrop(glassBackdrop) else Modifier) {
            ManagerPagePager(
                pagerState = pagerState,
                allowSwipe = selectedPage != ManagerPage.APPS ||
                    (detailRoute != SystemUiSection.SHADE.route &&
                        detailRoute?.startsWith(SystemUiSection.SHADE.route + "/") != true),
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                when (page) {
                ManagerPage.HOME -> AnimatedContent(
                    targetState = homeSubpage,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        val pushing = initialState == ManagerHomeSubpage.NONE && targetState != ManagerHomeSubpage.NONE
                        (slideInHorizontally { width -> if (pushing) width else -width } + fadeIn()) togetherWith
                            (slideOutHorizontally { width -> if (pushing) -width else width } + fadeOut())
                    },
                    label = "miuix-home-subpage",
                ) { route ->
                    if (route == ManagerHomeSubpage.NONE) {
                        MiuixHome(settings, innerPadding, actions) { homeSubpageName = it.name }
                    } else {
                        MiuixHomeSubpage(route, innerPadding, settings, actions)
                    }
                }
                ManagerPage.APPS -> MiuixApps(
                    settings = settings,
                    padding = innerPadding,
                actions = previewActions,
                    isActive = selectedPage == ManagerPage.APPS,
                    entryTargetKey = entryTargetKey,
                    onEntryTargetChange = { entryTargetKey = it },
                )
                ManagerPage.SETTINGS -> MiuixSettings(settings, innerPadding, previewActions)
                }
            }
        }
    }
    }
    }
}

@Composable
internal fun LiquidHomeGroup(
    settings: ManagerSettings,
    actions: UiActions,
    onOpenSubpage: (ManagerHomeSubpage) -> Unit,
) {
    Card(Modifier.fillMaxWidth(), allowTilt = false) {
        ManagerLanguageMenu(settings, actions) { }
        ArrowPreference(
            title = "赞助本项目",
            summary = "如果 LiquidTab 对你有帮助，欢迎赞助本项目",
            startAction = { ManagerHomeLeadingIcon(Icons.Filled.Coffee, tone = HomeIconTone.ORANGE) },
            onClick = { onOpenSubpage(ManagerHomeSubpage.DONATION) },
        )
        ArrowPreference(
            title = "作者",
            summary = "了解作者与 LiquidTab 项目",
            startAction = { ManagerHomeLeadingIcon(androidx.compose.material.icons.Icons.Filled.Person, tone = HomeIconTone.PINK) },
            onClick = { onOpenSubpage(ManagerHomeSubpage.AUTHOR) },
        )
        ArrowPreference(
            title = "致谢",
            summary = "查看本模块使用的开源项目与依赖",
            startAction = { ManagerHomeLeadingIcon(Icons.Filled.LocalFlorist, tone = HomeIconTone.PINK) },
            onClick = { onOpenSubpage(ManagerHomeSubpage.ACKNOWLEDGEMENTS) },
        )
        io.github.neoruaa.glasmio.ui.GlasmioListRow(
            title = managerText("离线与隐私"),
            subtitle = managerText("模块没有网络权限；所有设置、状态和渲染数据都留在设备本地。"),
            leading = { ManagerHomeLeadingIcon(Icons.Rounded.CloudOff, tone = HomeIconTone.TEAL) },
        )
    }
}

@Composable
private fun MiuixHome(
    settings: ManagerSettings,
    padding: PaddingValues,
    actions: UiActions,
    onOpenSubpage: (ManagerHomeSubpage) -> Unit,
) {
    val groupedHome = LocalDemoScene.current != null
    val activeRecently = System.currentTimeMillis() - settings.lastActiveTime < 10 * 60_000L
    MiuixList(padding) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.defaultColors(
                    color = managerStatusCardColor(),
                ),
            ) {
                Row(
                    // The 48dp status vector has a 4dp internal circle inset.
                    // Its visible edge starts at the other cards' 16dp line.
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 17.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(
                        if (activeRecently) Icons.Rounded.CheckCircle else Icons.Rounded.OfflineBolt,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = ManagerStatusIconGreen,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "LiquidTab ${io.github.offlineglass.BuildConfig.VERSION_NAME.substringBefore('-').substringBefore('+')}",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        if (groupedHome) {
            item { LiquidHomeGroup(settings, actions, onOpenSubpage) }
            return@MiuixList
        }
        item {
            ManagerLanguageMenu(settings, actions) { openMenu ->
                Card(Modifier.fillMaxWidth()) {
                    ArrowPreference(title = "语言/Language", summary = "选择模块界面的显示语言",
                        startAction = { ManagerHomeLeadingIcon(androidx.compose.material.icons.Icons.Default.Language) },
                        onClick = openMenu)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "赞助本项目",
                    summary = "如果 LiquidTab 对你有帮助，欢迎赞助本项目",
                    startAction = { ManagerHomeLeadingIcon(Icons.Filled.Coffee, tone = HomeIconTone.ORANGE) },
                    onClick = { onOpenSubpage(ManagerHomeSubpage.DONATION) },
                )
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "作者",
                    summary = "了解作者与 LiquidTab 项目",
                    startAction = { ManagerHomeLeadingIcon(androidx.compose.material.icons.Icons.Filled.Person, tone = HomeIconTone.PINK) },
                    onClick = { onOpenSubpage(ManagerHomeSubpage.AUTHOR) },
                )
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "致谢",
                    summary = "查看本模块使用的开源项目与依赖",
                    startAction = { ManagerHomeLeadingIcon(Icons.Filled.LocalFlorist, tone = HomeIconTone.PINK) },
                    onClick = { onOpenSubpage(ManagerHomeSubpage.ACKNOWLEDGEMENTS) },
                )
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ManagerHomeLeadingIcon(Icons.Rounded.CloudOff, tone = HomeIconTone.TEAL)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("离线与隐私", style = MiuixTheme.textStyles.body1)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "模块没有网络权限；所有设置、状态和渲染数据都留在设备本地。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiuixHomeSubpage(page: ManagerHomeSubpage, padding: PaddingValues, settings: ManagerSettings, actions: UiActions) {
    val uriHandler = LocalUriHandler.current
    MiuixList(padding) {
        when (page) {
            ManagerHomeSubpage.AUTHOR -> { item { AuthorInfoContent(miuix = true) } }
            ManagerHomeSubpage.DONATION -> {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            DonationQrImage()
                            Spacer(Modifier.height(10.dp))
                            Text("感谢你的支持", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                }

            }
            ManagerHomeSubpage.ACKNOWLEDGEMENTS -> {
                item { TopBarLayoutContributorCard(miuix = true) }
                item { BilibiliSearchContributorCard(miuix = true) }
                item { GlasmioContributorCard(miuix = true) }
                item {
                    Text(
                        "感谢以下开源项目为 LiquidTab 提供基础能力。",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                item { MiuixAcknowledgementCard("AndroidX Jetpack Compose", "BOM 2026.06.01；Activity Compose 1.13.0、Animation、Foundation、Material Icons Extended、Material 3 1.5.0-alpha24、UI 与 Tooling Preview") }
                item { MiuixAcknowledgementCard("AndroidX Navigation", "Navigation 3 Runtime 1.1.4 与 NavigationEvent Compose 1.1.2") }
                item { MiuixAcknowledgementCard("AndroidX Graphics Shapes", "连续曲线与几何形状支持（1.1.0）") }
                item { MiuixAcknowledgementCard("Miuix KMP", "UI、图标、Preference、Blur、Squircle 与 Navigation 3 UI（均为 0.9.3）") }
                item { MiuixAcknowledgementCard("Glasmio", managerText("液态玻璃控件与动画。点击查看开源项目。"), "https://github.com/NEORUAA/Glasmio") }
                item { MiuixAcknowledgementCard("kyant0 / AndroidLiquidGlass", "感谢 Kyant 的开源液态玻璃实现。本模块参考 LiquidButton，改编折射着色器，并使用 LiquidToggle、LiquidSlider 示例实现可选的 iOS 风格控件。许可证：Apache-2.0。点击查看开源项目。", "https://github.com/Kyant0/AndroidLiquidGlass") }
                item { MiuixAcknowledgementCard("LSPosed HiddenApiBypass", "隐藏 API 访问兼容层（6.1）") }
                item { MiuixAcknowledgementCard("LSPosed API", "模块接口由项目内的编译期桩提供，运行时由 LSPosed 环境承载") }
            }
            ManagerHomeSubpage.NONE -> Unit
        }
    }
}

@Composable
private fun MiuixAcknowledgementCard(title: String, summary: String, url: String? = null) {
    val uriHandler = LocalUriHandler.current
    Card(Modifier.fillMaxWidth().then(if (url != null) Modifier.clickable { uriHandler.openUri(url) } else Modifier)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(title, style = MiuixTheme.textStyles.body1)
            Spacer(Modifier.height(3.dp))
            Text(summary, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun MiuixMetricCard(title: String, value: String, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(18.dp)) {
            Text(value, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(title, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun MiuixApps(
    settings: ManagerSettings,
    padding: PaddingValues,
    actions: UiActions,
    isActive: Boolean,
    entryTargetKey: String?,
    onEntryTargetChange: (String?) -> Unit,
) {
    val listState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    BackHandler(enabled = isActive && entryTargetKey != null) {
        onEntryTargetChange(SystemUiSection.parentRoute(entryTargetKey))
    }
    // Ordinary transitions for both toolbar and system back. Navigation's
    // predictive scene previously consumed system pop with a None transition.
    AnimatedContent(
        targetState = entryTargetKey,
        modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface).clipToBounds(),
        transitionSpec = {
            val pushing = (targetState?.count { it == '/' } ?: -1) > (initialState?.count { it == '/' } ?: -1)
            (slideInHorizontally { if (pushing) it else -it } + fadeIn()) togetherWith
                (slideOutHorizontally { if (pushing) -it else it } + fadeOut())
        },
        label = "miuix-app-detail",
    ) { route ->
        val key = route?.removePrefix("${HyperOsApps.route}/")
        val openDetail: (String?) -> Unit = { child ->
            onEntryTargetChange(if (route != key && child != null) "${HyperOsApps.route}/$child" else child)
        }
        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
            if (key == null) {
                listState.SaveableStateProvider("apps") {
                    MiuixAppList(settings, padding, actions, "", onEntryTargetChange)
                }
            } else if (key == HyperOsApps.route) {
                if (HyperOsApps.isVisible(settings.installedPackages)) {
                    listState.SaveableStateProvider("hyperos") {
                        MiuixAppList(settings, padding, actions, "", { child ->
                            onEntryTargetChange(child?.let { "${HyperOsApps.route}/$it" })
                        }, insideHyperOs = true)
                    }
                }
            } else {
                val target = AppCatalog.uiTargets.firstOrNull { it.key == key.substringBefore('/') }
                val homeSection = HomeParameterSection.forRoute(key)
                if (target != null) {
                    if (key == DouyinTopChannels.SETTINGS_ROUTE) MiuixDouyinTopChannels(target, settings, padding, actions)
                    else if (key == TikTokTopChannels.ROUTE) MiuixTikTokTopChannels(target, settings, padding, actions)
                    else if (key == "mi_home/shortcut-menu") MiuixHomeMenuSettings(target, settings, padding, actions)
                    else if (homeSection != null) MiuixHomeParameters(homeSection, target, settings, padding, actions)
                    else if (key == SECURITY_KEY) MiuixList(padding) {
                        item { SidebarMaterialMenu(settings, actions) { selected, open ->
                            Card(Modifier.fillMaxWidth(), allowTilt = false) {
                                ArrowPreference(title = SIDEBAR_TITLE, summary = selected, onClick = open)
                            }
                        } }
                        if (settings.sidebarSelection == SidebarMode.LEGACY) item {
                            val config = settings.appConfigs[target.packageName]
                            ManagerSliderGroup {
                                MiuixEffectSlider("背景模糊半径",
                                    config?.sidebarGlassBlurDp ?: SidebarGlassSettings.DEFAULT_BLUR,
                                    SidebarGlassSettings.blurRange, detents = listOf(SliderDetent(2f, "2 dp")), valueSuffix = " dp", onChange = actions.setSidebarGlassBlur)
                                MiuixEffectSlider("折射范围",
                                    config?.sidebarGlassRefractionRangeDp ?: SidebarGlassSettings.DEFAULT_REFRACTION_RANGE,
                                    SidebarGlassSettings.refractionRange, detents = listOf(SliderDetent(25f, "25 dp")), valueSuffix = " dp",
                                    onChange = actions.setSidebarGlassRefractionRange)
                                MiuixEffectSlider("折射强度",
                                    config?.sidebarGlassRefractionStrengthPercent ?: SidebarGlassSettings.DEFAULT_REFRACTION_STRENGTH,
                                    SidebarGlassSettings.strengthRange, detents = listOf(SliderDetent(150f, "150%")), valueSuffix = "%",
                                    onChange = actions.setSidebarGlassRefractionStrength)
                            }
                        }
                    }
                    else if (key == ASSISTANT_TARGET_KEY) MiuixAssistantSettings(
                        padding, settings.appConfigs[target.packageName]?.assistantBackdropBlurPercent ?: 100,
                        actions.setAssistantBackdropBlur,
                        settings.appConfigs[target.packageName]?.assistantWidgetTintPercent ?: 24, actions.setAssistantWidgetTint,
                        settings.assistantDesktopScalePercent, actions.setAssistantDesktopScale,
                    )
                    else if (io.github.offlineglass.BuildConfig.INCLUDE_SYSTEM_UI && target.key == "systemui") MiuixSystemUiSettings(
                        target, settings, padding, actions, SystemUiSection.forRoute(key), openDetail,
                    )
                    else MiuixAppOverride(target, settings, padding, actions, openDetail)
                }
            }
        }
    }
}

@Composable
private fun MiuixAppList(
    settings: ManagerSettings,
    padding: PaddingValues,
    actions: UiActions,
    query: String,
    onEntryTargetChange: (String?) -> Unit,
    insideHyperOs: Boolean = false,
) {
    val sections = remember(query, settings.installedPackages, settings.language, settings.appEnabled, insideHyperOs) {
        val targets = HyperOsApps.listTargets(settings, query, insideHyperOs)
        managerAppSections(targets, settings.appEnabled, insideHyperOs)
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val index = remember(sections, insideHyperOs) {
        if (insideHyperOs) emptyList() else managerAppIndex(sections, leadingItems = 0)
    }
    val surface = MiuixTheme.colorScheme.surface
    val listBackdrop = rememberLayerBackdrop { drawRect(surface); drawContent() }
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().layerBackdrop(listBackdrop)) {
    MiuixList(PaddingValues(top = padding.calculateTopPadding(),
        bottom = padding.calculateBottomPadding()),
        state = listState) {
        for (section in sections) {
            items(section.apps, key = { it.packageName }) { target ->
                val version = settings.displayVersion(target.packageName)
                val subtitle = when {
                    target.key == HyperOsApps.route -> version ?: "版本未知"
                    version != null -> version
                    target.packageName in settings.installedPackages -> "版本未知"
                    else -> "未安装"
                }
                val mismatch = settings.mismatchedVersion(target.packageName) != null
                Card(Modifier.fillMaxWidth(), allowTilt = false) {
                    ArrowPreference(
                        title = target.displayName,
                        summary = subtitle,
                        versionMismatch = mismatch,
                        startAction = {
                            // Keep the label column fixed, including when the version wraps.
                            val shift = if (LocalDemoScene.current != null) appIconInset - 16.dp else 0.dp
                            AppIcon(target.packageName, target.displayName, Modifier.offset(x = shift).padding(end = 8.dp))
                        },
                        endActions = {
                            ManagerStyleSwitch(
                                checked = HyperOsApps.isEnabled(target, settings),
                                onCheckedChange = { HyperOsApps.setEnabled(target, it, settings, actions) },
                            )
                        },
                        onClick = { onEntryTargetChange(target.key) },
                    )
                }
            }
        }
    }
    }
    }
    ManagerAppAlphabet(index, listState, settings, listBackdrop,
        MiuixTheme.colorScheme.surfaceContainer, MiuixTheme.colorScheme.onSurface,
        MiuixTheme.colorScheme.primary, MiuixTheme.colorScheme.onPrimary,
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()),
    )
}

@Composable
private fun MiuixDouyinTopChannels(target: TargetSpec, settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    val pins = DouyinTopChannels.pins(DouyinTopChannels.DEFAULT_PINS)
    val channels = DouyinTopChannels.ordered(settings.douyinTopChannels, DouyinTopChannels.DEFAULT_PINS)
    MiuixList(padding) {
        item {
            Text(if (channels.isEmpty()) "正在读取已安装抖音的频道列表…"
                else "关注、直播、推荐常驻；其余标签仅在显示该页面时出现。标签始终按原生页面顺序排列，切换时连续过渡。",
                modifier = Modifier.padding(16.dp))
        }
        items(channels, key = { it.id }) { channel ->
            val checked = channel.id in pins
            Card(Modifier.fillMaxWidth().animateItem()) {
                SwitchPreference(
                    title = channel.label,
                    summary = if (checked) "常驻顶栏 · 按原生页面顺序排列" else "仅在显示该页面时出现",
                    checked = checked,
                    enabled = false,
                    onCheckedChange = {},
                )
            }
        }
    }
}

@Composable
private fun MiuixTikTokTopChannels(target: TargetSpec, settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    val pins = TikTokTopChannels.pins(config.tiktokPinnedTabs)
    val channels = TikTokTopChannels.ordered(settings.tiktokTopChannels, config.tiktokPinnedTabs)
    MiuixList(padding) {
        item {
            Text(if (channels.isEmpty()) "正在读取已安装 TikTok的频道列表…"
                else "已选择 ${pins.size}/3。先开启的页面在最右侧，后开启的依次向左排列；其余位置跟随当前页面。",
                modifier = Modifier.padding(16.dp))
        }
        items(channels, key = { it.id }) { channel ->
            val checked = channel.id in pins
            Card(Modifier.fillMaxWidth().animateItem()) {
                SwitchPreference(
                    title = channel.label,
                    summary = if (checked) "常驻顶栏 · 从右第 ${pins.indexOf(channel.id)+1} 位"
                        else if (pins.size >= TikTokTopChannels.MAX_PINS) "已选满三个，关闭一个后可继续选择" else "不常驻",
                    checked = checked,
                    enabled = checked || pins.size < TikTokTopChannels.MAX_PINS,
                    onCheckedChange = { enabled -> actions.setAppConfig(target.packageName,
                        config.copy(tiktokPinnedTabs = TikTokTopChannels.toggle(config.tiktokPinnedTabs, channel.id, enabled))) },
                )
            }
        }
    }
}

@Composable
private fun MiuixAssistantSettings(padding: PaddingValues, blurPercent: Int, onBlurChange: (Int) -> Unit,
    tintPercent: Int, onTintChange: (Int) -> Unit,
    scalePercent: Int, onScaleChange: (Int) -> Unit) {
    MiuixList(padding) {
        item {
            Card(Modifier.fillMaxWidth(), allowTilt = false) {
                MiuixEffectSlider(
                    managerText(ASSISTANT_BLUR_TITLE) + "\n" + managerText(ASSISTANT_BLUR_SUMMARY),
                    blurPercent.toFloat(), 0f..100f, detents = listOf(SliderDetent(30f, "30%")),
                    valueFormatter = { "${it.roundToInt()}%" },
                ) { value ->
                    val percent = value.roundToInt()
                    if (percent != blurPercent) onBlurChange(percent)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), allowTilt = false) {
                MiuixEffectSlider(
                    managerText(ASSISTANT_TINT_TITLE),
                    tintPercent.toFloat(), 0f..100f, detents = listOf(SliderDetent(25f, "25%")),
                    valueFormatter = { "${it.roundToInt()}%" },
                ) { value ->
                    val percent = value.roundToInt()
                    if (percent != tintPercent) onTintChange(percent)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), allowTilt = false) {
                MiuixEffectSlider(
                    managerText(ASSISTANT_SCALE_TITLE),
                    scalePercent.toFloat(), 0f..100f, detents = listOf(SliderDetent(30f, "30%")),
                    valueFormatter = { "${it.roundToInt()}%" },
                ) { value ->
                    val percent = value.roundToInt()
                    if (percent != scalePercent) onScaleChange(percent)
                }
            }
        }
    }
}

@Composable
private fun MiuixSystemUiSettings(
    target: TargetSpec,
    settings: ManagerSettings,
    padding: PaddingValues,
    actions: UiActions,
    section: SystemUiSection?,
    onNavigate: (String) -> Unit,
) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    fun save(value: GlassConfig) = actions.setAppConfig(target.packageName, value)
    if (section == SystemUiSection.LOCKSCREEN) {
        LockScreenEditor(config, padding, miuix = true, settings = settings, save = ::save)
        return
    }
    if (section == SystemUiSection.LOCK_MATERIAL) {
        LockMaterialPage(config, padding, miuix = true, settings = settings, save = ::save)
        return
    }
    if (section == SystemUiSection.GESTURE_HINT) {
        MiuixList(padding) {
            item {
                Card { SwitchPreference(title = "自动隐藏", summary = "关闭后在应用内持续显示，桌面和最近任务仍隐藏。", checked = config.gestureHintAutoHide, onCheckedChange = { save(config.copy(gestureHintAutoHide = it)) }) }
            }
            item {
                Card { SwitchPreference(title = "跟随窗口", summary = "提示线随应用窗口移动，关闭后使用系统原生动效",
                    checked = config.gestureHintFollowWindow, onCheckedChange = { save(config.copy(gestureHintFollowWindow = it)) }) }
            }
        }
        return
    }
    if (section == null || section == SystemUiSection.ISLAND) {
        MiuixList(padding) {
            if (section == null) {
                items(SystemUiSection.entries.filter { SystemUiSection.parentRoute(it.route) == "systemui" }, key = { it.route }) { feature ->
                    Card(Modifier.fillMaxWidth(), allowTilt = false) {
                        ArrowPreference(
                            title = feature.title,
                            summary = feature.summary,
                            endActions = {
                                if (feature.hasSwitch) ManagerStyleSwitch(
                                    checked = feature.enabled(config),
                                    onCheckedChange = { save(feature.update(config, it)) },
                                )
                            },
                            onClick = { onNavigate(feature.route) },
                        )
                    }
                }
                item(key = "systemui_glasmio_curve") {
                    Card { SwitchPreference(title = "glasmio连续曲线", summary = "统一锁屏、侧边音量条、控制中心和通知中心的圆角",
                        checked = config.systemUiGlasmioCurve, onCheckedChange = { save(config.copy(systemUiGlasmioCurve = it)) }) }
                }
                if (io.github.offlineglass.BuildConfig.DEBUG_FUSION_TWO_ROWS) item {
                    ManagerSliderGroup {
                        MiuixEffectSlider("融合设备中心调试 · 模拟按键数量", config.systemUiFusionPreviewCount.toFloat(),
                            0f..4f, valueFormatter = { if (it.roundToInt() == 0) "关闭" else "${it.roundToInt()} 个" }) {
                            save(config.copy(systemUiFusionPreviewCount = it.roundToInt()))
                        }
                    }
                }
            } else {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        SwitchPreference(
                            title = "连续曲线",
                            summary = "收起时让边界和描边使用连续曲线。",
                            checked = config.systemUiIslandContinuousCorners,
                            onCheckedChange = { save(config.copy(systemUiIslandContinuousCorners = it)) },
                        )
                        SwitchPreference(
                            title = "始终显示描边",
                            summary = "收起时在浅色背景上也显示描边。",
                            checked = config.systemUiIslandAlwaysStroke,
                            onCheckedChange = { save(config.copy(systemUiIslandAlwaysStroke = it)) },
                        )
                        SwitchPreference(
                            title = "实时音频动画",
                            summary = "实验功能，柱条随当前媒体应用的音频变化。",
                            checked = config.systemUiIslandAudio,
                            onCheckedChange = { save(config.copy(systemUiIslandAudio = it)) },
                        )
                    }
                }
            }
        }
        return
    }
    if (section == SystemUiSection.SHADE) {
        ControlCenterOutlineEditor(config, padding, settings, ::save)
        return
    }
    if (section == SystemUiSection.SHADE_MATERIAL) {
        MiuixList(padding) {
            item {
                Card {
                    ArrowPreference(
                        title = "液态玻璃",
                        summary = "调节模糊与折射",
                        onClick = { onNavigate(SystemUiSection.SHADE_LIQUID.route) },
                        endActions = {
                            ManagerStyleSwitch(checked = config.usesShadeLiquidGlass,
                                onCheckedChange = { save(config.copy(systemUiShadeEnabled = it, systemUiShadeSoftGlass = !it)) })
                        },
                    )
                    SwitchPreference(title = "原生材质", summary = "使用系统原生材质。", checked = !config.usesShadeLiquidGlass, onCheckedChange = { save(config.copy(systemUiShadeSoftGlass = it, systemUiShadeEnabled = !it)) })
                }
            }
            item {
                ManagerSliderGroup {
                    MiuixEffectSlider("通知卡片圆角大小", config.systemUiNotificationCornerPercent, 0f..200f,
                        detents = listOf(SliderDetent(120f, "120%")), valueSuffix = "%") {
                        save(config.copy(systemUiNotificationCornerPercent = it))
                    }
                }
            }
        }
        return
    }
    if (section == SystemUiSection.SHADE_LIQUID) {
        val maximum = io.github.offlineglass.hook.adapters.systemui.rememberSystemUiNativeBlurMaximum()
        MiuixList(padding) {
            if (!config.usesShadeLiquidGlass) {
                item { Text("开启液态玻璃后可调节模糊与折射。", Modifier.padding(16.dp)) }
                return@MiuixList
            }
            item {
                if (maximum > 0) ManagerSliderGroup {
                    MiuixEffectSlider("背景模糊半径\n0 关闭模糊；原生上限 $maximum px。松手后自动保存并生效。",
                        maximum * config.systemUiBlurFraction, 0f..maximum.toFloat(), detents = listOf(SliderDetent(minOf(30, maximum).toFloat(), "${minOf(30, maximum)} px")),
                        valueFormatter = ::formatSystemUiButtonBlurPx) {
                        actions.setAppConfig(target.packageName, config.copy(systemUiBlurFraction =
                            io.github.offlineglass.hook.adapters.systemui.systemUiBlurFractionAtRadius(it, maximum)))
                    }
                } else Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        ManagerCardTitle("背景模糊半径")
                        ManagerCardDescription("等待系统报告原生上限，请先展开一次通知或控制中心。")
                    }
                }
            }
            item {
                ManagerSliderGroup {
                    MiuixEffectSlider("背景缩放幅度", config.systemUiShadeBackgroundScalePercent.toFloat(),
                        0f..100f, detents = listOf(SliderDetent(15f, "15%")), valueFormatter = { "${it.roundToInt()}%" }) {
                        save(config.copy(systemUiShadeBackgroundScalePercent = it.roundToInt()))
                    }
                    MiuixEffectSlider("背景混色强度", config.systemUiShadeBackgroundBlendPercent.toFloat(),
                        0f..100f, detents = listOf(SliderDetent(100f, "100%")), valueFormatter = { "${it.roundToInt()}%" }) {
                        save(config.copy(systemUiShadeBackgroundBlendPercent = it.roundToInt()))
                    }
                    MiuixEffectSlider("液态玻璃折射强度", config.systemUiShadeGlassStrength * 100f, 0f..(GlassConfig.MAX_SHADE_STRENGTH * 100f), detents = listOf(SliderDetent(300f, "300%")), valueSuffix = "%") {
                        actions.setAppConfig(target.packageName, config.copy(systemUiShadeGlassStrength = it / 100f))
                    }
                    MiuixEffectSlider("液态玻璃折射范围", config.systemUiShadeRefractionRange * 100f,
                        0f..(GlassConfig.MAX_SHADE_RANGE * 100f), detents = listOf(SliderDetent(170f, "170%")), valueSuffix = "%") {
                        save(config.copy(systemUiShadeRefractionRange = it / 100f))
                    }
                }
            }
        }
        return
    }
}

@Composable
private fun MiuixHomeParameters(
    section: HomeParameterSection,
    target: TargetSpec,
    settings: ManagerSettings,
    padding: PaddingValues,
    actions: UiActions,
) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    if (section == HomeParameterSection.DOCK) {
        HomeDockEditor(config, padding, actions, miuix = true)
        return
    }
    val description = if (section == HomeParameterSection.MATERIAL && config.homeLiquidGlassEnabled)
        HOME_MATERIAL_DESCRIPTION
    else if (section == HomeParameterSection.MATERIAL && !config.homeLiquidGlassEnabled)
        "按系统原有模糊强度的百分比调整。100% 保留原生效果。" else section.description
    MiuixList(padding) {
        item {
            ManagerSliderGroup {
                when (section) {
                    HomeParameterSection.DOCK -> Unit
                    HomeParameterSection.FOLDERS_AND_WIDGETS -> {
                        MiuixEffectSlider("大文件夹和小组件圆角大小", config.homeLargeFolderRadiusPercent, 0f..200f, valueSuffix = "%") {
                            actions.setAppConfig(target.packageName, config.copy(homeLargeFolderRadiusPercent = it))
                        }
                        if (!config.homeLiquidGlassEnabled) MiuixEffectSlider(
                            "负一屏小组件底色透明度",
                            100f - config.homeWidgetTintStrength, 0f..100f, valueSuffix = "%",
                            onChange = actions.setHomeWidgetTransparency,
                        )
                    }
                    HomeParameterSection.MATERIAL -> if (!config.homeLiquidGlassEnabled) {
                        HomeNativeParameters(config, actions, miuix = true)
                    } else {
                        MiuixEffectSlider("小组件透明度", (100f - config.homeWidgetTintStrength).coerceIn(60f, 100f), 60f..100f, valueSuffix = "%", onChange = actions.setHomeWidgetTransparency)
                        MiuixEffectSlider("模糊半径", config.homeGlassBlurRadius, 0f..16f, detents = listOf(SliderDetent(0f, "0")), onChange = actions.setHomeGlassBlur)
                        MiuixEffectSlider("折射强度", config.homeGlassRefractionPercent, 0f..GlassConfig.MAX_HOME_GLASS_REFRACTION_PERCENT, detents = listOf(SliderDetent(350f, "350%")), valueSuffix = "%") {
                            actions.setAppConfig(target.packageName, config.copy(homeGlassRefractionPercent = it))
                        }
                    }
                }
            }
        }
        description?.let { description ->
            item { Text(description, modifier = Modifier.padding(20.dp)) }
        }
    }
}

@Composable
private fun MiuixAppOverride(target: TargetSpec, settings: ManagerSettings, padding: PaddingValues, actions: UiActions,
    onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    val isBilibili = target.key == "bilibili" || target.key == "bilibili_in"
    val isXhs = target.key == "xhs"
    val labels = if (target.key == "spotify") emptyList() else entryLabels(target.key, settings)
    val toggleIndices = labels.indices.filter { labels[it].isNotBlank() }
    MiuixList(padding) {
        if (isXhs) {
            item {
                ManagerGroupHeading("拓展功能") {
                    ManagerCardTitle("拓展功能", Modifier.padding(start = 18.dp, top = 2.dp))
                }
                ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                    Card(Modifier.fillMaxWidth()) {
                        ArrowPreference(title = "独立快捷键", summary = selected, onClick = openMenu)
                    }
                }
            }
        }
        if (isBilibili) {
            item {
                ManagerGroupHeading("拓展功能") {
                    ManagerCardTitle("拓展功能", Modifier.padding(start = 18.dp, top = 2.dp))
                }
                Card(Modifier.fillMaxWidth()) {
                    ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                        ArrowPreference(title = "独立快捷键", summary = selected, onClick = openMenu)
                    }
                    val international = target.key == "bilibili_in"
                    val ambient = if (international) config.bilibiliInVideoAmbient else config.bilibiliVideoAmbient
                    val summary = if (international) "实验性：以低频画面取样生成柔和模糊背景，保留系统状态栏图标；默认关闭。"
                        else "以低频画面取样生成柔和模糊背景，保留系统状态栏图标；默认关闭。"
                    SwitchPreference(title = "播放页状态栏氛围背景", summary = summary, checked = ambient, onCheckedChange = { checked ->
                        val next = if (international) config.copy(bilibiliInVideoAmbient = checked)
                            else config.copy(bilibiliVideoAmbient = checked)
                        actions.setAppConfig(target.packageName, next)
                    })
                }
            }
        }
        if (target.key == "mi_home") {
            item {
                Card(Modifier.fillMaxWidth()) {
                    ArrowPreference(title = "长按菜单",
                        summary = "菜单模糊、底色与桌面背景效果",
                        onClick = { onNavigate("mi_home/shortcut-menu") })
                }
            }
            item {
                HomeMaterialMenu(settings, config, actions) { selected, open ->
                    Card(Modifier.fillMaxWidth()) {
                        ArrowPreference(title = "材质", summary = selected, onClick = open)
                    }
                }
            }
            for (section in HomeParameterSection.entries) {
                if (section == HomeParameterSection.MATERIAL && !config.homeLiquidGlassEnabled) continue
                item(key = section.route) {
                    Card(Modifier.fillMaxWidth()) {
                        if (section == HomeParameterSection.DOCK) {
                            ArrowPreference(title = section.title, onClick = { onNavigate(section.route) },
                                endActions = {
                                    ManagerStyleSwitch(checked = config.homeDockEnabled, onCheckedChange = {
                                        actions.setAppConfig(target.packageName, config.copy(homeDockEnabled = it))
                                    })
                                })
                        } else ArrowPreference(title = section.title, onClick = { onNavigate(section.route) })
                    }
                }
            }
        }
        if (target.key == "apple_music" || target.key == "apple_classical") {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = "经典玫红",
                        summary = "将应用强调色切换为 #FA2D48。",
                        checked = config.appleMusicClassicAccent,
                        onCheckedChange = { actions.setAppConfig(target.packageName, config.copy(appleMusicClassicAccent = it)) },
                    )
                }
            }
        }
        if (target.key == "mi_health") {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = "使用 iOS 底栏图标",
                        summary = "心形、跑步、手表、人物；关闭后恢复原图标。",
                        checked = config.miHealthIosIcons,
                        onCheckedChange = { actions.setAppConfig(target.packageName, config.copy(miHealthIosIcons = it)) },
                    )
                    SwitchPreference(
                        title = "精简我的页面",
                        summary = "隐藏会员、小习惯、运动健康周报、活力竞赛和健康问诊卡片。",
                        checked = config.miHealthSimplifyMine,
                        onCheckedChange = { actions.setAppConfig(target.packageName, config.copy(miHealthSimplifyMine = it)) },
                    )
                }
            }
        }
        if (target.key == "tiktok") {
            item {
                ManagerGroupHeading("拓展功能") {
                    ManagerCardTitle("拓展功能", Modifier.padding(start = 18.dp, top = 2.dp))
                }
                Card(Modifier.fillMaxWidth()) {
                    ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                        ArrowPreference(title = "独立快捷键", summary = selected, onClick = openMenu)
                    }
                    SwitchPreference(
                        title = "竖屏视频上下铺满（实验）",
                        summary = "对 9:16 及更修长的视频等比缩放至屏幕上下边界，可能裁切左右；关闭恢复完整居中。切换后重新进入视频生效。",
                        checked = config.tiktokTallVideoFill,
                        onCheckedChange = { actions.setAppConfig(target.packageName, config.copy(tiktokTallVideoFill = it)) },
                    )
                    ManagerSliderGroup {
                        if (config.feedScrollCollapse) {
                            MiuixEffectSlider("底栏折叠等待时长", config.douyinCollapseSeconds.toFloat(),
                                15f..120f, valueSuffix = " 秒") {
                                actions.setAppConfig(target.packageName, config.copy(douyinCollapseSeconds = kotlin.math.round(it).toInt()))
                            }
                        }
                        MiuixEffectSlider("顶栏和底栏底色透明度", config.shortVideoBarTransparency, 0f..100f, valueSuffix = "%") {
                            actions.setAppConfig(target.packageName, config.withShortVideoTransparency(it))
                        }
                    }
                }
            }
        }
        if (target.key == "hongguo") {
            item {
                ManagerGroupHeading("拓展功能") {
                    ManagerCardTitle("拓展功能", Modifier.padding(start = 18.dp, top = 2.dp))
                }
                Card(Modifier.fillMaxWidth()) {
                    ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                        ArrowPreference(title = "独立快捷键", summary = selected, onClick = openMenu)
                    }
                    ManagerSliderGroup {
                        if (config.feedScrollCollapse) {
                            MiuixEffectSlider("首页底栏折叠等待时长", config.hongguoCollapseSeconds.toFloat(),
                                15f..120f, valueSuffix = " 秒") {
                                actions.setAppConfig(target.packageName, config.copy(hongguoCollapseSeconds = kotlin.math.round(it).toInt()))
                            }
                        }
                        MiuixEffectSlider("底栏底色透明度", config.shortVideoBarTransparency, 0f..100f,
                            valueFormatter = { "${it.roundToInt()}%" }) {
                            actions.setAppConfig(target.packageName, config.withShortVideoTransparency(it))
                        }
                    }
                }
            }
        }
        if (target.key == "douyin") {
            item {
                ManagerGroupHeading("拓展功能") {
                    ManagerCardTitle("拓展功能", Modifier.padding(start = 18.dp, top = 2.dp))
                }
                Card(Modifier.fillMaxWidth()) {
                    ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                        ArrowPreference(title = "独立快捷键", summary = selected, onClick = openMenu)
                    }
                    ManagerSliderGroup {
                        if (config.feedScrollCollapse) {
                            MiuixEffectSlider("底栏折叠等待时长", config.douyinCollapseSeconds.toFloat(),
                                15f..120f, valueSuffix = " 秒") {
                                actions.setAppConfig(target.packageName, config.copy(douyinCollapseSeconds = kotlin.math.round(it).toInt()))
                            }
                        }
                        MiuixEffectSlider("顶栏和底栏底色透明度", config.shortVideoBarTransparency, 0f..100f, valueSuffix = "%") {
                            actions.setAppConfig(target.packageName, config.withShortVideoTransparency(it))
                        }
                    }
                }
            }
        }
        if (target.key in shortcutMenuTargets) {
            item {
                if (target.key in setOf("xianyu", "wechat")) {
                    ManagerGroupHeading("拓展功能") {
                        ManagerCardTitle("拓展功能", Modifier.padding(start = 18.dp, top = 2.dp))
                    }
                }
                if (target.key == "wechat") {
                    Card(Modifier.fillMaxWidth()) {
                        ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                            ArrowPreference(title = "独立快捷键", summary = selected, onClick = openMenu)
                        }
                        SwitchPreference(title = "重构菜单", summary = "点击聊天加号展开图文列表，保留键盘", checked = config.wechatRebuildMenu, onCheckedChange = { actions.setAppConfig(target.packageName, config.copy(wechatRebuildMenu = it)) })
                    }
                } else ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                    Card(Modifier.fillMaxWidth()) {
                        ArrowPreference(title = "独立快捷键", summary = selected, onClick = openMenu)
                    }
                }
            }
        }
        if (target.key == "weibo") {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = "重构首页顶栏",
                        summary = "仅改造首页推荐、关注与三个原生操作入口；关闭后恢复原首页布局。",
                        checked = config.weiboHomeTopBar,
                        onCheckedChange = { actions.setAppConfig(target.packageName, config.copy(weiboHomeTopBar = it)) },
                    )
                }
            }
        }
        if (target.key == "spotify") {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = "主题色播放进度",
                        summary = "歌曲主题色随播放进度从左向右铺满迷你播放器。",
                        checked = config.spotifyProgressFill,
                        onCheckedChange = { actions.setAppConfig(target.packageName, config.copy(spotifyProgressFill = it)) },
                    )
                    SwitchPreference(
                        title = "创建键独立到右侧",
                        summary = "创建键独立为绿色圆形按钮，整体屏幕左右边距不变。",
                        checked = config.detachedPublish,
                        onCheckedChange = { actions.setAppConfig(target.packageName, config.copy(detachedPublish = it)) },
                    )
                }
            }
            item {
                ManagerSliderGroup {
                    MiuixEffectSlider("底栏底色透明度", config.spotifyTransparency, 0f..100f, valueSuffix = "%") {
                        actions.setAppConfig(target.packageName, config.withShortVideoTransparency(it).copy(spotifyBarOpacity = 1f))
                    }
                }
            }
        }
        if (target.key == "netease" || target.key == "qqmusic") {
            item {
                ManagerSliderGroup {
                    MiuixEffectSlider("底栏与迷你播放器底色透明度系数", config.spotifyBarOpacity * 100f, 0f..100f, valueSuffix = "%") {
                        actions.setAppConfig(target.packageName, config.copy(spotifyBarOpacity = it / 100f))
                    }
                }
            }
        }
        if (target.key == "meituan_main") {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = "小团按键独立到右侧",
                        summary = "开启后三个页面在左，小团图标居中显示在右侧圆形液态玻璃按键内；关闭后回到底栏。",
                        checked = config.meituanDetachedXiaotuan,
                        onCheckedChange = { actions.setAppConfig(target.packageName, config.copy(meituanDetachedXiaotuan = it)) },
                    )
                    Text("视频入口固定隐藏，不受美团自身设置影响。", modifier = Modifier.padding(20.dp))
                }
            }
        }
        if (target.key == "mi_market") {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(if (target.key == "mi_market") "请在应用商店设置中关闭视频广告页面" else "请在美团设置中关闭视频广告页面", modifier = Modifier.padding(20.dp))
                }
            }
        } else if (target.key == "wechat") {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text("为了保障正常功能使用，不支持关闭页面", modifier = Modifier.padding(20.dp))
                }
            }
        } else if (target.key == "zhihu" && labels.isEmpty()) {
            item {
                Text("请先打开知乎主页，读取实际底栏后再设置入口开关。", modifier = Modifier.padding(20.dp))
            }
        } else if ((labels.isNotEmpty() || target.key in setOf("hongguo", "weread", "fanqie")) && target.key != "meituan_main") {
            item {
                ManagerGroupHeading("页面开关") { ManagerCardTitle("页面开关", Modifier.padding(start = 18.dp, top = 2.dp)) }
                if (toggleIndices.isEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text("请先打开" + target.displayName + "首页以同步底栏页面", Modifier.padding(18.dp))
                    }
                } else EntrySwitchList(target, labels, config, actions)

            }
        }
    }
}



@Composable
private fun MiuixColorSliders(color: Int, onColor: (Int) -> Unit) {
    val red = android.graphics.Color.red(color).toFloat()
    val green = android.graphics.Color.green(color).toFloat()
    val blue = android.graphics.Color.blue(color).toFloat()
    MiuixEffectSlider("红色", red, 0f..255f, red.toInt().toString()) {
        onColor(android.graphics.Color.rgb(it.toInt(), green.toInt(), blue.toInt()))
    }
    MiuixEffectSlider("绿色", green, 0f..255f, green.toInt().toString()) {
        onColor(android.graphics.Color.rgb(red.toInt(), it.toInt(), blue.toInt()))
    }
    MiuixEffectSlider("蓝色", blue, 0f..255f, blue.toInt().toString()) {
        onColor(android.graphics.Color.rgb(red.toInt(), green.toInt(), it.toInt()))
    }
}

@Composable
private fun MiuixEffects(settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    val config = settings.glass
    MiuixList(padding) {
        item { Card(Modifier.fillMaxWidth()) {
                SwitchPreference(
                    title = "HyperOS 原生模糊",
                    summary = "使用系统提供的原生模糊路径。",
                    startAction = { Icon(Icons.Rounded.BlurOn, null, tint = MiuixTheme.colorScheme.onBackground) },
                    checked = config.nativeBlur,
                    onCheckedChange = { actions.setGlassConfig(config.copy(nativeBlur = it)) },
                )
                SwitchPreference(
                    title = "背景取景玻璃",
                    summary = "本地捕获、模糊、折射和色散，不进行联网。",
                    startAction = { Icon(Icons.Rounded.Tune, null, tint = MiuixTheme.colorScheme.onBackground) },
                    checked = config.backdropCapture,
                    onCheckedChange = { actions.setGlassConfig(config.copy(backdropCapture = it)) },
                )
                SwitchPreference(
                    title = "选中项强调色",
                    summary = "使用应用强调色显示当前栏目。",
                    startAction = { Icon(Icons.Rounded.Speed, null, tint = MiuixTheme.colorScheme.onBackground) },
                    checked = config.selectedAccent,
                    onCheckedChange = { actions.setGlassConfig(config.copy(selectedAccent = it)) },
                )
                if (LocalDemoScene.current != null) DemoChoice("底栏明暗模式",
                    listOf("跟随系统", "浅色", "深色"), config.themeMode.coerceIn(0, 2),
                    { actions.setGlassConfig(config.copy(themeMode = it)) })
                else OverlayDropdownPreference(
                    title = managerText("底栏明暗模式"),
                    summary = managerText("跟随系统、浅色或深色。"),
                    items = listOf(managerText("跟随系统"), managerText("浅色"), managerText("深色")),
                    selectedIndex = config.themeMode,
                    onSelectedIndexChange = { actions.setGlassConfig(config.copy(themeMode = it.coerceIn(0, 2))) },
                )
                SwitchPreference(
                    title = "仅显示图标",
                    summary = "隐藏文字标签。",
                    checked = config.iconOnly,
                    onCheckedChange = { actions.setGlassConfig(config.copy(iconOnly = it)) },
                )
        } }
        item {
            ManagerSliderGroup {
                MiuixEffectSlider("单个栏目宽度", config.tabWidth, 64f..92f, "${config.tabWidth.toInt()} dp") {
                    actions.setGlassConfig(config.copy(tabWidth = it))
                }
                MiuixEffectSlider("底部间距", config.bottomPadding, 4f..28f, "${config.bottomPadding.toInt()} dp") {
                    actions.setGlassConfig(config.copy(bottomPadding = it))
                }
                MiuixEffectSlider("模糊半径", config.blurRadius, 0f..16f, "${"%.1f".format(config.blurRadius)}") {
                    actions.setGlassConfig(config.copy(blurRadius = it))
                }
                MiuixEffectSlider("底栏高度", config.barHeight, GlassConfig.MIN_BAR_HEIGHT..GlassConfig.MAX_BAR_HEIGHT, "${config.barHeight.toInt()} dp") {
                    actions.setGlassConfig(config.copy(barHeight = it))
                }
                MiuixEffectSlider("图标比例", config.iconScale, 0.80f..1.20f, "${(config.iconScale * 100).toInt()}%") {
                    actions.setGlassConfig(config.copy(iconScale = it))
                }
                MiuixEffectSlider("文字大小", config.textSize, 9f..14f, "${"%.1f".format(config.textSize)} sp") {
                    actions.setGlassConfig(config.copy(textSize = it))
                }
                ArrowPreference(
                    title = "生效方式",
                    summary = "保存后关闭并重新打开目标应用，无需重启手机。",
                    onClick = {},
                )
            }
        }
    }
}

@Composable
internal fun MiuixEffectSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String = "",
    hapticTriggerValue: Float? = null,
    snapToTrigger: Boolean = true,
    valueSuffix: String = "",
    detents: List<SliderDetent> = emptyList(),
    onPreview: (Float) -> Unit = {},
    valueFormatter: ((Float) -> String)? = null,
    inCard: Boolean = false,
    onChange: (Float) -> Unit,
) {
    var localValue by remember(value) { mutableFloatStateOf(value) }
    var pendingCommit by remember { mutableStateOf<Float?>(null) }
    var lastCommittedValue by remember(value) { mutableFloatStateOf(value) }
    val lastPrev = remember { mutableFloatStateOf(value) }
    val detentController = remember(detents, range, value) { SliderDetentController(detents, range, value) }
    LaunchedEffect(value) { localValue = value }
    // Keep drag frames local and cheap. Commit once on release; the inactivity
    // fallback covers MIUIX versions that occasionally omit the finish callback.
    LaunchedEffect(pendingCommit) {
        val candidate = pendingCommit ?: return@LaunchedEffect
        kotlinx.coroutines.delay(250)
        if (pendingCommit == candidate && candidate != lastCommittedValue) {
            lastCommittedValue = candidate
            pendingCommit = null
            onChange(candidate)
        }
    }
    val view = LocalView.current
    ManagerSliderFrame(inCard) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                val localizedTitle = managerText(title)
                ManagerCardTitle(localizedTitle.substringBefore('\n'))
                if ('\n' in localizedTitle) ManagerCardDescription(localizedTitle.substringAfter('\n'))
            }
            Text(
                valueFormatter?.invoke(localValue) ?: if (valueSuffix.isEmpty()) "${"%.1f".format(localValue)}" else "${localValue.toInt()}$valueSuffix",
                color = MiuixTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
        }
        Spacer(Modifier.height(8.dp))
        Slider(
            value = localValue,
            onValueChange = { newValue ->
                if (detents.isNotEmpty()) {
                    val adjusted = detentController.move(newValue)
                    localValue = adjusted.value
                    if (adjusted.haptic) view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                } else if (hapticTriggerValue != null) {
                    val crossed = (lastPrev.floatValue < hapticTriggerValue && newValue >= hapticTriggerValue) ||
                        (lastPrev.floatValue > hapticTriggerValue && newValue <= hapticTriggerValue)
                    if (crossed) {
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                    }
                    // Snap to default if within 0.35 units
                    if (snapToTrigger && kotlin.math.abs(newValue - hapticTriggerValue) <= 0.35f && newValue != hapticTriggerValue) {
                        localValue = hapticTriggerValue
                    } else {
                        localValue = newValue
                    }
                } else {
                    localValue = newValue
                }
                pendingCommit = localValue
                onPreview(localValue)
                lastPrev.floatValue = newValue
            },
            onValueChangeFinished = {
                pendingCommit = null
                if (localValue != lastCommittedValue) {
                    lastCommittedValue = localValue
                    onChange(localValue)
                }
            },
            valueRange = range,
            showKeyPoints = false,
            detents = detents,
        )
        SliderDetentLabels(detents, range, if (LocalDemoScene.current != null) DemoSliderInset else if (LocalIosStyle.current) 20f else 10f)
    }
    }
}

@Composable
private fun MiuixSettings(settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    MiuixList(padding) {
        item {
            ManagerGroupHeading("外观与布局") {
                ManagerCardTitle("外观与布局", Modifier.padding(start = 18.dp, top = 2.dp))
            }
            Card(Modifier.fillMaxWidth(), allowTilt = false) {
                ManagerMaterialSettingsRow(settings, MiuixTheme.colorScheme.onSurface, actions::selectManagerMaterial)
                SwitchPreference(
                    title = "顶部渐变模糊",
                    summary = "在已适配的页面，用渐变模糊替代顶部半透明渐变。",
                    checked = settings.glass.topGradientBlurEnabled,
                    onCheckedChange = { actions.setGlassConfig(settings.glass.copy(topGradientBlurEnabled = it)) },
                )
                SwitchPreference(
                    title = "底部渐变模糊",
                    summary = "模糊区域与状态栏等高。抖音、TikTok 和红果除外。",
                    checked = settings.glass.bottomGradientBlurEnabled,
                    onCheckedChange = { actions.setGlassConfig(settings.glass.copy(bottomGradientBlurEnabled = it)) },
                )
                if (!settings.usesGlasmioControls) SwitchPreference(
                    title = "描边",
                    summary = "控制适配玻璃控件的边缘高光和细描边。",
                    checked = settings.outlineEnabled,
                    onCheckedChange = actions.setOutlineEnabled,
                )
                SwitchPreference(
                    title = "底栏无字模式",
                    summary = "有图标和文字的底栏只显示图标，并垂直居中。",
                    checked = settings.glass.bottomBarIconOnly,
                    onCheckedChange = { actions.setGlassConfig(settings.glass.copy(bottomBarIconOnly = it)) },
                )
                SwitchPreference(
                    title = "动态配色",
                    summary = "从系统壁纸提取颜色。",
                    checked = settings.dynamicColor,
                    onCheckedChange = actions.setDynamicColor,
                )
                MiuixBottomBarGeometrySliders(settings, actions)
            }
        }
        item {
            ManagerGroupHeading("动画") {
                ManagerCardTitle("动画", Modifier.padding(start = 18.dp, top = 2.dp))
            }
            Card(Modifier.fillMaxWidth(), allowTilt = false) {
                SwitchPreference(
                    title = "底栏自动折叠",
                    summary = "适配应用可在滑动或停留时自动折叠底栏。",
                    checked = settings.glass.feedScrollCollapse,
                    onCheckedChange = { actions.setGlassConfig(settings.glass.copy(feedScrollCollapse = it)) },
                )
                if (!settings.usesGlasmioControls) {
                    SwitchPreference(
                        title = "姿态动态效果",
                        summary = "随握持角度改变液态折射和阴影；关闭后使用静态效果。",
                        checked = settings.glass.postureEffectsEnabled,
                        onCheckedChange = { actions.setGlassConfig(settings.glass.copy(postureEffectsEnabled = it)) },
                    )
                    SwitchPreference(
                        title = "简化切页动画",
                        summary = "开启时滑块保持原尺寸平移并保留折射；关闭后恢复放大。冷切页等待不变。",
                        checked = settings.glass.simplifyTabSwitch,
                        onCheckedChange = { actions.setGlassConfig(settings.glass.copy(simplifyTabSwitch = it)) },
                    )
                    SwitchPreference(
                        title = "滑块照亮效果",
                        summary = "关闭后取消底栏滑块交互时的照亮和阴影。",
                        checked = settings.glass.indicatorInteractionLightEnabled,
                        onCheckedChange = { actions.setGlassConfig(settings.glass.copy(indicatorInteractionLightEnabled = it)) },
                    )
                }
            }
        }
        // Hide only the posture controls; preserve their saved values and stable item keys.
        val firstSliderIndex = if (settings.glass.postureEffectsEnabled) 0 else 3
        val sliderIndices = (firstSliderIndex..6).filterNot { it == 5 || settings.solidBarEnabled && (it == 3 || it == 4 || it == 6) }
        if (sliderIndices.isNotEmpty()) {
            item {
                ManagerGroupHeading("材质参数") {
                    ManagerCardTitle("材质参数", Modifier.padding(start = 18.dp, top = 2.dp))
                }
                Card(Modifier.fillMaxWidth(), allowTilt = false) {
                    if (settings.usesGlasmioControls) MiuixGlasmioSliders(settings, actions)
                    else sliderIndices.forEach { index ->
                        androidx.compose.runtime.key(index) {
                            MiuixSettingsSlider(index, settings, actions)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiuixBottomBarGeometrySliders(settings: ManagerSettings, actions: UiActions) {
    MiuixEffectSlider(
        inCard = true,
        title = "底栏高度\n50–64 dp",
        value = settings.glass.managerBarHeight,
        range = GlassConfig.MIN_BAR_HEIGHT..GlassConfig.MAX_BAR_HEIGHT,
        detents = if (settings.glass.glassmioEnabled) listOf(SliderDetent(58f, "58 dp")) else listOf(SliderDetent(56f, "56 dp")),
        onPreview = { actions.previewGlassConfig(settings.glass.withManagerBarHeight(it)) },
        onChange = { actions.setGlassConfig(settings.glass.withManagerBarHeight(it)) },
    )
    MiuixEffectSlider("底栏左右边距", settings.glass.fullBarSideMarginPercent, 50f..200f,
        inCard = true, valueSuffix = "%", detents = listOf(SliderDetent(100f, "100%")),
        onPreview = { actions.previewGlassConfig(settings.glass.copy(fullBarSideMarginPercent = it)) },
    ) { actions.setGlassConfig(settings.glass.copy(fullBarSideMarginPercent = it)) }
    MiuixEffectSlider("底栏底部边距", settings.glass.bottomBarMarginPercent, 50f..200f,
        inCard = true, valueSuffix = "%", detents = listOf(SliderDetent(100f, "100%")),
        onPreview = { actions.previewGlassConfig(settings.glass.copy(bottomBarMarginPercent = it)) },
    ) { actions.setGlassConfig(settings.glass.copy(bottomBarMarginPercent = it)) }
}

@Composable
private fun MiuixGlasmioSliders(settings: ManagerSettings, actions: UiActions) {
    val glass = settings.glass
    GlasmioParameter.entries.forEach { parameter ->
        androidx.compose.runtime.key(parameter) {
            MiuixEffectSlider(
                inCard = true, title = parameter.title,
                value = parameter.read(glass), range = parameter.range, valueSuffix = parameter.suffix,
                valueFormatter = parameter.formatter,
                detents = parameter.detents,
                onPreview = { actions.previewGlassConfig(parameter.update(glass, it)) },
                onChange = { actions.setGlassConfig(parameter.update(glass, it)) },
            )
        }
    }
}

@Composable
private fun MiuixSettingsSlider(index: Int, settings: ManagerSettings, actions: UiActions) {
    when (index) {
        0 -> MiuixEffectSlider(
                    inCard = true,
                    title = "粘滞感\n低值轻快回荡，高值缓慢流动 · 默认 25%",
                    value = settings.glass.liquidViscosity,
                    range = 0f..100f,
                    valueSuffix = "%",
                    detents = viscosityDetents,
                    onChange = { actions.setGlassConfig(settings.glass.copy(liquidViscosity = it)) },
                )
        1 -> MiuixEffectSlider(
                    inCard = true,
                    title = "左右流动强度\n0% 关闭左右方向 · 100% 当前效果",
                    value = settings.glass.flowHorizontalStrength,
                    range = 0f..100f, valueSuffix = "%", hapticTriggerValue = 0f,
                    onChange = { actions.setGlassConfig(settings.glass.copy(flowHorizontalStrength = it)) },
                )
        2 -> MiuixEffectSlider(
                    inCard = true,
                    title = "上下流动强度\n0% 关闭上下方向 · 100% 当前效果",
                    value = settings.glass.flowVerticalStrength,
                    range = 0f..100f, valueSuffix = "%", hapticTriggerValue = 0f,
                    onChange = { actions.setGlassConfig(settings.glass.copy(flowVerticalStrength = it)) },
                )
        3 -> MiuixEffectSlider(
                    inCard = true,
                    title = "底色透明度\n深浅色统一 · 100% 为完全透明",
                    value = (1f - settings.glass.lightAlpha) * 100f,
                    range = 20f..100f, valueSuffix = "%", hapticTriggerValue = 100f,
                    onChange = { actions.setGlassConfig(settings.glass.copy(
                        lightAlpha = 1f - it / 100f, darkAlpha = 1f - it / 100f)) },
                )
        4 -> MiuixEffectSlider(
                    inCard = true,
                    title = "模糊半径\n默认 2.0",
                    value = settings.glass.blurRadius,
                    range = 0f..16f,
                    hapticTriggerValue = 0f,
                    onChange = {
                        actions.setGlassConfig(settings.glass.copy(blurRadius = it))
                    },
                )
        6 -> MiuixEffectSlider(
                    inCard = true,
                    title = "高光描边强度\n适用于深浅色液态玻璃控件 · 默认 50%",
                    value = settings.glass.darkBarHighlightStrength * 100f,
                    range = 0f..170f,
                    hapticTriggerValue = 50f,
                    onChange = {
                        actions.setGlassConfig(settings.glass.copy(darkBarHighlightStrength = it / 100f))
                    },
                )
    }
}


@Composable
private fun MiuixList(
    padding: PaddingValues,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    LazyColumn(
        userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
        modifier = Modifier
            .fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(
            start = managerInset(),
            end = managerInset(),
            top = padding.calculateTopPadding() + 4.dp,
            bottom = padding.calculateBottomPadding() + 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp),
        content = content,
    )
}


@Composable
private fun MiuixHomeMenuSettings(target: TargetSpec, settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    MiuixList(padding) { item { ManagerSliderGroup {
        MiuixEffectSlider(
            title = "二级菜单模糊半径\n低值精细调节 · 默认 1.8 dp",
            value = HomeMenuBlurControl.progressFromRadius(config.homeShortcutGlassBlurRadius), detents = listOf(SliderDetent(HomeMenuBlurControl.progressFromRadius(1.8f), "1.8 dp")),
            range = 0f..1f,
            valueFormatter = HomeMenuBlurControl::label,
        ) { progress ->
            actions.setAppConfig(target.packageName, config.copy(
                homeShortcutGlassBlurRadius = HomeMenuBlurControl.radiusFromProgress(progress)))
        }
        MiuixEffectSlider("桌面背景动画模糊半径\n默认 10 dp", config.homeShortcutBlurRadius, 0f..100f, detents = listOf(SliderDetent(10f, "10 dp")), valueSuffix = " dp") { actions.setAppConfig(target.packageName, config.copy(homeShortcutBlurRadius = it)) }
        MiuixEffectSlider("菜单底色透明度\n跟随深浅色模式 · 100% 为完全透明", 100f - config.homeMenuTintOpacity, 0f..100f, detents = listOf(SliderDetent(50f, "50%")), valueSuffix = "%") { actions.setAppConfig(target.packageName, config.copy(homeMenuTintOpacity = 100f - it)) }
        MiuixEffectSlider("桌面背景压暗程度", config.homeMenuDimAmount, 0f..100f, detents = listOf(SliderDetent(50f, "50%")), valueSuffix = "%") { actions.setAppConfig(target.packageName, config.copy(homeMenuDimAmount = it)) }
    } } }
}
