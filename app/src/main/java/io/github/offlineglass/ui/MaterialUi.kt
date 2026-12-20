package io.github.offlineglass.ui

import kotlin.math.roundToInt

import io.github.offlineglass.hook.adapters.mi_home.HomeMenuBlurControl
import io.github.offlineglass.hook.adapters.securitycenter.SECURITY_KEY
import io.github.offlineglass.hook.adapters.securitycenter.SIDEBAR_TITLE
import io.github.offlineglass.config.SidebarMode
import io.github.offlineglass.config.SidebarGlassSettings
import io.github.offlineglass.hook.adapters.personalassistant.ASSISTANT_TARGET_KEY
import io.github.offlineglass.hook.adapters.personalassistant.ASSISTANT_TARGET_SUMMARY
import io.github.offlineglass.ui.ManagerFeedbackMaterialSwitch as Switch

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.OfflineBolt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Info
import io.github.offlineglass.ui.ManagerMaterialCard as Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import io.github.offlineglass.ui.ManagerMaterialText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import io.github.offlineglass.hook.adapters.systemui.formatSystemUiButtonBlurPx
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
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
import android.graphics.Color
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MaterialManager(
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
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainer
    // Both liquid modes share the page. Only the bottom bar chooses a renderer.
    val scene = rememberManagerGlasmioScene(surfaceColor)
    val pageScene = scene.takeIf { settings.liquidGlassEnabled && !settings.solidBarEnabled }
    val glasmioScene = pageScene.takeIf { settings.glass.glassmioEnabled }
    val glassBackdrop = rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }
    val pagerState = rememberManagerPagerState(selectedPage) { page ->
        if (page != ManagerPage.HOME) homeSubpageName = ManagerHomeSubpage.NONE.name
        onSelectedPage(page)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalDemoScene provides pageScene) {
    ManagerSearchHost(scene, joinControls = glasmioScene != null, results = { query, padding, dismiss ->
        MaterialAppList(settings, padding, actions, query, { key ->
            dismiss()
            entryTargetKey = key
            homeSubpageName = ManagerHomeSubpage.NONE.name
            onSelectedPage(ManagerPage.APPS)
        })
    }) { dock ->
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
                selectedColor = MaterialTheme.colorScheme.primary,
                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                backdrop = glassBackdrop,
                glasmioScene = glasmioScene,
                glasmioFace = previewGlass.glasmioFace,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
                    label = "manager-home-subpage",
                ) { route ->
                    if (route == ManagerHomeSubpage.NONE) {
                        MaterialHome(settings, innerPadding, actions) { homeSubpageName = it.name }
                    } else {
                        MaterialHomeSubpage(route, innerPadding, settings, actions)
                    }
                }
                ManagerPage.APPS -> MaterialApps(
                    settings = settings,
                    padding = innerPadding,
                actions = previewActions,
                    isActive = selectedPage == ManagerPage.APPS,
                    entryTargetKey = entryTargetKey,
                    onEntryTargetChange = { entryTargetKey = it },
                )
                ManagerPage.SETTINGS -> MaterialSettings(settings, innerPadding, previewActions)
                }
            }
        }
    }
    }
    }
}

@Composable
private fun MaterialHome(
    settings: ManagerSettings,
    padding: PaddingValues,
    actions: UiActions,
    onOpenSubpage: (ManagerHomeSubpage) -> Unit,
) {
    val groupedHome = LocalDemoScene.current != null
    val activeRecently = System.currentTimeMillis() - settings.lastActiveTime < 10 * 60_000L
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = managerStatusCardColor(),
                ),
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                Row(
                    // The 48dp status vector has a 4dp internal circle inset.
                    // Its visible edge starts at the other cards' 16dp line.
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(
                        if (activeRecently) Icons.Filled.CheckCircle else Icons.Filled.OfflineBolt,
                        null,
                        modifier = Modifier.size(48.dp),
                        tint = ManagerStatusIconGreen,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "LiquidTab ${io.github.offlineglass.BuildConfig.VERSION_NAME.substringBefore('-').substringBefore('+')}",
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                        )
                    }
                }
            }
        }
        if (groupedHome) {
            item { LiquidHomeGroup(settings, actions, onOpenSubpage) }
        } else item {
            ManagerLanguageMenu(settings, actions) { openMenu ->
                Card(onClick = openMenu, shape = MaterialTheme.shapes.extraLarge) {
                    ListItem(headlineContent = { Text("语言/Language") },
                        supportingContent = { Text("选择模块界面的显示语言") },
                        leadingContent = { ManagerHomeLeadingIcon(androidx.compose.material.icons.Icons.Default.Language) },
                        trailingContent = { Icon(Icons.Filled.ChevronRight, null) })
                }
            }
        }
        if (settings.lastActiveTime > 0L) {
            item {
                Text(
                    "最近活动：${DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, java.util.Locale.forLanguageTag(settings.language.value)).format(Date(settings.lastActiveTime))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
        if (groupedHome) return@LazyColumn
        item {
            Card(
                onClick = { onOpenSubpage(ManagerHomeSubpage.DONATION) },
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                ListItem(
                    headlineContent = { Text("赞助本项目") },
                    supportingContent = { Text("如果 LiquidTab 对你有帮助，欢迎赞助本项目") },
                    leadingContent = { ManagerHomeLeadingIcon(Icons.Filled.Coffee, tone = HomeIconTone.ORANGE) },
                    trailingContent = { Icon(Icons.Filled.ChevronRight, null) },
                )
            }
        }
        item {
            Card(
                onClick = { onOpenSubpage(ManagerHomeSubpage.AUTHOR) },
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                ListItem(
                    headlineContent = { Text("作者") },
                    supportingContent = { Text("了解作者与 LiquidTab 项目") },
                    leadingContent = { ManagerHomeLeadingIcon(androidx.compose.material.icons.Icons.Filled.Person, tone = HomeIconTone.PINK) },
                    trailingContent = { Icon(Icons.Filled.ChevronRight, null) },
                )
            }
        }
        item {
            Card(
                onClick = { onOpenSubpage(ManagerHomeSubpage.ACKNOWLEDGEMENTS) },
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                ListItem(
                    headlineContent = { Text("致谢") },
                    supportingContent = { Text("查看本模块使用的开源项目与依赖") },
                    leadingContent = { ManagerHomeLeadingIcon(Icons.Filled.LocalFlorist, tone = HomeIconTone.PINK) },
                    trailingContent = { Icon(Icons.Filled.ChevronRight, null) },
                )
            }
        }
        item {
            Card(shape = MaterialTheme.shapes.extraLarge) {
                ListItem(
                    headlineContent = { Text("离线与隐私") },
                    supportingContent = { Text("模块没有网络权限；所有设置、状态和渲染数据都留在设备本地。") },
                    leadingContent = { ManagerHomeLeadingIcon(Icons.Filled.CloudOff, tone = HomeIconTone.TEAL) },
                )
            }
        }
    }
}

@Composable
private fun MaterialHomeSubpage(page: ManagerHomeSubpage, padding: PaddingValues, settings: ManagerSettings, actions: UiActions) {
    when (page) {
        ManagerHomeSubpage.AUTHOR -> AuthorInfoPage(padding)
        ManagerHomeSubpage.DONATION -> {
            val uriHandler = LocalUriHandler.current
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding() + 12.dp,
                    bottom = padding.calculateBottomPadding() + 20.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item { DonationQrImage() }

            }
        }
        ManagerHomeSubpage.ACKNOWLEDGEMENTS -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 12.dp,
                bottom = padding.calculateBottomPadding() + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { TopBarLayoutContributorCard() }
            item { BilibiliSearchContributorCard() }
            item { GlasmioContributorCard() }
            item { Text("感谢以下开源项目为 LiquidTab 提供基础能力。", modifier = Modifier.padding(horizontal = 8.dp)) }
            item { AcknowledgementCard("AndroidX Jetpack Compose", "BOM 2026.06.01；Activity Compose 1.13.0、Animation、Foundation、Material Icons Extended、Material 3 1.5.0-alpha24、UI 与 Tooling Preview") }
            item { AcknowledgementCard("AndroidX Navigation", "Navigation 3 Runtime 1.1.4 与 NavigationEvent Compose 1.1.2") }
            item { AcknowledgementCard("AndroidX Graphics Shapes", "连续曲线与几何形状支持（1.1.0）") }
            item { AcknowledgementCard("Miuix KMP", "UI、图标、Preference、Blur、Squircle 与 Navigation 3 UI（均为 0.9.3）") }
            item { AcknowledgementCard("Glasmio", managerText("液态玻璃控件与动画。点击查看开源项目。"), "https://github.com/NEORUAA/Glasmio") }
            item { AcknowledgementCard("kyant0 / AndroidLiquidGlass", "感谢 Kyant 的开源液态玻璃实现。本模块参考 LiquidButton，并改编其折射着色器用于原生 View 控件渲染。许可证：Apache-2.0。点击查看开源项目。", "https://github.com/Kyant0/AndroidLiquidGlass") }
            item { AcknowledgementCard("LSPosed HiddenApiBypass", "隐藏 API 访问兼容层（6.1）") }
            item { AcknowledgementCard("LSPosed API", "模块接口由项目内的编译期桩提供，运行时由 LSPosed 环境承载") }
        }
        ManagerHomeSubpage.NONE -> Unit
    }
}

