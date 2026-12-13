package io.github.offlineglass.hook.adapters.systemui

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.Process
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge

internal object FusionProcessReload {
    const val ACTION = "io.github.offlineglass.action.RELOAD_FUSION_CARD_HOST"
    const val MI_HOME = "com.xiaomi.smarthome"
    const val MI_LINK = "com.milink.service"
    const val MI_LINK_UI = "$MI_LINK:ui"
    const val EXIT_DELAY_MS = 250L

    fun install(packageName: String, processName: String) {
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        XposedBridge.hookMethod(attach, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val app = p.thisObject as Application
                if (p.hasThrowable() || app.packageName != packageName ||
                    Application.getProcessName() != processName) return
                val handler = Handler(Looper.getMainLooper())
                var exiting = false
                runCatching {
                    app.registerReceiver(object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            if (intent.action != ACTION || intent.`package` != packageName || !isOrderedBroadcast) return
                            resultCode = Activity.RESULT_OK
                            if (exiting) return
                            exiting = true
                            handler.postDelayed({ Process.killProcess(Process.myPid()) }, EXIT_DELAY_MS)
                        }
                    }, IntentFilter(ACTION), ConfigContract.CONFIG_SYNC_PERMISSION, handler, Context.RECEIVER_EXPORTED)
                }.onFailure { XposedBridge.log("LiquidTab fusion reload receiver unavailable: $it") }
            }
        })
    }
}
