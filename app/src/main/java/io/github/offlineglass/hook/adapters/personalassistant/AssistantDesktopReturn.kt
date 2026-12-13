package io.github.offlineglass.hook.adapters.personalassistant

import android.content.Context
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import io.github.offlineglass.config.ConfigContract
import java.util.concurrent.atomic.AtomicBoolean

internal object AssistantDesktopReturn {
    const val METHOD = "assistant_widget_desktop_return"
    const val DESKTOP_READY = "io.github.offlineglass.action.ASSISTANT_DESKTOP_READY"
    private const val DESCRIPTOR = "io.github.offlineglass.home.SettingsCallback"
    @Volatile private var peer: IBinder? = null
    @Volatile private var nextAttempt = 0L
    private val connecting = AtomicBoolean()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var application: Context? = null
    private var activeToken = 0L
    private var expires = 0L
    private var warmUntil = 0L
    private var focusedFeed: IBinder? = null
    private val reconnect = Runnable { application?.let(::connect) }

    // Resolve the desktop process outside the click and window-manager callbacks.
    @Synchronized
    fun prepare(context: Context) {
        val app = context.applicationContext ?: context
        application = app
        if (peer?.isBinderAlive == true) return
        warmUntil = SystemClock.uptimeMillis() + 5_000L
        connect(app)
    }

    @Synchronized
    fun desktopRegistered() {
        val app = application ?: return
        // A registration comes from a new launcher Binder. A cached proxy can
        // still report alive until its asynchronous death notification arrives.
        peer = null
        nextAttempt = 0
        warmUntil = SystemClock.uptimeMillis() + 5_000L
        connect(app)
    }

    @Synchronized
    private fun connect(app: Context) {
        if (peer?.isBinderAlive == true || connecting.get()) return
        if (SystemClock.uptimeMillis() < nextAttempt) { retry(); return }
        connecting.set(true)
        Thread({
            val target = runCatching {
                app.contentResolver.call(ConfigContract.URI, METHOD, null, null)
                    ?.getBinder("desktop")?.takeIf { exchange(it, 0, 0L) }
            }.getOrNull()
            synchronized(this) {
                val now = SystemClock.uptimeMillis()
                peer = target?.takeIf { expires <= now || exchange(it, 1, activeToken) }
                focusedFeed?.let { window -> peer?.let { exchange(it, 3, 0, window) } }
                nextAttempt = if (peer == null) now + 350L else 0L
                connecting.set(false)
                if (peer == null && nextAttempt < maxOf(expires, warmUntil)) retry()
            }
        }, "LiquidTab-AssistantReturn").start()
    }

    private fun retry() {
        main.removeCallbacks(reconnect)
        main.postAtTime(reconnect, nextAttempt)
    }

    @Synchronized
    fun update(token: Long, begin: Boolean, durationMs: Long = 0L): Boolean {
        if (begin) {
            if (token <= activeToken) return false
            activeToken = token
            expires = SystemClock.uptimeMillis() + durationMs
        } else {
            if (token != activeToken || expires == 0L) return false
            expires = 0L
            if (SystemClock.uptimeMillis() >= warmUntil) main.removeCallbacks(reconnect)
        }
        val target = peer
        if (target != null && exchange(target, if (begin) 1 else 2, token)) return true
        peer = null
        if (begin && !connecting.get()) retry()
        return false
    }

    @Synchronized
    fun feedFocus(window: IBinder?, covered: Boolean) {
        focusedFeed = window
        val target = peer
        if (target != null && exchange(target, 3, if (covered) 1 else 0, window)) return
        peer = null
        if (window != null) application?.let(::prepare)
    }

    private fun exchange(target: IBinder, action: Int, token: Long, window: IBinder? = null): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeInt(action)
            data.writeLong(token)
            if (action == 3) data.writeStrongBinder(window)
            target.transact(IBinder.FIRST_CALL_TRANSACTION + 2, data, reply, 0) &&
                reply.dataAvail() == Int.SIZE_BYTES && reply.readInt() == 1
        } catch (_: android.os.RemoteException) {
            false
        } catch (_: SecurityException) {
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }
}
