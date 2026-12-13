package io.github.offlineglass.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.offlineglass.config.ColorMode
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.config.UiMode
import io.github.offlineglass.targets.TargetSpecRegistry

internal const val ASSISTANT_SCALE_TITLE = "桌面缩放幅度"
internal const val ASSISTANT_TINT_TITLE = "小组件底色不透明度"
internal const val ASSISTANT_BLUR_TITLE = "负一屏背景模糊半径"
internal const val ASSISTANT_BLUR_SUMMARY = "100% 使用系统原生半径，0% 关闭整页背景模糊。"

enum class ManagerPage(
    private val baseTitle: String,
    private val baseSelectedIcon: ImageVector,
    private val baseUnselectedIcon: ImageVector,
) {
    HOME("主页", Icons.Filled.Home, Icons.Outlined.Home),
    APPS("应用", Icons.Filled.Apps, Icons.Outlined.Apps),
    SETTINGS("设置", Icons.Filled.Settings, Icons.Outlined.Settings),
    ;

    val title: String get() = baseTitle
    val selectedIcon: ImageVector get() = baseSelectedIcon
    val unselectedIcon: ImageVector get() = baseUnselectedIcon

    companion object {
        val available: List<ManagerPage> get() = entries
    }
}

internal enum class ManagerHomeSubpage(val title: String) {
    NONE("主页"),
    DONATION("赞助本项目"),
    ACKNOWLEDGEMENTS("致谢"),
    AUTHOR("作者"),
}

internal enum class HomeParameterSection(val route: String, val title: String) {
    MATERIAL("mi_home/material", "材质参数"),
    DOCK("mi_home/dock", "Dock"),
    FOLDERS_AND_WIDGETS("mi_home/folders-and-widgets", "文件夹与小组件");

    val description: String?
        get() = when (this) {
            DOCK -> "高度 100% 为原有高度。圆角 0% 为直角。左右和底部边距同步调整，100% 为原有边距，0% 贴近屏幕边缘。松手后更新。"
            FOLDERS_AND_WIDGETS -> null
            MATERIAL -> "折射作用于文件夹、Dock、小组件和长按菜单。100% 为原有效果，0% 关闭折射。"
        }

    companion object {
        fun forRoute(route: String?) = entries.firstOrNull { it.route == route }
    }
}

internal enum class SystemUiSection(val route: String, val title: String, val summary: String) {
    GESTURE_HINT("systemui/gesture-hint", "手势提示线", "自动隐藏与窗口跟随"),
    ISLAND("systemui/island", "超级岛", "媒体适配和实时音频动画"),
    SHADE("systemui/shade", "通控中心", "通知、控制中心和音量面板的材质与模糊"),
    SHADE_MATERIAL("systemui/shade/material", "材质", "材质与连续曲线"),
    SHADE_LIQUID("systemui/shade/material/liquid", "液态玻璃", "模糊与折射");

    fun enabled(config: GlassConfig): Boolean = when (this) {
        GESTURE_HINT -> config.gestureHint
        ISLAND -> config.systemUiIslandEnabled
        SHADE, SHADE_MATERIAL, SHADE_LIQUID -> config.systemUiShadeEnabled
    }

    fun update(config: GlassConfig, enabled: Boolean): GlassConfig = when (this) {
        GESTURE_HINT -> config.copy(gestureHint = enabled)
        ISLAND -> config.copy(systemUiIslandEnabled = enabled)
        SHADE, SHADE_MATERIAL, SHADE_LIQUID -> config.copy(systemUiShadeEnabled = enabled)
    }

    companion object {
        fun parentRoute(route: String?) = route?.substringBeforeLast('/', missingDelimiterValue = "")?.ifEmpty { null }
        fun forRoute(route: String?) = entries.firstOrNull { it.route == route }
    }
}

