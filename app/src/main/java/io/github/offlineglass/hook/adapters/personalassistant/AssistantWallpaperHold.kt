package io.github.offlineglass.hook.adapters.personalassistant

import android.app.WallpaperManager
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import android.view.View

/** Hold the wallpaper animator independently of the launcher's scene dispatcher.
 * HyperOS validates the caller's own window, stops the current wallpaper spring and
 * re-enables animation after one second even if the client dies. No setting is written.
 */
internal object AssistantWallpaperHold {
    private data class Lease(val token: Long, val window: IBinder, val manager: WallpaperManager, val until: Long)
    private var lease: Lease? = null

    @Synchronized
    fun begin(host: View, token: Long) {
        if (!host.isAttachedToWindow || !AssistantGlass.inOverlay(host)) return
        val window = host.windowToken ?: return
        val manager = host.context.applicationContext.getSystemService(WallpaperManager::class.java) ?: return
        val next = Lease(token, window, manager, SystemClock.uptimeMillis() + 1_000L)
        if (send(next, false)) lease = next
    }

    @Synchronized
    fun cover(host: View) {
        if (!host.isAttachedToWindow || !AssistantGlass.inOverlay(host)) return
        if (lease?.let { SystemClock.uptimeMillis() < it.until } == true) return
        val window = host.windowToken ?: return
        val manager = host.context.applicationContext.getSystemService(WallpaperManager::class.java) ?: return
        send(Lease(0, window, manager, SystemClock.uptimeMillis() + 1_000), false)
    }

    @Synchronized
    fun release(token: Long) {
        val current = lease?.takeIf { it.token == token } ?: return
        lease = null
        if (SystemClock.uptimeMillis() < current.until) send(current, true)
    }

    private fun send(current: Lease, enable: Boolean): Boolean = try {
        Trace.beginSection("LiquidTab widget wallpaper startup hold")
        current.manager.sendWallpaperCommand(current.window, "miui.wallpaper.animation", 0, 0, 0, Bundle(2).apply {
            putString("action", "enableAnim")
            putBoolean("enable", enable)
        })
        true
    } catch (failure: RuntimeException) {
        Log.w("LiquidTabAssistant", "Widget wallpaper startup hold unavailable", failure)
        false
    } finally {
        Trace.endSection()
    }
}
