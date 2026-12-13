package io.github.offlineglass.hook.adapters.systemui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XposedBridge

/** Routes the manager's SystemUI snapshot to its independent consumers. */
internal object SystemUiConfig {
    const val ACTION_RESTART = "io.github.offlineglass.action.RESTART_SYSTEM_UI"
    private const val PACKAGE = "com.android.systemui"
    @Volatile var islandEnabled = false
        private set
    private var islandAudio = false
    private var connected = false

    fun connect(context: Context) {
        if (connected) return
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != ACTION_RESTART || !isOrderedBroadcast) return
                resultCode = android.app.Activity.RESULT_OK
                Handler(Looper.getMainLooper()).postDelayed({
                    android.os.Process.killProcess(android.os.Process.myPid())
                }, 250)
            }
        }, IntentFilter(ACTION_RESTART), ConfigContract.CONFIG_SYNC_PERMISSION,
            Handler(Looper.getMainLooper()), Context.RECEIVER_EXPORTED)
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val extras = intent.extras ?: return
                if (extras.getString(ConfigContract.KEY_PACKAGE) != PACKAGE ||
                    !extras.containsKey(ConfigContract.KEY_REVISION)) return
                HookConfigReader.acceptPushedConfig(PACKAGE, GlassConfig.fromBundle(extras),
                    revision = extras.getLong(ConfigContract.KEY_REVISION))
                apply(HookConfigReader.startupSnapshot(PACKAGE))
            }
        }, IntentFilter(ConfigContract.ACTION_CONFIG_RESPONSE), ConfigContract.CONFIG_SYNC_PERMISSION,
            Handler(Looper.getMainLooper()), Context.RECEIVER_EXPORTED)
        connected = true
        SystemUiControlArrangement.connect(context)
        runCatching { apply(HookConfigReader.readStartupConfig(context, PACKAGE)) }
            .onFailure { XposedBridge.log("LiquidTab SystemUI startup config failed: $it") }
        HookConfigReader.requestConfigSync(context, PACKAGE, ::apply)
        SystemUiControlOrder.connect(context)
    }

    private fun apply(value: GlassConfig?) {
        val config = value?.normalized()
        val island = config?.let { it.enabled && it.systemUiIslandEnabled } == true
        if (islandEnabled != island) {
            islandEnabled = island
            android.util.Log.i("LiquidTab-SystemUI", "island enabled=$island")
        }
        val audio = islandEnabled && config?.systemUiIslandAudio == true
        SystemUiGlass.applyConfig(config)
        SystemUiControlArrangement.configure(config?.takeIf { it.enabled }?.systemUiControlArrangement.orEmpty())
        SystemUiFusionLayout.configurePreview(config?.takeIf { it.enabled }?.systemUiFusionPreviewCount ?: 0)
        SystemUiIslandShape.configure(
            continuous = islandEnabled && config?.systemUiIslandContinuousCorners == true,
            alwaysStroke = islandEnabled && config?.systemUiIslandAlwaysStroke == true,
        )
        if (audio != islandAudio) {
            islandAudio = audio
            runCatching { SystemUiIslandAudio.configure(audio) }
                .onFailure { XposedBridge.log("LiquidTab island audio configuration failed: $it") }
        }
        SystemUiGestureHint.configure(config?.let { it.enabled && it.gestureHint } == true,
            hideInApp = config?.gestureHintAutoHide == true, follow = config?.gestureHintFollowWindow != false)
    }
}