data class UiActions(
    val setLanguage: (io.github.offlineglass.config.ManagerLanguage) -> Unit,
    val setUiMode: (UiMode) -> Unit,
    val setColorMode: (ColorMode) -> Unit,
    val setDynamicColor: (Boolean) -> Unit,
    val selectGlassmio: () -> Unit,
    val setLiquidGlassEnabled: (Boolean) -> Unit,
    val setFrostedGlassEnabled: (Boolean) -> Unit,

    val setSolidBarEnabled: (Boolean) -> Unit,
    val setOutlineEnabled: (Boolean) -> Unit,
    val setAppEnabled: (String, Boolean) -> Unit,
    val setMiMarketTabEnabled: (String, Boolean) -> Unit,
    val setGlassConfig: (GlassConfig) -> Unit,
    val previewGlassConfig: (GlassConfig) -> Unit,
    val setAppConfig: (String, GlassConfig) -> Unit,
    val setAssistantBackdropBlur: (Int) -> Unit,
    val restoreAssistant: () -> Unit,
    val restoreSidebar: () -> Unit,
    val setAssistantDesktopScale: (Int) -> Unit,
    val setAssistantWidgetTint: (Int) -> Unit,
    val setSidebarGlassBlur: (Float) -> Unit,
    val setSidebarGlassRefractionRange: (Float) -> Unit,
    val setSidebarGlassRefractionStrength: (Float) -> Unit,
    val setHomeDockMargin: (Float) -> Unit,
    val setHomeDockHeight: (Float) -> Unit,
    val setHomeWidgetTransparency: (Float) -> Unit,
    val setHomeGlassHighlight: (Float) -> Unit,
    val setHomeGlassTint: (Float) -> Unit,
    val setHomeGlassBlur: (Float) -> Unit,
    val clearAppConfig: (String) -> Unit,
    val applyChanges: () -> Unit,
)

internal fun entryLabels(targetKey: String, settings: io.github.offlineglass.config.ManagerSettings? = null): List<String> {
    val spec = TargetSpecRegistry.all.firstOrNull { it.key == targetKey }
    // YouTube controls retain semantic bit positions, with unavailable roles omitted.
    if (targetKey == "youtube") return spec?.entryLabels.orEmpty()
    settings?.appEntryLabels?.get(spec?.packageName)?.takeIf { it.isNotEmpty() }?.let { labels ->
        return if (targetKey == "zhihu")
            labels.mapIndexed { index, label -> if (index == 2) "发布" else label }
        else labels
    }
    return when (targetKey) {
    "qq" -> listOf("消息", "联系人", "动态")
    else -> TargetSpecRegistry.all.firstOrNull { it.key == targetKey }?.entryLabels ?: emptyList()
}
}

internal fun GlassConfig.withEntryVisibilityMask(targetKey: String, mask: Int): GlassConfig =
    copy(
        hiddenMask = mask,
        detachedPublish = detachedPublish &&
            !((targetKey == "zhihu" || targetKey == "xianyu" || targetKey == "tiktok" || targetKey == "youtube") &&
                ((hiddenMask or mask) and (1 shl 2)) != 0),
    )

internal data class MiMarketTabToggle(
    val key: String,
    val label: String,
    val summary: String,
)

internal val miMarketTabToggles = listOf(
    MiMarketTabToggle(
        key = "pref_key_short_play",
        label = "短剧",
        summary = "同步应用商店「底栏页面管理」中的短剧开关",
    ),
    MiMarketTabToggle(
        key = "pref_key_mini_game",
        label = "小游戏",
        summary = "同步应用商店「底栏页面管理」中的小游戏开关",
    ),
)

internal val managerMaterialItems = listOf("纯色", "磨砂玻璃", "液态玻璃（glasmio）", "液态玻璃（旧版）")

internal val ManagerSettings.managerMaterialIndex: Int
    get() = when {
        solidBarEnabled -> 0
        liquidGlassEnabled && glass.glassmioEnabled -> 2
        liquidGlassEnabled -> 3
        frostedGlassEnabled -> 1
        else -> -1
    }

internal fun UiActions.selectManagerMaterial(index: Int) {
    when (index) {
        0 -> setSolidBarEnabled(true)
        1 -> setFrostedGlassEnabled(true)
        2 -> selectGlassmio()
        3 -> setLiquidGlassEnabled(true)
    }
}
