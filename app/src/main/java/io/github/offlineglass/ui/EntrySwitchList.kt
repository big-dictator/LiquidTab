package io.github.offlineglass.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioReorderableGroup
import io.github.offlineglass.config.*
import io.github.offlineglass.targets.TargetSpec

private fun TargetSpec.switchIds(labels: List<String>) =
    labels.indices.filter { labels[it].isNotBlank() && it !in automaticEntryIndices }

@Composable
internal fun EntrySwitchList(target: TargetSpec, labels: List<String>, config: GlassConfig, actions: UiActions) {
    val ids = target.switchIds(labels)
    val order = remember(ids, config.entryOrder) { orderedEntries(ids, config.entryOrder) }
    val count = ids.count { config.hiddenMask and (1 shl it) == 0 }
    val latest by rememberUpdatedState(config)
    val list: @Composable () -> Unit = {
        GlasmioReorderableGroup(
            items = order,
            onReorder = { next ->
                actions.setAppConfig(target.packageName, latest.copy(entryOrder =
                    if (next == ids) "" else next.joinToString(",")))
            },
            dragHandleContentDescription = managerText("拖动排序"),
            moveUpLabel = managerText("上移"), moveDownLabel = managerText("下移"),
        ) { index ->
            key(index) {
                val bit = 1 shl index
                val checked = config.hiddenMask and bit == 0
                val enabled = !checked || count > 1
                val change: (Boolean) -> Unit = { show ->
                    val mask = if (show) latest.hiddenMask and bit.inv() else latest.hiddenMask or bit
                    actions.setAppConfig(target.packageName, latest.withEntryVisibilityMask(target.key, mask))
                }
                Text(managerText(labels[index]), style = IosTypography.body, color = LocalGlassColors.current.content,
                    modifier = Modifier.weight(1f).fillMaxHeight().clickable(enabled = enabled) { change(!checked) }
                        .wrapContentHeight(), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                ManagerFeedbackMaterialSwitch(checked, change, enabled)
            }
        }
    }
    if (LocalDemoScene.current != null) DemoSurface(list)
    else GlasmioTheme(isDark = LocalIosDark.current) { list() }
}

@Composable
internal fun DefaultOrderButton(target: TargetSpec, settings: ManagerSettings, actions: UiActions) {
    if (target.key in setOf("spotify", "meituan_main")) return
    val config = settings.appConfigs[target.packageName] ?: settings.glass
    if (config.entryOrder.isEmpty()) return
    val ids = target.switchIds(entryLabels(target.key, settings))
    if (orderedEntries(ids, config.entryOrder) == ids) return
    val reset = { actions.setAppConfig(target.packageName, config.copy(entryOrder = "")) }
    val label = managerText("默认顺序")
    val content: @Composable RowScope.() -> Unit = {
        Icon(Icons.Filled.Restore, null, Modifier.size(20.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 14.sp, maxLines = 1)
    }
    val scene = LocalDemoScene.current
    if (scene != null) DemoSurface { GlasmioButton(onClick = reset, backdrop = scene, content = content) }
    else Row(Modifier.height(48.dp).clickable(onClick = reset), verticalAlignment = Alignment.CenterVertically, content = content)
}