@Composable
private fun AcknowledgementCard(title: String, summary: String, url: String? = null) {
    val uriHandler = LocalUriHandler.current
    Card(modifier = if (url != null) Modifier.clickable { uriHandler.openUri(url) } else Modifier,
        shape = MaterialTheme.shapes.extraLarge) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(summary) },
        )
    }
}

@Composable
private fun MetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(18.dp)) {
            Text(value, style = MaterialTheme.typography.displaySmallEmphasized)
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MaterialApps(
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
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).clipToBounds(),
        transitionSpec = {
            val pushing = (targetState?.count { it == '/' } ?: -1) > (initialState?.count { it == '/' } ?: -1)
            (slideInHorizontally { if (pushing) it else -it } + fadeIn()) togetherWith
                (slideOutHorizontally { if (pushing) -it else it } + fadeOut())
        },
        label = "material-app-detail",
    ) { route ->
        val key = route?.removePrefix("${HyperOsApps.route}/")
        val openDetail: (String?) -> Unit = { child ->
            onEntryTargetChange(if (route != key && child != null) "${HyperOsApps.route}/$child" else child)
        }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
            if (key == null) {
                listState.SaveableStateProvider("apps") {
                    MaterialAppList(settings, padding, actions, "", onEntryTargetChange)
                }
            } else if (key == HyperOsApps.route) {
                if (HyperOsApps.isVisible(settings.installedPackages)) {
                    listState.SaveableStateProvider("hyperos") {
                        MaterialAppList(settings, padding, actions, "", { child ->
                            onEntryTargetChange(child?.let { "${HyperOsApps.route}/$it" })
                        }, insideHyperOs = true)
                    }
                }
            } else {
                val target = AppCatalog.uiTargets.firstOrNull { it.key == key.substringBefore('/') }
                val homeSection = HomeParameterSection.forRoute(key)
                if (target != null) {
                    if (key == DouyinTopChannels.SETTINGS_ROUTE) MaterialDouyinTopChannels(target, settings, padding, actions)
                    else if (key == TikTokTopChannels.ROUTE) MaterialTikTokTopChannels(target, settings, padding, actions)
                    else if (key == "mi_home/shortcut-menu") MaterialHomeMenuSettings(target, settings, padding, actions)
                    else if (homeSection != null) MaterialHomeParameters(homeSection, target, settings, padding, actions)
                    else if (key == SECURITY_KEY) LazyColumn(
                        userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
                        contentPadding = padding) {
                        item { SidebarMaterialMenu(settings, actions) { selected, open ->
                            Card(onClick = open, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                                ListItem(headlineContent = { Text(SIDEBAR_TITLE) }, supportingContent = { Text(selected) },
                                    trailingContent = { Icon(Icons.Filled.ChevronRight, null) })
                            }
                        } }
                        if (settings.sidebarSelection == SidebarMode.LEGACY) item {
                            val config = settings.appConfigs[target.packageName]
                            ManagerSliderGroup {
                                MaterialEffectSlider("背景模糊半径",
                                    config?.sidebarGlassBlurDp ?: SidebarGlassSettings.DEFAULT_BLUR,
                                    SidebarGlassSettings.blurRange, detents = listOf(SliderDetent(2f, "2 dp")), valueSuffix = " dp", onChange = actions.setSidebarGlassBlur)
                                MaterialEffectSlider("折射范围",
                                    config?.sidebarGlassRefractionRangeDp ?: SidebarGlassSettings.DEFAULT_REFRACTION_RANGE,
                                    SidebarGlassSettings.refractionRange, detents = listOf(SliderDetent(25f, "25 dp")), valueSuffix = " dp",
                                    onChange = actions.setSidebarGlassRefractionRange)
                                MaterialEffectSlider("折射强度",
                                    config?.sidebarGlassRefractionStrengthPercent ?: SidebarGlassSettings.DEFAULT_REFRACTION_STRENGTH,
                                    SidebarGlassSettings.strengthRange, detents = listOf(SliderDetent(150f, "150%")), valueSuffix = "%",
                                    onChange = actions.setSidebarGlassRefractionStrength)
                            }
                        }
                    }
                    else if (key == ASSISTANT_TARGET_KEY) MaterialAssistantSettings(
                        padding, settings.appConfigs[target.packageName]?.assistantBackdropBlurPercent ?: 100,
                        actions.setAssistantBackdropBlur,
                        settings.appConfigs[target.packageName]?.assistantWidgetTintPercent ?: 24, actions.setAssistantWidgetTint,
                        settings.assistantDesktopScalePercent, actions.setAssistantDesktopScale,
                    )
                    else if (io.github.offlineglass.BuildConfig.INCLUDE_SYSTEM_UI && target.key == "systemui") MaterialSystemUiSettings(
                        target, settings, padding, actions, SystemUiSection.forRoute(key), openDetail,
                    )
                    else MaterialAppOverride(target, settings, padding, actions, openDetail)
                }
            }
        }
    }
}

