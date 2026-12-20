/* Copyright 2025 Kyant
 * Licensed under the Apache License, Version 2.0.
 * Root probing by LiquidTab. Dialog presentation uses Glasmio.
 */
package io.github.offlineglass.ui


import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/** Only probes identity; never changes USB, root configuration or services. */
private suspend fun rootStatus(): String? = withContext(Dispatchers.IO) {
    var process: Process? = null
    try {
        process = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            "尚未确认 Root 授权。请在 Root 管理器中允许 LiquidTab，然后重新检测。"
        } else {
            val output = process.inputStream.bufferedReader().use { it.readText() }
            if (process.exitValue() == 0 && Regex("\\buid=0\\b").containsMatchIn(output)) null
            else "LiquidTab 尚未获得 Root 权限。请在 KernelSU、Magisk 等 Root 管理器中允许本模块，然后重新检测。"
        }
    } catch (_: Exception) {
        "未能获得 Root 权限。请确认设备已 Root，并在 Root 管理器中允许 LiquidTab；普通设备无法仅通过授权启用 Root。"
    } finally {
        process?.destroy()
    }
}

internal data class ManagerConfirmation(val title: String, val body: String, val confirm: () -> Unit)
internal val LocalManagerConfirmation = androidx.compose.runtime.staticCompositionLocalOf<(ManagerConfirmation) -> Unit> { {} }
internal val LocalManagerControlPrimary = androidx.compose.runtime.staticCompositionLocalOf<Color?> { null }

@Composable
internal fun rememberRootPermissionNotice(): ManagerAlert? {
    var attempt by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var active by remember { mutableStateOf(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    var denied by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            val resumed = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            if (resumed && !active) denied = false
            active = resumed
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(attempt, active) {
        if (!active) return@LaunchedEffect
        do {
            checking = true
            val result = rootStatus()
            checking = false
            if (result == null) {
                denied = false
                message = null
            } else if (!denied || attempt > 0 && message != null) {
                message = result
                denied = true
            }
            delay(5000)
        } while (active)
    }
    val body = message ?: return null
    return ManagerAlert("请授予 Root 权限", body, onDismiss = { message = null }, onConfirm = { attempt++ },
        cancelLabel = "稍后", confirmLabel = if (checking) "检测中…" else "重新检测",
        confirmEnabled = !checking, accessibilityTitle = "Root 授权提醒")
}

internal class ManagerAlert(
    val title: String,
    val body: String,
    val onDismiss: () -> Unit,
    val onConfirm: () -> Unit,
    val cancelLabel: String = "取消",
    val confirmLabel: String = "确认",
    val confirmEnabled: Boolean = true,
    val accessibilityTitle: String = title,
)

/** Let Glasmio own the window, back/outside dismissal and both transitions.
 * Keep the outgoing text stable while the dialog finishes its exit. */
@Composable
internal fun ManagerGlassDialog(backdrop: Backdrop, request: ManagerAlert?, onMounted: (Boolean) -> Unit) {
    val previous = remember { arrayOfNulls<ManagerAlert>(1) }
    val alert = request ?: previous[0] ?: return
    if (request != null) SideEffect { previous[0] = request }
    val mounted by rememberUpdatedState(onMounted)
    val accessibility = managerText(alert.accessibilityTitle)
    GlasmioTheme(isDark = LocalIosDark.current) {
        GlasmioAlertDialog(
            visible = request != null,
            onDismissRequest = alert.onDismiss,
            title = managerText(alert.title),
            message = managerText(alert.body),
            modifier = Modifier.semantics { paneTitle = accessibility },
            backdrop = backdrop,
            buttons = listOf(
                GlasmioAlertButtonSpec(managerText(alert.cancelLabel), alert.onDismiss, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec(managerText(alert.confirmLabel), alert.onConfirm, enabled = alert.confirmEnabled),
            ),
        ) {
            DisposableEffect(Unit) {
                mounted(true)
                onDispose {
                    previous[0] = null
                    mounted(false)
                }
            }
        }
    }
}
