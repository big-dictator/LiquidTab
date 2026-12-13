package io.github.offlineglass.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import io.github.offlineglass.hook.adapters.personalassistant.AssistantGlass
import io.github.offlineglass.hook.adapters.personalassistant.AssistantReload
import io.github.offlineglass.hook.adapters.systemui.FusionProcessReload
import io.github.offlineglass.hook.adapters.systemui.SystemUiConfig
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val SYSTEM_UI = "com.android.systemui"
private val systemUiRestartPending = AtomicBoolean()
private val assistantReloadPending = AtomicBoolean()

private data class ReloadTarget(
    val packageName: String,
    val action: String,
    val label: String,
    val processName: String = packageName,
) {
    val fusion get() = action == FusionProcessReload.ACTION
}

internal fun requestSystemUiRestart(context: Context) = requestProcessReload(
    context,
    listOf(
        ReloadTarget(FusionProcessReload.MI_HOME, FusionProcessReload.ACTION, "米家"),
        ReloadTarget(FusionProcessReload.MI_LINK, FusionProcessReload.ACTION, "小米互联服务", FusionProcessReload.MI_LINK_UI),
        ReloadTarget(SYSTEM_UI, SystemUiConfig.ACTION_RESTART, "系统界面"),
    ),
    systemUiRestartPending,
)

internal fun requestAssistantReload(context: Context) = requestProcessReload(
    context, listOf(ReloadTarget(AssistantGlass.PACKAGE, AssistantReload.ACTION, "智能助理")), assistantReloadPending,
)

private fun requestProcessReload(
    context: Context, targets: List<ReloadTarget>, pending: AtomicBoolean,
) {
    if (!pending.compareAndSet(false, true)) return
    val app = context.applicationContext
    val main = Handler(Looper.getMainLooper())
    val failures = mutableListOf<String>()
    val requested = mutableListOf<String>()

    fun reload(index: Int) {
        val target = targets.getOrNull(index)
        if (target == null) {
            pending.set(false)
            val message = if (failures.isEmpty()) "已请求重载${requested.joinToString("、")}" else
                failures.joinToString("，", prefix = if (requested.isEmpty()) "" else
                    "已请求重载${requested.joinToString("、")}。")
            Toast.makeText(app, message, if (failures.isEmpty()) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
            return
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (resultCode == Activity.RESULT_OK) {
                    requested += target.label
                    // The signed receiver acknowledges before exiting its own process.
                    if (target.fusion) main.postDelayed({ reload(index + 1) }, FusionProcessReload.EXIT_DELAY_MS + 100L)
                    else reload(index + 1)
                    return
                }
                Thread({
                    val result = restartTargetWithRoot(app, target)
                    main.post {
                        when (result) {
                            null -> Unit // This optional card host is absent or already stopped.
                            "已请求重载${target.label}" -> requested += target.label
                            else -> failures += result
                        }
                        reload(index + 1)
                    }
                }, "LiquidTab-ProcessReload").start()
            }
        }
        runCatching {
            app.sendOrderedBroadcast(Intent(target.action).setPackage(target.packageName),
                null, receiver, main, Activity.RESULT_CANCELED, null, null)
        }.onFailure {
            failures += "无法向${target.label}发送重载请求"
            reload(index + 1)
        }
    }
    reload(0)
}

internal fun restartWithRoot(context: Context, packageName: String, label: String): String =
    restartTargetWithRoot(context, ReloadTarget(packageName, "", label)) ?: "无法确认${label}应用"

private fun restartTargetWithRoot(context: Context, target: ReloadTarget): String? {
    val (packageName, _, label, processName) = target
    val info = runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
    if (target.fusion && info == null) return null
    if (info == null || (!target.fusion && info.flags and ApplicationInfo.FLAG_SYSTEM == 0)) {
        return "无法确认${label}应用"
    }
    val script = """
        [ "${'$'}(id -u)" = 0 ] || exit 21
        set -- ${'$'}(ps -A -o UID,PID,NAME | awk '${'$'}1 == ${info.uid} && ${'$'}3 == "$processName" { print ${'$'}2 }')
        [ "${'$'}#" != 0 ] || exit 24
        [ "${'$'}#" = 1 ] || exit 22
        case "${'$'}1" in ''|*[!0-9]*) exit 22 ;; esac
        [ "${'$'}1" -gt 1 ] || exit 22
        [ "${'$'}(tr '\000' '\n' < "/proc/${'$'}1/cmdline" | head -n 1)" = "$processName" ] || exit 22
        kill -TERM "${'$'}1" || exit 23
    """.trimIndent()
    return runCatching {
        val process = ProcessBuilder("su", "-c", script).redirectErrorStream(true).start()
        try {
            if (!process.waitFor(30, TimeUnit.SECONDS)) return "等待 Root 授权超时，请重试"
            when (process.exitValue()) {
                0 -> "已请求重载$label"
                22 -> "未找到可安全重启的${label}进程"
                24 -> if (target.fusion) null else "未找到可安全重启的${label}进程"
                23 -> "${label}重启请求失败"
                else -> "请在 Root 管理器中允许 LiquidTab 使用 Root 后重试"
            }
        } finally {
            process.destroy()
        }
    }.getOrElse { "${label}未响应，LiquidTab 无法启动 Root 命令" }
}