@Composable
private fun MaterialAppList(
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
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val listBackdrop = rememberLayerBackdrop { drawRect(surface); drawContent() }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().layerBackdrop(listBackdrop),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 4.dp,
            bottom = padding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
                Card(shape = MaterialTheme.shapes.extraLarge) {
                    Column {
                        val inset = if (LocalDemoScene.current != null) appIconInset else 14.dp
                        Row(
                            Modifier.fillMaxWidth().padding(start = inset, top = inset, bottom = inset, end = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(26.dp - inset),
                        ) {
                            AppIcon(target.packageName, target.displayName)
                            Column(
                                Modifier.weight(1f).clickable { onEntryTargetChange(target.key) },
                            ) {
                                Text(target.displayName, style = MaterialTheme.typography.titleMediumEmphasized)
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (mismatch) VersionRed else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                Icons.Filled.ChevronRight,
                                when (target.key) {
                                    HyperOsApps.route -> "打开 HyperOS 设置"
                                    SECURITY_KEY -> "打开手机管家设置"
                                    ASSISTANT_TARGET_KEY -> "打开智能助理设置"
                                    "systemui" -> "打开系统界面设置"
                                    else -> "打开底栏入口设置"
                                },
                                modifier = Modifier.clickable { onEntryTargetChange(target.key) },
                            )
                            Switch(
                                checked = HyperOsApps.isEnabled(target, settings),
                                onCheckedChange = { HyperOsApps.setEnabled(target, it, settings, actions) },
                            )
                        }
                    }
                }
            }
        }
    }
    ManagerAppAlphabet(index, listState, settings, listBackdrop,
        MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface,
        MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary,
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()),
    )
    }
}

@Composable
private fun MaterialDouyinTopChannels(target: TargetSpec, settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    val pins = DouyinTopChannels.pins(DouyinTopChannels.DEFAULT_PINS)
    val channels = DouyinTopChannels.ordered(settings.douyinTopChannels, DouyinTopChannels.DEFAULT_PINS)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
            top = padding.calculateTopPadding()+12.dp, bottom = padding.calculateBottomPadding()+16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(if (channels.isEmpty()) "正在读取已安装抖音的频道列表…"
                else "关注、直播、推荐常驻；其余标签仅在显示该页面时出现。标签始终按原生页面顺序排列，切换时连续过渡。",
                modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium)
        }
        items(channels, key = { it.id }) { channel ->
            val checked = channel.id in pins
            Card(modifier = Modifier.animateItem(), shape = MaterialTheme.shapes.extraLarge) {
                ListItem(
                    headlineContent = { Text(channel.label) },
                    supportingContent = { Text(if (checked) "常驻顶栏 · 按原生页面顺序排列" else "仅在显示该页面时出现") },
                    trailingContent = {
                        Switch(checked = checked, enabled = false, onCheckedChange = { })
                    },
                )
            }
        }
    }
}

@Composable
private fun MaterialTikTokTopChannels(target: TargetSpec, settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    val pins = TikTokTopChannels.pins(config.tiktokPinnedTabs)
    val channels = TikTokTopChannels.ordered(settings.tiktokTopChannels, config.tiktokPinnedTabs)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
            top = padding.calculateTopPadding()+12.dp, bottom = padding.calculateBottomPadding()+16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(if (channels.isEmpty()) "正在读取已安装 TikTok的频道列表…"
                else "已选择 ${pins.size}/3。先开启的页面在最右侧，后开启的依次向左排列；其余位置跟随当前页面。",
                modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium)
        }
        items(channels, key = { it.id }) { channel ->
            val checked = channel.id in pins
            Card(modifier = Modifier.animateItem(), shape = MaterialTheme.shapes.extraLarge) {
                ListItem(
                    headlineContent = { Text(channel.label) },
                    supportingContent = { Text(if (checked) "常驻顶栏 · 从右第 ${pins.indexOf(channel.id)+1} 位"
                        else if (pins.size >= TikTokTopChannels.MAX_PINS) "已选满三个，关闭一个后可继续选择" else "不常驻") },
                    trailingContent = {
                        Switch(checked = checked, enabled = checked || pins.size < TikTokTopChannels.MAX_PINS,
                            onCheckedChange = { enabled -> actions.setAppConfig(target.packageName,
                                config.copy(tiktokPinnedTabs = TikTokTopChannels.toggle(config.tiktokPinnedTabs, channel.id, enabled))) })
                    },
                )
            }
        }
    }
}

