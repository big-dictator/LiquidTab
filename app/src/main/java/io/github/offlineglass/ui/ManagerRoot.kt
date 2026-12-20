package io.github.offlineglass.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.isSystemInDarkTheme
import io.github.offlineglass.config.ColorMode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.config.UiMode
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

@Composable
fun ManagerRoot(settings: ManagerSettings, actions: UiActions) {
    val postureView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect { managerRefractionScale = settings.glass.refractionScale }
    androidx.compose.runtime.SideEffect {
        managerHighlightTransparency.floatValue = settings.glass.highlightTransparency
    }
    androidx.compose.runtime.LaunchedEffect(settings.glass.liquidViscosity,
        settings.glass.flowHorizontalStrength, settings.glass.flowVerticalStrength) {
        io.github.offlineglass.rendering.LiquidMotion.configure(postureView,
            settings.glass.flowHorizontalStrength, settings.glass.flowVerticalStrength)
        io.github.offlineglass.rendering.PostureCompose.viscosity = settings.glass.liquidViscosity
        io.github.offlineglass.rendering.PostureCompose.update()
    }
    androidx.compose.runtime.DisposableEffect(postureView, settings.liquidGlassEnabled, settings.solidBarEnabled, settings.glass.postureEffectsEnabled) {
        io.github.offlineglass.rendering.PostureCompose.view = java.lang.ref.WeakReference(postureView)
        io.github.offlineglass.rendering.PostureGlass.track(postureView, settings.liquidGlassEnabled && !settings.solidBarEnabled && settings.glass.postureEffectsEnabled)
        onDispose { io.github.offlineglass.rendering.PostureGlass.track(postureView, false); io.github.offlineglass.rendering.PostureCompose.reset() }
    }
    WarmAppIcons(settings.installedPackages)
    var selectedPageName by rememberSaveable { mutableStateOf(ManagerPage.HOME.name) }
    val selectedPage = ManagerPage.available.firstOrNull { it.name == selectedPageName } ?: ManagerPage.HOME
    val onSelected: (ManagerPage) -> Unit = { selectedPageName = it.name }

    val dark = when (settings.colorMode) {
        ColorMode.SYSTEM -> isSystemInDarkTheme()
        ColorMode.LIGHT -> false
        ColorMode.DARK -> true
    }
    val controlAccent = if (settings.dynamicColor && settings.liquidGlassEnabled && !settings.solidBarEnabled) {
        when (settings.uiMode) {
            UiMode.MATERIAL -> androidx.compose.material3.MaterialTheme.colorScheme.primary
            UiMode.MIUIX -> top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.primary
        }
    } else null
    val sliderGestures = androidx.compose.runtime.remember { ManagerSliderGesture() }
    val outlineToolbar = remember { mutableStateOf<OutlineToolbar?>(null) }
    val controlCenterStackPage = remember { mutableStateOf<String?>(null) }
    CompositionLocalProvider(LocalManagerSliderGesture provides sliderGestures,
        LocalControlCenterStackPage provides controlCenterStackPage,
        LocalOutlineToolbar provides outlineToolbar,
        LocalManagerControlPrimary provides (if (settings.uiMode == UiMode.MATERIAL) androidx.compose.material3.MaterialTheme.colorScheme.primary
            else top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.primary),
        LocalManagerLanguage provides settings.language,
        LocalIosStyle provides settings.iosStyle,
        LocalIosAccentColor provides controlAccent,
        LocalIosDark provides dark, LocalIosSmoothing provides settings.glass.cornerSmoothing) {
    val rootBackdrop = rememberLayerBackdrop()
    val alertScene = rememberManagerGlasmioScene(Color.Transparent)
    var alertMounted by remember { mutableStateOf(false) }
    var popupMenu by androidx.compose.runtime.remember { mutableStateOf<ManagerPopupMenu?>(null) }
    var confirmation by remember { mutableStateOf<ManagerConfirmation?>(null) }
    var frostConfirmation by rememberSaveable { mutableStateOf(false) }
    val settingsActions = actions.copy(setFrostedGlassEnabled = { enabled ->
        if (enabled && settings.glass.blurRadius == 0f) frostConfirmation = true
        else actions.setFrostedGlassEnabled(enabled)
    })
    val notice = rememberRootPermissionNotice()
    val alert = confirmation?.let { request ->
        ManagerAlert(request.title, request.body,
            onDismiss = { if (confirmation === request) confirmation = null },
            onConfirm = {
                if (confirmation === request) {
                    confirmation = null
                    request.confirm()
                }
            })
    } ?: if (frostConfirmation) {
        ManagerAlert("开启磨砂玻璃", "当前模糊半径为 0。确认后将半径设为 4，并开启磨砂玻璃。",
            onDismiss = { frostConfirmation = false },
            onConfirm = {
                if (frostConfirmation) {
                    frostConfirmation = false
                    actions.setFrostedGlassEnabled(true)
                }
            })
    } else notice.takeIf { popupMenu == null }
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize()
        .then(if (alert != null || alertMounted) Modifier.managerGlasmioSource(alertScene) else Modifier)
        .then(if (popupMenu != null && !settings.solidBarEnabled) Modifier.layerBackdrop(rootBackdrop) else Modifier)) {
        CompositionLocalProvider(LocalOpenManagerPopupMenu provides { popupMenu = it }, LocalManagerConfirmation provides { confirmation = it }) {
            when (settings.uiMode) {
                UiMode.MATERIAL -> MaterialManager(settings, selectedPage, onSelected, settingsActions)
                UiMode.MIUIX -> MiuixManager(settings, selectedPage, onSelected, settingsActions)
            }
        }
    }
    popupMenu?.let { menu ->
        ManagerGlassPopupMenu(settings, rootBackdrop, menu, dark, onDismiss = { popupMenu = null })
    }
    ManagerGlassDialog(alertScene, alert) { alertMounted = it }
    }
    }
}
