package io.github.offlineglass.hook.adapters.hongguo

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Trace
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import io.github.offlineglass.BuildConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.navigation.EdgeNavigationCollapse
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Give a gesture starting on the visible main navigation to the shared bar. */
internal object HongguoSliderTouch {
    private class Session {
        var host: WeakReference<GlassHostLayout>? = null
        var source: WeakReference<ViewGroup>? = null
        var gestureHost: WeakReference<GlassHostLayout>? = null
        var ownsSequence = false
        val location = IntArray(2)
    }

    private val sessions = WeakHashMap<Window, Session>()
    private val dispatchHooks = mutableMapOf<Class<out Window>, Boolean>()
    private val nativeRowHosts = WeakHashMap<ViewGroup, WeakReference<GlassHostLayout>>()
    private val nativeRowHooks = mutableMapOf<Method, Boolean>()

    private fun install(window: Window): Boolean = dispatchHooks.getOrPut(window.javaClass) {
        runCatching {
            // The Activity's privacy and input policies have run by this point.
            // Route on the live window before its decor reaches the feed.
            val dispatch = window.javaClass.getMethod("superDispatchTouchEvent", MotionEvent::class.java)
            check(dispatch.returnType == Boolean::class.javaPrimitiveType)
            XposedBridge.hookMethod(dispatch, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val current = param.thisObject as? Window ?: return
                    val session = sessions[current] ?: return
                    val event = param.args.firstOrNull() as? MotionEvent ?: return
                    if (!event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) return
                    if (route(session, event)) param.result = true
                }
            })
            true
        }.onFailure { Log.w("HongguoGlass", "Unable to bind bottom slider input", it) }.getOrDefault(false)
    }

    fun bind(host: GlassHostLayout) {
        val activity = findActivity(host.context) ?: return
        val row = host.adapterNavigationSource ?: return
        if (row.rootView !== host.rootView || host.rootView !== activity.window.decorView ||
            !HongguoAdapter.isNativeRow(row)) return
        val window = activity.window
        if (!install(window)) return
        val session = sessions.getOrPut(window) { Session() }
        releaseSource(session)
        session.host = WeakReference(host)
        val source = host.adapterNavigationSource ?: return
        if (!installNativeRowGuard(source)) return
        session.source = WeakReference(source)
        nativeRowHosts[source] = WeakReference(host)
    }

    fun unbind(host: GlassHostLayout) {
        val window = findActivity(host.context)?.window ?: return
        val session = sessions[window] ?: return
        if (session.host?.get() === host) {
            releaseSource(session)
            session.host = null
        }
        // Keep consuming an already owned sequence after a view is replaced.
        if (!session.ownsSequence && session.host == null) sessions.remove(window)
    }

    private fun releaseSource(session: Session) {
        session.source?.get()?.let { source ->
            if (nativeRowHosts[source]?.get() === session.host?.get()) nativeRowHosts.remove(source)
        }
        session.source = null
    }

    private fun installNativeRowGuard(source: ViewGroup): Boolean = runCatching {
        val dispatch = source.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java)
        nativeRowHooks.getOrPut(dispatch) {
            runCatching {
                XposedBridge.hookMethod(dispatch, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val row = param.thisObject as? ViewGroup ?: return
                        val host = nativeRowHosts[row]?.get() ?: return
                        // The transparent row keeps native programmatic clicks.
                        // Ignore physical touches so a gap can pass through to content.
                        if (host.adapterNavigationSource === row && canReceive(host)) param.result = false
                    }
                })
                true
            }.onFailure { Log.w("HongguoGlass", "Unable to suppress native row touch", it) }.getOrDefault(false)
        }
    }.getOrDefault(false)

    private fun route(session: Session, event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (session.ownsSequence) {
                session.gestureHost?.get()?.takeIf { it.isAttachedToWindow }?.let {
                    deliver(session, it, event, cancel = true)
                }
                finish(session)
            }
            val binding = session.host ?: return false
            val host = binding.get()?.takeIf(::canReceive) ?: return false
            host.getLocationInWindow(session.location)
            val x = event.x - session.location[0]
            val y = event.y - session.location[1]
            val onSlider = host.isNavigationSlotInsideIndicator(x, y)
            val layout = host.animatedNavigationLayout()
            val onMainBar = if (layout == null) {
                x >= 0f && x < host.width && y >= 0f && y < host.height
            } else {
                EdgeNavigationCollapse.containsMain(layout, host.height, x, y)
            }
            if ((!onSlider && !onMainBar) || !deliver(session, host, event)) return false
            session.ownsSequence = true
            session.gestureHost = binding
            if (BuildConfig.DEBUG && Trace.isEnabled()) {
                Trace.beginSection(if (onSlider) "LiquidTab.HongguoSliderDown" else "LiquidTab.HongguoTabTapDown")
                Trace.endSection()
            }
            return true
        }
        if (!session.ownsSequence) return false
        val host = session.gestureHost?.get()
        if (host != null) {
            if (host === session.host?.get() && canReceive(host)) {
                deliver(session, host, event)
            } else {
                if (host.isAttachedToWindow) deliver(session, host, event, cancel = true)
                session.gestureHost = null
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            finish(session)
        }
        return true
    }

    private fun canReceive(host: GlassHostLayout): Boolean =
        host.config.enabled && host.barVisibilityTarget && host.isAttachedToWindow &&
            host.isShown && host.isEnabled && host.windowVisibility == View.VISIBLE &&
            host.alpha > .01f && host.hasWindowFocus() && host.adapterNavigationSource?.isShown == true

    private fun deliver(session: Session, host: GlassHostLayout, event: MotionEvent, cancel: Boolean = false): Boolean {
        host.getLocationInWindow(session.location)
        val local = MotionEvent.obtain(event)
        return try {
            local.offsetLocation(-session.location[0].toFloat(), -session.location[1].toFloat())
            if (cancel) local.action = MotionEvent.ACTION_CANCEL
            host.dispatchTouchEvent(local)
        } finally {
            local.recycle()
        }
    }

    private fun finish(session: Session) {
        session.ownsSequence = false
        session.gestureHost = null
    }

    private fun findActivity(context: Context): Activity? {
        var current = context
        repeat(8) {
            val candidate = current
            if (candidate is Activity) return candidate
            current = (candidate as? ContextWrapper)?.baseContext ?: return null
        }
        return null
    }
}