@Composable
private fun MaterialAssistantSettings(padding: PaddingValues, blurPercent: Int, onBlurChange: (Int) -> Unit,
    tintPercent: Int, onTintChange: (Int) -> Unit,
    scalePercent: Int, onScaleChange: (Int) -> Unit) {
    LazyColumn(
        userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
        top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp)) {
        item {
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(16.dp)) {
                    MaterialEffectSlider(
                        ASSISTANT_BLUR_TITLE, blurPercent.toFloat(), 0f..100f, detents = listOf(SliderDetent(30f, "30%")),
                        valueFormatter = { "${it.roundToInt()}%" },
                    ) { value ->
                        val percent = value.roundToInt()
                        if (percent != blurPercent) onBlurChange(percent)
                    }
                    Text(ASSISTANT_BLUR_SUMMARY, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(16.dp)) {
                    MaterialEffectSlider(
                        ASSISTANT_TINT_TITLE, tintPercent.toFloat(), 0f..100f, detents = listOf(SliderDetent(25f, "25%")),
                        valueFormatter = { "${it.roundToInt()}%" },
                    ) { value ->
                        val percent = value.roundToInt()
                        if (percent != tintPercent) onTintChange(percent)
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(16.dp)) {
                    MaterialEffectSlider(
                        ASSISTANT_SCALE_TITLE, scalePercent.toFloat(), 0f..100f, detents = listOf(SliderDetent(30f, "30%")),
                        valueFormatter = { "${it.roundToInt()}%" },
                    ) { value ->
                        val percent = value.roundToInt()
                        if (percent != scalePercent) onScaleChange(percent)
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialSystemUiSettings(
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
        LockScreenEditor(config, padding, miuix = false, settings = settings, save = ::save)
        return
    }
    if (section == SystemUiSection.LOCK_MATERIAL) {
        LockMaterialPage(config, padding, miuix = false, settings = settings, save = ::save)
        return
    }
    if (section == SystemUiSection.GESTURE_HINT) {
        LazyColumn(contentPadding = padding) {
            item {
                Card { MaterialSwitchRow("自动隐藏", "关闭后在应用内持续显示，桌面和最近任务仍隐藏。", config.gestureHintAutoHide) { save(config.copy(gestureHintAutoHide = it)) } }
            }
            item {
                Card { MaterialSwitchRow("跟随窗口", "提示线随应用窗口移动，关闭后使用系统原生动效",
                    config.gestureHintFollowWindow) { save(config.copy(gestureHintFollowWindow = it)) } }
            }
        }
        return
    }
    if (section == null || section == SystemUiSection.ISLAND) {
        LazyColumn(
            userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp),
        ) {
            if (section == null) {
                items(SystemUiSection.entries.filter { SystemUiSection.parentRoute(it.route) == "systemui" }, key = { it.route }) { feature ->
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                Modifier.weight(1f).clickable { onNavigate(feature.route) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(feature.title, style = MaterialTheme.typography.titleMediumEmphasized)
                                    Text(feature.summary, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Filled.ChevronRight, null)
                            }
                            if (feature.hasSwitch) Switch(
                                checked = feature.enabled(config),
                                onCheckedChange = { save(feature.update(config, it)) },
                            )
                        }
                    }
                }
                item(key = "systemui_glasmio_curve") {
                    Card { MaterialSwitchRow("glasmio连续曲线", "统一锁屏、侧边音量条、控制中心和通知中心的圆角",
                        config.systemUiGlasmioCurve) { save(config.copy(systemUiGlasmioCurve = it)) } }
                }
                if (io.github.offlineglass.BuildConfig.DEBUG_FUSION_TWO_ROWS) item {
                    Card {
                        MaterialEffectSlider("融合设备中心调试 · 模拟按键数量", config.systemUiFusionPreviewCount.toFloat(),
                            0f..4f, valueFormatter = { if (it.roundToInt() == 0) "关闭" else "${it.roundToInt()} 个" }) {
                            save(config.copy(systemUiFusionPreviewCount = it.roundToInt()))
                        }
                    }
                }
            } else {
                item {
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                        MaterialSwitchRow("连续曲线", "收起时让边界和描边使用连续曲线。", config.systemUiIslandContinuousCorners) {
                            save(config.copy(systemUiIslandContinuousCorners = it))
                        }
                        MaterialSwitchRow("始终显示描边", "收起时在浅色背景上也显示描边。", config.systemUiIslandAlwaysStroke) {
                            save(config.copy(systemUiIslandAlwaysStroke = it))
                        }
                        MaterialSwitchRow("实时音频动画", "实验功能，柱条随当前媒体应用的音频变化。", config.systemUiIslandAudio) {
                            save(config.copy(systemUiIslandAudio = it))
                        }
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
        LazyColumn(
            userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp)) {
            item {
                Card {
                    Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { onNavigate(SystemUiSection.SHADE_LIQUID.route) }.padding(16.dp)) {
                            Text("液态玻璃")
                            Text("调节模糊与折射", style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.Filled.ChevronRight, null)
                        Switch(checked = config.usesShadeLiquidGlass,
                            onCheckedChange = { save(config.copy(systemUiShadeEnabled = it, systemUiShadeSoftGlass = !it)) })
                    }
                    MaterialSwitchRow("原生材质", "使用系统原生材质。", !config.usesShadeLiquidGlass) { save(config.copy(systemUiShadeSoftGlass = it, systemUiShadeEnabled = !it)) }
                    }
                }
            }
            item {
                Card {
                    MaterialEffectSlider("通知卡片圆角大小", config.systemUiNotificationCornerPercent, 0f..200f,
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
        LazyColumn(
            userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp)) {
            if (!config.usesShadeLiquidGlass) {
                item { Text("开启液态玻璃后可调节模糊与折射。", Modifier.padding(16.dp)) }
                return@LazyColumn
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.padding(16.dp)) {
                        if (maximum > 0) {
                            MaterialEffectSlider("背景模糊半径", maximum * config.systemUiBlurFraction,
                                0f..maximum.toFloat(), detents = listOf(SliderDetent(minOf(30, maximum).toFloat(), "${minOf(30, maximum)} px")), valueFormatter = ::formatSystemUiButtonBlurPx) {
                                actions.setAppConfig(target.packageName, config.copy(systemUiBlurFraction =
                                    io.github.offlineglass.hook.adapters.systemui.systemUiBlurFractionAtRadius(it, maximum)))
                            }
                            Text("0 关闭模糊；原生上限 $maximum px。松手后自动保存并生效。")
                        } else Text("等待系统报告原生模糊上限，请先展开一次通知或控制中心。")
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.padding(16.dp)) {
                        MaterialEffectSlider("背景缩放幅度", config.systemUiShadeBackgroundScalePercent.toFloat(),
                            0f..100f, detents = listOf(SliderDetent(15f, "15%")), valueFormatter = { "${it.roundToInt()}%" }) {
                            save(config.copy(systemUiShadeBackgroundScalePercent = it.roundToInt()))
                        }
                        MaterialEffectSlider("背景混色强度", config.systemUiShadeBackgroundBlendPercent.toFloat(),
                            0f..100f, detents = listOf(SliderDetent(100f, "100%")), valueFormatter = { "${it.roundToInt()}%" }) {
                            save(config.copy(systemUiShadeBackgroundBlendPercent = it.roundToInt()))
                        }
                        MaterialEffectSlider("液态玻璃折射强度", config.systemUiShadeGlassStrength * 100f, 0f..(GlassConfig.MAX_SHADE_STRENGTH * 100f), detents = listOf(SliderDetent(300f, "300%")), valueSuffix = "%") {
                            actions.setAppConfig(target.packageName, config.copy(systemUiShadeGlassStrength = it / 100f))
                        }
                        MaterialEffectSlider("液态玻璃折射范围", config.systemUiShadeRefractionRange * 100f,
                            0f..(GlassConfig.MAX_SHADE_RANGE * 100f), detents = listOf(SliderDetent(170f, "170%")), valueSuffix = "%") {
                            save(config.copy(systemUiShadeRefractionRange = it / 100f))
                        }
                    }
                }
            }
        }
        return
    }
}

@Composable
private fun MaterialHomeParameters(
    section: HomeParameterSection,
    target: TargetSpec,
    settings: ManagerSettings,
    padding: PaddingValues,
    actions: UiActions,
) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    if (section == HomeParameterSection.DOCK) {
        HomeDockEditor(config, padding, actions, miuix = false)
        return
    }
    val description = if (section == HomeParameterSection.MATERIAL && config.homeLiquidGlassEnabled)
        HOME_MATERIAL_DESCRIPTION
    else if (section == HomeParameterSection.MATERIAL && !config.homeLiquidGlassEnabled)
        "按系统原有模糊强度的百分比调整。100% 保留原生效果。" else section.description
    LazyColumn(
        userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 16.dp,
        ),
    ) {
        item {
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(16.dp)) {
                    when (section) {
                        HomeParameterSection.DOCK -> Unit
                        HomeParameterSection.FOLDERS_AND_WIDGETS -> {
                            MaterialEffectSlider("大文件夹和小组件圆角大小", config.homeLargeFolderRadiusPercent, 0f..200f, valueSuffix = "%") {
                                actions.setAppConfig(target.packageName, config.copy(homeLargeFolderRadiusPercent = it))
                            }
                            if (!config.homeLiquidGlassEnabled) MaterialEffectSlider(
                                "负一屏小组件底色透明度",
                                100f - config.homeWidgetTintStrength, 0f..100f, valueSuffix = "%",
                                onChange = actions.setHomeWidgetTransparency,
                            )
                        }
                        HomeParameterSection.MATERIAL -> if (!config.homeLiquidGlassEnabled) {
                            HomeNativeParameters(config, actions, miuix = false)
                        } else {
                            MaterialEffectSlider("小组件透明度", (100f - config.homeWidgetTintStrength).coerceIn(60f, 100f), 60f..100f, valueSuffix = "%", onChange = actions.setHomeWidgetTransparency)
                            MaterialEffectSlider("模糊半径", config.homeGlassBlurRadius, 0f..16f, detents = listOf(SliderDetent(0f, "0")), onChange = actions.setHomeGlassBlur)
                            MaterialEffectSlider("折射强度", config.homeGlassRefractionPercent, 0f..GlassConfig.MAX_HOME_GLASS_REFRACTION_PERCENT, detents = listOf(SliderDetent(350f, "350%")), valueSuffix = "%") {
                                actions.setAppConfig(target.packageName, config.copy(homeGlassRefractionPercent = it))
                            }
                        }
                    }
                    description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

@Composable
private fun MaterialAppOverride(target: TargetSpec, settings: ManagerSettings, padding: PaddingValues, actions: UiActions,
    onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    val isBilibili = target.key == "bilibili" || target.key == "bilibili_in"
    val isXhs = target.key == "xhs"
    val labels = if (target.key == "spotify") emptyList() else entryLabels(target.key, settings)
    val toggleIndices = labels.indices.filter { labels[it].isNotBlank() }
    LazyColumn(
        userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp),
    ) {
        if (isXhs) {
            item {
                ManagerGroupHeading("拓展功能") {
                    Text("拓展功能", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium)
                }
                ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                    Card(onClick = openMenu, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                        ListItem(headlineContent = { Text("独立快捷键") },
                            supportingContent = { Text(selected) },
                            trailingContent = { Icon(Icons.Filled.ChevronRight, null) })
                    }
                }
            }
        }
        if (isBilibili) {
            item {
                ManagerGroupHeading("拓展功能") {
                    Text("拓展功能", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium)
                }
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                        ListItem(headlineContent = { Text("独立快捷键") }, supportingContent = { Text(selected) },
                            trailingContent = { Icon(Icons.Filled.ChevronRight, null) }, modifier = Modifier.clickable(onClick = openMenu))
                    }
                    val international = target.key == "bilibili_in"
                    val ambient = if (international) config.bilibiliInVideoAmbient else config.bilibiliVideoAmbient
                    val summary = if (international) "实验性：以低频画面取样生成柔和模糊背景，保留系统状态栏图标；默认关闭。"
                        else "以低频画面取样生成柔和模糊背景，保留系统状态栏图标；默认关闭。"
                    MaterialSwitchRow("播放页状态栏氛围背景", summary, ambient) { checked ->
                        val next = if (international) config.copy(bilibiliInVideoAmbient = checked)
                            else config.copy(bilibiliVideoAmbient = checked)
                        actions.setAppConfig(target.packageName, next)
                    }
                }
            }
        }
        if (target.key == "mi_home") {
            item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    ListItem(
                        headlineContent = { Text("长按菜单") },
                        supportingContent = { Text("菜单模糊、底色与桌面背景效果") },
                        trailingContent = { Text("›") },
                        modifier = Modifier.clickable { onNavigate("mi_home/shortcut-menu") },
                    )
                }
            }
            item {
                HomeMaterialMenu(settings, config, actions) { selected, open ->
                    Card(onClick = open, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                        ListItem(headlineContent = { Text("材质") }, supportingContent = { Text(selected) },
                            trailingContent = { Icon(Icons.Filled.ChevronRight, null) })
                    }
                }
            }
            for (section in HomeParameterSection.entries) {
                if (section == HomeParameterSection.MATERIAL && !config.homeLiquidGlassEnabled) continue
                item(key = section.route) {
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ListItem(
                                headlineContent = { Text(section.title) },
                                trailingContent = { Icon(Icons.Filled.ChevronRight, null) },
                                modifier = Modifier.weight(1f).clickable { onNavigate(section.route) },
                            )
                            if (section == HomeParameterSection.DOCK) {
                                Switch(checked = config.homeDockEnabled,
                                    onCheckedChange = {
                                        actions.setAppConfig(target.packageName, config.copy(homeDockEnabled = it))
                                    })
                                Spacer(Modifier.width(16.dp))
                            }
                        }
                    }
                }
            }
        }
        if (target.key == "apple_music" || target.key == "apple_classical") {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    MaterialSwitchRow("经典玫红", "将应用强调色切换为 #FA2D48。", config.appleMusicClassicAccent) {
                        actions.setAppConfig(target.packageName, config.copy(appleMusicClassicAccent = it))
                    }
                }
            }
        }
        if (target.key == "mi_health") {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    MaterialSwitchRow("使用 iOS 底栏图标", "心形、跑步、手表、人物；关闭后恢复原图标。", config.miHealthIosIcons) {
                        actions.setAppConfig(target.packageName, config.copy(miHealthIosIcons = it))
                    }
                    MaterialSwitchRow("精简我的页面", "隐藏会员、小习惯、运动健康周报、活力竞赛和健康问诊卡片。", config.miHealthSimplifyMine) {
                        actions.setAppConfig(target.packageName, config.copy(miHealthSimplifyMine = it))
                    }
                }
            }
        }
        if (target.key == "tiktok") {
            item {
                ManagerGroupHeading("拓展功能") {
                    Text("拓展功能", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium)
                }
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                        ListItem(headlineContent = { Text("独立快捷键") },
                            supportingContent = { Text(selected) },
                            trailingContent = { Icon(Icons.Filled.ChevronRight, null) },
                            modifier = Modifier.clickable(onClick = openMenu))
                    }
                    MaterialSwitchRow("竖屏视频上下铺满（实验）", "对 9:16 及更修长的视频等比缩放至屏幕上下边界，可能裁切左右；关闭恢复完整居中。切换后重新进入视频生效。", config.tiktokTallVideoFill) {
                        actions.setAppConfig(target.packageName, config.copy(tiktokTallVideoFill = it))
                    }
                    ManagerSliderGroup {
                        if (config.feedScrollCollapse) {
                            MaterialEffectSlider("底栏折叠等待时长", config.douyinCollapseSeconds.toFloat(),
                                15f..120f, valueSuffix = " 秒") {
                                actions.setAppConfig(target.packageName, config.copy(douyinCollapseSeconds = kotlin.math.round(it).toInt()))
                            }
                        }
                        MaterialEffectSlider("顶栏和底栏底色透明度", config.shortVideoBarTransparency, 0f..100f, valueSuffix = "%") {
                            actions.setAppConfig(target.packageName, config.withShortVideoTransparency(it))
                        }
                    }
                }
            }
        }
        if (target.key == "hongguo") {
            item {
                ManagerGroupHeading("拓展功能") {
                    Text("拓展功能", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium)
                }
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                        ListItem(headlineContent = { Text("独立快捷键") },
                            supportingContent = { Text(selected) },
                            trailingContent = { Icon(Icons.Filled.ChevronRight, null) },
                            modifier = Modifier.clickable(onClick = openMenu))
                    }
                    ManagerSliderGroup {
                        if (config.feedScrollCollapse) {
                            MaterialEffectSlider("首页底栏折叠等待时长", config.hongguoCollapseSeconds.toFloat(),
                                15f..120f, valueSuffix = " 秒") {
                                actions.setAppConfig(target.packageName, config.copy(hongguoCollapseSeconds = kotlin.math.round(it).toInt()))
                            }
                        }
                        MaterialEffectSlider("底栏底色透明度", config.shortVideoBarTransparency, 0f..100f,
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
                    Text("拓展功能", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium)
                }
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                        ListItem(headlineContent = { Text("独立快捷键") },
                            supportingContent = { Text(selected) },
                            trailingContent = { Icon(Icons.Filled.ChevronRight, null) },
                            modifier = Modifier.clickable(onClick = openMenu))
                    }
                    ManagerSliderGroup {
                        if (config.feedScrollCollapse) {
                            MaterialEffectSlider("底栏折叠等待时长", config.douyinCollapseSeconds.toFloat(),
                                15f..120f, valueSuffix = " 秒") {
                                actions.setAppConfig(target.packageName, config.copy(douyinCollapseSeconds = kotlin.math.round(it).toInt()))
                            }
                        }
                        MaterialEffectSlider("顶栏和底栏底色透明度", config.shortVideoBarTransparency, 0f..100f, valueSuffix = "%") {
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
                        Text("拓展功能", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (target.key == "wechat") {
                    Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                        ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                            ListItem(headlineContent = { Text("独立快捷键") }, supportingContent = { Text(selected) }, modifier = Modifier.clickable { openMenu() }, trailingContent = { Icon(Icons.Filled.ChevronRight, null) })
                        }
                        MaterialSwitchRow("重构菜单", "点击聊天加号展开图文列表，保留键盘", config.wechatRebuildMenu) { actions.setAppConfig(target.packageName, config.copy(wechatRebuildMenu = it)) }
                    }
                } else ManagerShortcutMenu(settings, target, config, actions) { selected, openMenu ->
                    Card(onClick = openMenu, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                        ListItem(headlineContent = { Text("独立快捷键") },
                            supportingContent = { Text(selected) },
                            trailingContent = { Icon(Icons.Filled.ChevronRight, null) })
                    }
                }
            }
        }
        if (target.key == "weibo") {
            item {
                Card(shape = MaterialTheme.shapes.extraLarge) {
                    MaterialSwitchRow("重构首页顶栏", "仅改造首页推荐、关注与三个原生操作入口；关闭后恢复原首页布局。", config.weiboHomeTopBar) {
                        actions.setAppConfig(target.packageName, config.copy(weiboHomeTopBar = it))
                    }
                }
            }
        }
        if (target.key == "spotify") {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    MaterialSwitchRow("主题色播放进度", "歌曲主题色随播放进度从左向右铺满迷你播放器。", config.spotifyProgressFill) {
                        actions.setAppConfig(target.packageName, config.copy(spotifyProgressFill = it))
                    }
                    MaterialSwitchRow("创建键独立到右侧", "创建键独立为绿色圆形按钮，整体屏幕左右边距不变。", config.detachedPublish) {
                        actions.setAppConfig(target.packageName, config.copy(detachedPublish = it))
                    }
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        MaterialEffectSlider("底栏底色透明度", config.spotifyTransparency, 0f..100f, valueSuffix = "%") {
                            actions.setAppConfig(target.packageName, config.withShortVideoTransparency(it).copy(spotifyBarOpacity = 1f))
                        }
                    }
                }
            }
        }
        if (target.key == "netease" || target.key == "qqmusic") {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        MaterialEffectSlider("底栏与迷你播放器底色透明度系数", config.spotifyBarOpacity * 100f, 0f..100f, valueSuffix = "%") {
                            actions.setAppConfig(target.packageName, config.copy(spotifyBarOpacity = it / 100f))
                        }
                    }
                }
            }
        }
        if (target.key == "meituan_main") {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    MaterialSwitchRow("小团按键独立到右侧", "开启后三个页面在左，小团图标居中显示在右侧圆形液态玻璃按键内；关闭后回到底栏。", config.meituanDetachedXiaotuan) {
                        actions.setAppConfig(target.packageName, config.copy(meituanDetachedXiaotuan = it))
                    }
                    Text("视频入口固定隐藏，不受美团自身设置影响。", modifier = Modifier.padding(20.dp))
                }
            }
        }
        if (target.key == "mi_market") {
            item { Card(shape = MaterialTheme.shapes.extraLarge) {
                Text(if (target.key == "mi_market") "请在应用商店设置中关闭视频广告页面" else "请在美团设置中关闭视频广告页面", modifier = Modifier.padding(20.dp))
            } }
        } else if (target.key == "wechat") {
            item {
                Card(shape = MaterialTheme.shapes.extraLarge) {
                    Text("为了保障正常功能使用，不支持关闭页面", modifier = Modifier.padding(20.dp))
                }
            }
        } else if (target.key == "zhihu" && labels.isEmpty()) {
            item {
                Text("请先打开知乎主页，读取实际底栏后再设置入口开关。", modifier = Modifier.padding(20.dp))
            }
        } else if ((labels.isNotEmpty() || target.key in setOf("hongguo", "weread", "fanqie")) && target.key != "meituan_main") {
            item {
                ManagerGroupHeading("页面开关") { Text("页面开关", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium) }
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
private fun MaterialInlineSwitch(title: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    if (LocalDemoScene.current != null) return DemoSwitchRow(title, null, checked, true, onChecked)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

@Composable
private fun MaterialColorSliders(color: Int, onColor: (Int) -> Unit) {
    val red = Color.red(color).toFloat()
    val green = Color.green(color).toFloat()
    val blue = Color.blue(color).toFloat()
    MaterialEffectSlider("红色", red, 0f..255f, red.toInt().toString()) { onColor(Color.rgb(it.toInt(), green.toInt(), blue.toInt())) }
    MaterialEffectSlider("绿色", green, 0f..255f, green.toInt().toString()) { onColor(Color.rgb(red.toInt(), it.toInt(), blue.toInt())) }
    MaterialEffectSlider("蓝色", blue, 0f..255f, blue.toInt().toString()) { onColor(Color.rgb(red.toInt(), green.toInt(), it.toInt())) }
}

@Composable
private fun MaterialEffects(settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    val config = settings.glass
    LazyColumn(
        userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp),
    ) {
        item {
            Card(shape = MaterialTheme.shapes.extraLarge) {
                Column {
                    MaterialSwitchRow("选中项强调色", "使用应用强调色显示当前选中的栏目。", config.selectedAccent) {
                        actions.setGlassConfig(config.copy(selectedAccent = it))
                    }
                    MaterialSwitchRow("仅显示图标", "隐藏文字标签。", config.iconOnly) {
                        actions.setGlassConfig(config.copy(iconOnly = it))
                    }
                }
            }
        }
        item {
            Card(shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(18.dp)) {
                    Text("通用底栏模糊", style = MaterialTheme.typography.titleMedium)
                    Text("使用 Android 的背景取景与 RenderEffect，不依赖小米专有模糊接口。")
                }
            }
        }
        item {
            Card(shape = MaterialTheme.shapes.extraLarge) {
                if (LocalDemoScene.current != null) DemoChoice("底栏明暗模式",
                    listOf("跟随系统", "浅色", "深色"), config.themeMode.coerceIn(0, 2),
                    { actions.setGlassConfig(config.copy(themeMode = it)) })
                else Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("底栏明暗模式", style = MaterialTheme.typography.titleLargeEmphasized)
                    val modes = listOf(GlassConfig.THEME_SYSTEM to "跟随系统", GlassConfig.THEME_LIGHT to "浅色", GlassConfig.THEME_DARK to "深色")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        modes.forEachIndexed { index, (mode, label) ->
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                                selected = config.themeMode == mode,
                                onClick = { actions.setGlassConfig(config.copy(themeMode = mode)) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
        }
        item {
            Card(shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    MaterialEffectSlider("单个栏目宽度", config.tabWidth, 64f..92f, "${config.tabWidth.toInt()} dp") {
                        actions.setGlassConfig(config.copy(tabWidth = it))
                    }
                    MaterialEffectSlider("底部间距", config.bottomPadding, 4f..28f, "${config.bottomPadding.toInt()} dp") {
                        actions.setGlassConfig(config.copy(bottomPadding = it))
                    }
                    MaterialEffectSlider("模糊半径", config.blurRadius, 0f..16f, "${"%.1f".format(config.blurRadius)}") {
                        actions.setGlassConfig(config.copy(blurRadius = it))
                    }
                    MaterialEffectSlider("底栏高度", config.barHeight, GlassConfig.MIN_BAR_HEIGHT..GlassConfig.MAX_BAR_HEIGHT, "${config.barHeight.toInt()} dp") {
                        actions.setGlassConfig(config.copy(barHeight = it))
                    }
                    MaterialEffectSlider("图标比例", config.iconScale, 0.80f..1.20f, "${(config.iconScale * 100).toInt()}%") {
                        actions.setGlassConfig(config.copy(iconScale = it))
                    }
                    MaterialEffectSlider("文字大小", config.textSize, 9f..14f, "${"%.1f".format(config.textSize)} sp") {
                        actions.setGlassConfig(config.copy(textSize = it))
                    }
                }
            }
        }
        item {
            Text(
                "保存后关闭并重新打开目标应用即可读取新配置，无需重启手机。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun ListItem(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    if (LocalDemoScene.current != null) {
        DemoSurface {
            // Some rows delegate taps to their parent card. Leave the row itself non-clickable.
            val colors = io.github.neoruaa.glasmio.core.LocalGlassColors.current
            io.github.neoruaa.glasmio.ui.GlasmioListRow(
                modifier = modifier, leading = leadingContent, trailing = trailingContent,
                titleContent = {
                    androidx.compose.material3.ProvideTextStyle(
                        io.github.neoruaa.glasmio.core.IosTypography.body.copy(color = colors.content), headlineContent)
                },
                subtitleContent = supportingContent?.let { supporting ->
                    { androidx.compose.material3.ProvideTextStyle(
                        io.github.neoruaa.glasmio.core.IosTypography.subheadline.copy(color = colors.secondaryContent), supporting) }
                },
            )
        }
    } else androidx.compose.material3.ListItem(headlineContent = headlineContent, modifier = modifier,
        supportingContent = supportingContent, leadingContent = leadingContent, trailingContent = trailingContent)
}

@Composable
private fun MaterialSwitchCard(title: String, summary: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Card(shape = MaterialTheme.shapes.extraLarge) {
        if (LocalDemoScene.current != null) DemoSwitchRow(title, summary, checked, true, onChecked)
        else ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(summary) },
            trailingContent = { Switch(checked, onChecked) },
        )
    }
}

@Composable
internal fun MaterialSwitchRow(title: String, summary: String, checked: Boolean,
    enabled: Boolean = true, onChecked: (Boolean) -> Unit) {
    if (LocalDemoScene.current != null) DemoSwitchRow(title, summary, checked, enabled, onChecked)
    else ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked, onChecked, enabled = enabled) },
    )
}

