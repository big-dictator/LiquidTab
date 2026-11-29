package io.github.offlineglass.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import io.github.offlineglass.hook.adapters.mi_home.HomeNativeSettings
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val XIAOMI_HOME = "com.miui.home"
private val homeReloadPending = AtomicBoolean()

internal fun requestHomeRestart(context: Context) {
    if (!homeReloadPending.compareAndSet(false, true)) return
    val app = context.applicationContext
    val home = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_HOME)
        .setPackage(XIAOMI_HOME)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    Thread({
        val launcher = runCatching {
            app.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        }.getOrNull()
        val launcherUid = launcher?.applicationInfo?.takeIf {
            launcher.packageName == XIAOMI_HOME &&
                it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        }?.uid
        val error = when {
            launcherUid == null -> "未找到小米桌面"
            runCatching { HomeNativeSettings.reloadLauncher() }.getOrDefault(false) -> null
            restartHomeWithRoot(launcherUid / 100000) -> null
            else -> "桌面重载失败，请检查模块作用域或 Root 授权"
        }
        Handler(Looper.getMainLooper()).post {
            homeReloadPending.set(false)
            val message = error ?: runCatching { app.startActivity(home) }
                .exceptionOrNull()?.let { "桌面进程已重载，请返回桌面" }
            if (message != null) Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
        }
    }, "LiquidTab-HomeReload").start()
}

private fun restartHomeWithRoot(user: Int): Boolean = runCatching {
    val process = ProcessBuilder("su", "-c", "[ \"\$(id -u)\" = 0 ] && am force-stop --user $user $XIAOMI_HOME")
        .redirectErrorStream(true)
        .redirectOutput(File("/dev/null"))
        .start()
    try {
        process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0
    } finally {
        process.destroy()
    }
}.getOrDefault(false)
