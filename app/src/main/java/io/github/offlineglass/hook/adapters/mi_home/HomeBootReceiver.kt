package io.github.offlineglass.hook.adapters.mi_home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reattach after unlock or module update without rebooting or restarting the launcher. */
class HomeBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED && intent.action != Intent.ACTION_USER_UNLOCKED) return
        val pending = goAsync()
        HomeRootController.synchronize(context) { pending.finish() }
    }
}