@Composable
private fun MaterialSliderControl(value: Float, onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>, detents: List<SliderDetent>) {
    if (LocalDemoScene.current != null) DemoSlider(value, onValueChange, onValueChangeFinished, valueRange, detents)
    else androidx.compose.material3.Slider(value, onValueChange, valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = Modifier.managerSliderGesture().sliderDetentTicks(detents, valueRange, value, 10f))
}

@Composable
internal fun MaterialEffectSlider(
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
    onChange: (Float) -> Unit,
) {
    ExcludeControlCardTilt()
    val view = LocalView.current
    var localValue by remember(value) { mutableFloatStateOf(value) }
    var pendingCommit by remember { mutableStateOf<Float?>(null) }
    var lastCommittedValue by remember(value) { mutableFloatStateOf(value) }
    val lastPrev = remember { mutableFloatStateOf(value) }
    val detentController = remember(detents, range, value) { SliderDetentController(detents, range, value) }
    LaunchedEffect(value) { localValue = value }
    // Dragging only changes this lightweight local value. Commit once after
    // release, with a short inactivity fallback for devices whose Slider
    // occasionally misses onValueChangeFinished.
    LaunchedEffect(pendingCommit) {
        val candidate = pendingCommit ?: return@LaunchedEffect
        kotlinx.coroutines.delay(250)
        if (pendingCommit == candidate && candidate != lastCommittedValue) {
            lastCommittedValue = candidate
            pendingCommit = null
            onChange(candidate)
        }
    }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (LocalDemoScene.current != null) {
                Column(Modifier.weight(1f)) {
                    val label = managerText(title)
                    ManagerCardTitle(label.substringBefore('\n'))
                    if ('\n' in label) ManagerCardDescription(label.substringAfter('\n'))
                }
            } else Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                valueFormatter?.invoke(localValue) ?: if (valueSuffix.isEmpty()) "${"%.1f".format(localValue)}" else "${localValue.toInt()}$valueSuffix",
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        MaterialSliderControl(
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
            detents = detents,
        )
        SliderDetentLabels(detents, range, if (LocalDemoScene.current != null) DemoSliderInset else 10f)
    }
}

