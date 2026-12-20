package io.github.offlineglass.hook.adapters.netease

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import io.github.offlineglass.config.ConfigContract
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

internal object NeteaseTabsSync {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var row = WeakReference<ViewGroup>(null)
    private var configMask = -1
    private var observed = -1
    private var writer: NeteaseSettingsIndex? = null
    private var busy = false
    private var dirty = false
    private var refresh = 0
    private var submitted = -1
    private var retries = 0
    private val reconcileTask = Runnable { reconcile() }

    fun onConfig(mask: Int) {
        main.post {
            if (configMask != mask) {
                configMask = mask
                schedule()
            }
        }
    }
    fun bind(tabs: NeteaseTabs) {
        row = WeakReference(tabs.source)
        observed = tabs.hidden
        retries = 0
        schedule()
    }
    fun resume() {
        // Retry a missed server-list refresh on return without resubmitting the edit.
        if (submitted >= 0 && observed != submitted) refresh = (observed xor submitted) and 6
        schedule()
    }
    private fun schedule() {
        main.removeCallbacks(reconcileTask)
        main.postDelayed(reconcileTask, 200)
    }

    private fun reconcile() {
        if (busy) { dirty = true; return }
        val source = row.get()?.takeIf { it.isAttachedToWindow && it.hasWindowFocus() } ?: return
        val tabs = NeteaseTabs.read(source) ?: return
        val actual = tabs.hidden
        if (actual != observed) return
        val app = source.context.applicationContext
        val lastSubmitted = submitted
        busy = true
        worker.execute {
            val result = runCatching {
                fun request() = requireNotNull(app.contentResolver.call(ConfigContract.URI,
                    ConfigContract.METHOD_NETEASE_TABS, NETEASE_PACKAGE, Bundle().apply {
                        putInt(ConfigContract.KEY_HIDDEN_MASK, actual)
                    })).also { require(it.containsKey("pending")) }
                var reply = request()
                if (reply.getInt("pending") == 0) return@runCatching 0
                if (reply.getInt(ConfigContract.KEY_HIDDEN_MASK) == lastSubmitted) return@runCatching -1
                val binding = writer ?: NeteaseSettingsIndex.resolve(app.applicationInfo.sourceDir).also { writer = it }
                reply = request()
                val pending = reply.getInt("pending")
                if (pending != 0) check(binding.save(app.classLoader, pending,
                    reply.getInt(ConfigContract.KEY_HIDDEN_MASK))) { "Native tab save rejected" }
                if (pending == 0) 0 else pending or (reply.getInt(ConfigContract.KEY_HIDDEN_MASK) shl 8)
            }
            main.post {
                busy = false
                result.onFailure {
                    android.util.Log.w("NeteaseTabs", "Cannot synchronize native tabs", it)
                    if (retries++ == 0) main.postDelayed(reconcileTask, 3000)
                }
                val saved = result.getOrDefault(-1)
                if (saved == 0) {
                    submitted = -1
                    refresh = 0
                }
                if (saved > 0) {
                    submitted = saved ushr 8
                    refresh = saved and 6
                }
                val active = row.get()
                if (refresh != 0 && active?.isAttachedToWindow == true && active.hasWindowFocus()) {
                    if (rebuild(app, refresh)) refresh = 0
                }
                if (dirty) { dirty = false; schedule() }
            }
        }
    }

    private fun rebuild(app: Context, changed: Int): Boolean = runCatching {
        // The native controller fetches the new server list before rebuilding the pager.
        val manager = app.classLoader.loadClass("androidx.localbroadcastmanager.content.LocalBroadcastManager")
        val bus = manager.getMethod("getInstance", Context::class.java).invoke(null, app)
        val intent = Intent("com.netease.cloudmusic.action.REBUILD_FRAMEWORK")
            .putExtra("needFetch", true)
            .putExtra("source", if (changed and 2 != 0) "searchTabVisibleChange" else "NoteTabVisibleChange")
        check(manager.getMethod("sendBroadcast", Intent::class.java).invoke(bus, intent) == true)
        true
    }.onFailure { android.util.Log.w("NeteaseTabs", "Navigation refresh unavailable", it) }.getOrDefault(false)
}
