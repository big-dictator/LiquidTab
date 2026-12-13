package io.github.offlineglass.hook.adapters.personalassistant

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.hook.compat.XposedBridge

internal object AssistantReload {
    const val ACTION = "io.github.offlineglass.action.RELOAD_ASSISTANT"
    const val EXPECTED_APK = "expected_module_apk"

    fun register(context: Context) {
        val packageName = AssistantGlass.PACKAGE
        if (context.packageName != packageName || Application.getProcessName() != packageName) return

        val handler = Handler(Looper.getMainLooper())
        // Capture the module actually loaded by this process, not PackageManager's
        // current APK path after a replacement. Debug updates can share a versionCode.
        val loadedApk = runCatching { XposedBridge.framework().moduleApplicationInfo.sourceDir }.getOrNull()
        var exiting = false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == AssistantDesktopReturn.DESKTOP_READY && intent.`package` == packageName) {
                    AssistantDesktopReturn.desktopRegistered()
                    return
                }
                if (intent.action != ACTION || intent.`package` != packageName || !isOrderedBroadcast) return
                resultCode = Activity.RESULT_OK
                if (loadedApk != null && loadedApk == intent.getStringExtra(EXPECTED_APK)) return
                if (exiting) return
                exiting = true
                // Reply to the manager before exiting. The launcher owns the overlay service binding.
                handler.postDelayed({ Process.killProcess(Process.myPid()) }, 250L)
            }
        }
        runCatching {
            context.registerReceiver(receiver, IntentFilter(ACTION).apply { addAction(AssistantDesktopReturn.DESKTOP_READY) }, ConfigContract.CONFIG_SYNC_PERMISSION,
                handler, Context.RECEIVER_EXPORTED)
        }.onFailure { Log.w("LiquidTabAssistant", "Reload receiver unavailable", it) }
    }
}