@Composable
private fun MaterialSettings(settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    LazyColumn(
        userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp),
    ) {
        item {
            ManagerGroupHeading("外观与布局") {
                Text("外观与布局", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium)
            }
            Card(shape = managerMaterialShape()) {
                Column {
                    ManagerMaterialSettingsRow(settings, MaterialTheme.colorScheme.onSurface, actions::selectManagerMaterial)
                    MaterialSwitchRow(
                        title = "顶部渐变模糊",
                        summary = "在已适配的页面，用渐变模糊替代顶部半透明渐变。",
                        checked = settings.glass.topGradientBlurEnabled,
                        onChecked = { actions.setGlassConfig(settings.glass.copy(topGradientBlurEnabled = it)) },
                    )
                    MaterialSwitchRow(
                        title = "底部渐变模糊",
                        summary = "模糊区域与状态栏等高。抖音、TikTok 和红果除外。",
                        checked = settings.glass.bottomGradientBlurEnabled,
                        onChecked = { actions.setGlassConfig(settings.glass.copy(bottomGradientBlurEnabled = it)) },
                    )
                    if (!settings.usesGlasmioControls) MaterialSwitchRow(
                        title = "描边",
                        summary = "控制适配玻璃控件的边缘高光和细描边。",
                        checked = settings.outlineEnabled,
                        onChecked = actions.setOutlineEnabled,
                    )
                    MaterialSwitchRow(
                        title = "底栏无字模式",
                        summary = "有图标和文字的底栏只显示图标，并垂直居中。",
                        checked = settings.glass.bottomBarIconOnly,
                        onChecked = { actions.setGlassConfig(settings.glass.copy(bottomBarIconOnly = it)) },
                    )
                    MaterialSwitchRow("动态配色", "从系统壁纸提取颜色。", settings.dynamicColor, onChecked = actions.setDynamicColor)
                    if (LocalDemoScene.current != null) Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp)) { MaterialBottomBarGeometrySliders(settings, actions) }
                    else MaterialBottomBarGeometrySliders(settings, actions)
                }
            }
        }
        item {
            ManagerGroupHeading("动画") {
                Text("动画", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium)
            }
            Card(shape = MaterialTheme.shapes.extraLarge) {
                Column {
                    MaterialSwitchRow(
                        title = "底栏自动折叠",
                        summary = "适配应用可在滑动或停留时自动折叠底栏。",
                        checked = settings.glass.feedScrollCollapse,
                        onChecked = { actions.setGlassConfig(settings.glass.copy(feedScrollCollapse = it)) },
                    )
                    if (!settings.usesGlasmioControls) {
                        MaterialSwitchRow(
                            title = "姿态动态效果",
                            summary = "随握持角度改变液态折射和阴影；关闭后使用静态效果。",
                            checked = settings.glass.postureEffectsEnabled,
                            onChecked = { actions.setGlassConfig(settings.glass.copy(postureEffectsEnabled = it)) },
                        )
                        MaterialSwitchRow(
                            title = "简化切页动画",
                            summary = "开启时滑块保持原尺寸平移并保留折射；关闭后恢复放大。冷切页等待不变。",
                            checked = settings.glass.simplifyTabSwitch,
                            onChecked = { actions.setGlassConfig(settings.glass.copy(simplifyTabSwitch = it)) },
                        )
                        MaterialSwitchRow(
                            title = "滑块照亮效果",
                            summary = "关闭后取消底栏滑块交互时的照亮和阴影。",
                            checked = settings.glass.indicatorInteractionLightEnabled,
                            onChecked = { actions.setGlassConfig(settings.glass.copy(indicatorInteractionLightEnabled = it)) },
                        )
                    }
                }
            }
        }
        if (settings.glass.postureEffectsEnabled || !settings.solidBarEnabled) {
            item {
                ManagerGroupHeading("材质参数") {
                    Text("材质参数", Modifier.padding(start = 16.dp, top = 2.dp), style = MaterialTheme.typography.titleMedium)
                }
                Card(shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.padding(16.dp)) {
                        if (settings.usesGlasmioControls) {
                            MaterialGlasmioSliders(settings, actions)
                        } else {
                            if (settings.glass.postureEffectsEnabled) {
                            MaterialEffectSlider(
                                title = "粘滞感\n低值轻快回荡，高值缓慢流动 · 默认 25%",
                                value = settings.glass.liquidViscosity,
                                range = 0f..100f,
                                valueSuffix = "%",
                                detents = viscosityDetents,
                                onChange = { actions.setGlassConfig(settings.glass.copy(liquidViscosity = it)) },
                            )
                            MaterialEffectSlider(
                                title = "左右流动强度\n0% 关闭左右方向 · 100% 当前效果",
                                value = settings.glass.flowHorizontalStrength,
                                range = 0f..100f, valueSuffix = "%", hapticTriggerValue = 0f,
                                onChange = { actions.setGlassConfig(settings.glass.copy(flowHorizontalStrength = it)) },
                            )
                            MaterialEffectSlider(
                                title = "上下流动强度\n0% 关闭上下方向 · 100% 当前效果",
                                value = settings.glass.flowVerticalStrength,
                                range = 0f..100f, valueSuffix = "%", hapticTriggerValue = 0f,
                                onChange = { actions.setGlassConfig(settings.glass.copy(flowVerticalStrength = it)) },
                            )
                            }
                            if (!settings.solidBarEnabled) {
                                MaterialEffectSlider(
                                    title = "底色透明度\n深浅色统一 · 100% 为完全透明",
                                    value = (1f - settings.glass.lightAlpha) * 100f,
                                    range = 20f..100f, valueSuffix = "%", hapticTriggerValue = 100f,
                                    onChange = { actions.setGlassConfig(settings.glass.copy(
                                        lightAlpha = 1f - it / 100f, darkAlpha = 1f - it / 100f)) },
                                )
                                MaterialEffectSlider(
                                    title = "模糊半径\n默认 2.0",
                                    value = settings.glass.blurRadius,
                                    range = 0f..16f,
                                    hapticTriggerValue = 0f,
                                    onChange = {
                                        actions.setGlassConfig(settings.glass.copy(blurRadius = it))
                                    },
                                )
                            }
                            if (!settings.solidBarEnabled) {
                                MaterialEffectSlider(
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
                    }
                }
            }
        }
    }
}


