package io.github.offlineglass.ui

import androidx.compose.ui.unit.dp

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.offlineglass.config.ManagerSettings
import io.github.offlineglass.targets.TargetSpec
import java.util.concurrent.atomic.AtomicBoolean
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton

@Composable
internal fun HyperOsRestartAction(route: String?, target: TargetSpec?, settings: ManagerSettings) {
    if (!HyperOsApps.isVisible(settings.installedPackages)) return
    val group = route == HyperOsApps.route
    val member = target?.takeIf { route?.startsWith("${HyperOsApps.route}/") == true && it in HyperOsApps.members }
    if (!group && member == null) return

    val context = LocalContext.current
    if (member != null) {
        RestartIcon { restartHyperOsApp(context, member) }
    } else {
        val members = HyperOsApps.members
        val items = remember(members) { members.map(TargetSpec::displayName) }
        ManagerAnchoredPopup(settings, items, onSelect = { restartHyperOsApp(context, members[it]) }) {
            RestartIcon(it)
        }
    }
}

@Composable
private fun RestartIcon(onClick: () -> Unit) {
    val scene = LocalDemoScene.current
    val label = managerText("重启")
    if (scene != null) DemoSurface {
        io.github.neoruaa.glasmio.ui.GlasmioIconButton(onClick = onClick, backdrop = scene, size = 44.dp) {
            Icon(Icons.Filled.Refresh, contentDescription = label)
        }
    } else IconButton(onClick = onClick) {
        Icon(Icons.Filled.Refresh, contentDescription = label)
    }
}

private val securityRestartPending = AtomicBoolean()

private fun restartHyperOsApp(context: Context, target: TargetSpec) {
    when (target.packageName) {
        "com.android.systemui" -> requestSystemUiRestart(context)
        "com.miui.home" -> requestHomeRestart(context)
        "com.miui.personalassistant" -> requestAssistantReload(context)
        "com.miui.securitycenter" -> {
            if (!securityRestartPending.compareAndSet(false, true)) return
            val app = context.applicationContext
            Thread({
                val result = restartWithRoot(app, target.packageName, target.displayName)
                Handler(Looper.getMainLooper()).post {
                    securityRestartPending.set(false)
                    Toast.makeText(app, result, Toast.LENGTH_SHORT).show()
                }
            }, "LiquidTab-SecurityReload").start()
        }
    }
}
