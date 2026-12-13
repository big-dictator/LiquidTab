package io.github.offlineglass.ui

import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.targets.AdapterSource
import io.github.offlineglass.targets.AppCatalog
import io.github.offlineglass.targets.TargetSpec
import io.github.offlineglass.targets.XiaomiSystemTargets

/** Manager-only group. Member switches still write to the actual app packages. */
internal object HyperOsApps {
    const val route = "hyperos"
    private const val launcher = XiaomiSystemTargets.LAUNCHER_PACKAGE
    private val packages = listOf(
        "com.android.systemui", launcher, "com.miui.personalassistant", "com.miui.securitycenter",
    )
    private val entry = TargetSpec(route, route, "HyperOS", AdapterSource.DEDICATED)
    val members by lazy {
        packages.mapNotNull { packageName ->
            AppCatalog.uiTargets.firstOrNull { it.packageName == packageName }
        }
    }

    fun isVisible(installedPackages: Set<String>): Boolean = launcher in installedPackages

    fun targetForRoute(detailRoute: String): TargetSpec? =
        if (detailRoute == route) entry
        else AppCatalog.uiTargets.firstOrNull { it.key == detailRoute.substringBefore('/') }

    fun listTargets(settings: ManagerSettings, query: String, insideHyperOs: Boolean): List<TargetSpec> {
        if (insideHyperOs) return members
        val apps = AppCatalog.uiTargets.filter {
            it.packageName !in packages &&
                XiaomiSystemTargets.isVisibleInManager(it, settings.installedPackages) &&
                (query.isBlank() || it.displayName.contains(query, true) ||
                    ManagerTranslations.translate(it.displayName, settings.language).contains(query, true) || it.packageName.contains(query, true))
        }
        val showGroup = isVisible(settings.installedPackages) && (
            query.isBlank() || entry.displayName.contains(query, true) ||
                members.any { it.displayName.contains(query, true) || it.packageName.contains(query, true) }
            )
        return if (showGroup) listOf(entry) + apps else apps
    }

    fun isEnabled(target: TargetSpec, settings: ManagerSettings): Boolean =
        if (target == entry) members.any { settings.appEnabled[it.packageName] != false }
        else settings.appEnabled[target.packageName] != false

    fun setEnabled(target: TargetSpec, enabled: Boolean, settings: ManagerSettings, actions: UiActions) {
        if (target != entry) {
            actions.setAppEnabled(target.packageName, enabled)
            return
        }
        members.forEach { member ->
            if (isEnabled(member, settings) != enabled) actions.setAppEnabled(member.packageName, enabled)
        }
    }
}