@Composable
private fun MaterialBottomBarGeometrySliders(settings: ManagerSettings, actions: UiActions) {
    MaterialEffectSlider(
        title = "底栏高度\n50–64 dp",
        value = settings.glass.managerBarHeight,
        range = GlassConfig.MIN_BAR_HEIGHT..GlassConfig.MAX_BAR_HEIGHT,
        detents = if (settings.glass.glassmioEnabled) listOf(SliderDetent(58f, "58 dp")) else listOf(SliderDetent(56f, "56 dp")),
        onPreview = { actions.previewGlassConfig(settings.glass.withManagerBarHeight(it)) },
        onChange = { actions.setGlassConfig(settings.glass.withManagerBarHeight(it)) },
    )
    MaterialEffectSlider("底栏左右边距", settings.glass.fullBarSideMarginPercent, 50f..200f,
        valueSuffix = "%", detents = listOf(SliderDetent(100f, "100%")),
        onPreview = { actions.previewGlassConfig(settings.glass.copy(fullBarSideMarginPercent = it)) },
    ) { actions.setGlassConfig(settings.glass.copy(fullBarSideMarginPercent = it)) }
    MaterialEffectSlider("底栏底部边距", settings.glass.bottomBarMarginPercent, 50f..200f,
        valueSuffix = "%", detents = listOf(SliderDetent(100f, "100%")),
        onPreview = { actions.previewGlassConfig(settings.glass.copy(bottomBarMarginPercent = it)) },
    ) { actions.setGlassConfig(settings.glass.copy(bottomBarMarginPercent = it)) }
}

