package io.github.offlineglass.ui

import androidx.compose.runtime.Composable
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.config.SidebarMode
import io.github.offlineglass.hook.adapters.securitycenter.SECURITY_PACKAGE
import io.github.offlineglass.hook.adapters.securitycenter.SIDEBAR_TITLE

private val materials = listOf(
    SidebarMode.NATIVE to "原生",
    SidebarMode.GLASMIO to "液态玻璃（glasmio）",
    SidebarMode.LEGACY to "液态玻璃（旧版）",
)
private val labels = materials.map { it.second }

internal val ManagerSettings.sidebarSelection get() = SidebarMode.resolve(
    appEnabled[SECURITY_PACKAGE] != false, appConfigs[SECURITY_PACKAGE]?.sidebarGlasmio == true)

@Composable
internal fun SidebarMaterialMenu(settings: ManagerSettings, actions: UiActions,
    row: @Composable (String, () -> Unit) -> Unit) {
    val selected = materials.indexOfFirst { it.first == settings.sidebarSelection }
    ManagerAnchoredPopup(settings, labels, onSelect = {
        if (it != selected) actions.setSidebarMode(materials[it].first)
    }, selectedIndex = selected, choiceTitle = SIDEBAR_TITLE) { row(labels[selected], it) }
}