@Composable
private fun MaterialGlasmioSliders(settings: ManagerSettings, actions: UiActions) {
    val glass = settings.glass
    GlasmioParameter.entries.forEach { parameter ->
        androidx.compose.runtime.key(parameter) {
            MaterialEffectSlider(
                title = parameter.title,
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
private fun MaterialHomeMenuSettings(target: TargetSpec, settings: ManagerSettings, padding: PaddingValues, actions: UiActions) {
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    LazyColumn(
        userScrollEnabled = LocalManagerSliderGesture.current?.active != true,
        modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 12.dp), verticalArrangement = Arrangement.spacedBy(if (LocalDemoScene.current != null) 20.dp else 12.dp)) { item { Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) { Column(Modifier.padding(16.dp)) {
        MaterialEffectSlider(
            title = "二级菜单模糊半径\n低值精细调节 · 默认 1.8 dp",
            value = HomeMenuBlurControl.progressFromRadius(config.homeShortcutGlassBlurRadius), detents = listOf(SliderDetent(HomeMenuBlurControl.progressFromRadius(1.8f), "1.8 dp")),
            range = 0f..1f,
            valueFormatter = HomeMenuBlurControl::label,
        ) { progress ->
            actions.setAppConfig(target.packageName, config.copy(
                homeShortcutGlassBlurRadius = HomeMenuBlurControl.radiusFromProgress(progress)))
        }
        MaterialEffectSlider("桌面背景动画模糊半径\n默认 10 dp", config.homeShortcutBlurRadius, 0f..100f, "${config.homeShortcutBlurRadius.toInt()} dp", detents = listOf(SliderDetent(10f, "10 dp")), valueSuffix = " dp") { actions.setAppConfig(target.packageName, config.copy(homeShortcutBlurRadius = it)) }
        MaterialEffectSlider("菜单底色透明度\n跟随深浅色模式 · 100% 为完全透明", 100f - config.homeMenuTintOpacity, 0f..100f, "${(100f - config.homeMenuTintOpacity).toInt()}%", detents = listOf(SliderDetent(50f, "50%")), valueSuffix = "%") { actions.setAppConfig(target.packageName, config.copy(homeMenuTintOpacity = 100f - it)) }
        MaterialEffectSlider("桌面背景压暗程度", config.homeMenuDimAmount, 0f..100f, "${config.homeMenuDimAmount.toInt()}%", detents = listOf(SliderDetent(50f, "50%")), valueSuffix = "%") { actions.setAppConfig(target.packageName, config.copy(homeMenuDimAmount = it)) }
    } } } }
}
