package io.github.offlineglass.hook.adapters.systemui

import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.os.Looper
import android.os.MessageQueue
import android.os.PowerManager
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.SoftReference
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Only prepare the detached XML tree. MediaPanelDelegate still binds and attaches
 * it in initView, so lifecycle observers, discovery and animations start on demand. */
internal object SystemUiMediaPanelWarmup {
    private val pending = WeakHashMap<ClassLoader, Plan>()

    fun schedule(loader: ClassLoader, panel: View, handles: MutableList<XC_MethodHook.Unhook>) {
        if (pending.containsKey(loader) || SystemUiGlass.config?.enabled != true ||
            !Looper.getMainLooper().isCurrentThread) return
        runCatching {
            val context = panel.context
            if (context.getSystemService(ActivityManager::class.java)?.isLowRamDevice != false) return
            val plan = Plan(loader)
            plan.install(handles)
            pending[loader] = plan
            Looper.myQueue().addIdleHandler(plan)
        }.onFailure { SystemUiGlass.diagnostic("media preparation: ${it.message}") }
    }

    fun forget(loader: ClassLoader) { pending.remove(loader)?.cancel() }

    private class Plan(loader: ClassLoader) : MessageQueue.IdleHandler {
        private val type = loader.loadClass("com.android.systemui.MiPlayController")
        private val controller = type.getField("INSTANCE").get(null)
        private val context = type.getMethod("getContext").also { require(Context::class.java.isAssignableFrom(it.returnType)) }
        private val common = loader.loadClass("miui.systemui.util.CommonUtils")
        private val vertical = SystemUiMemberContract.unique(common, "getForceVertical", Boolean::class.javaPrimitiveType)
        private val wide = SystemUiMemberContract.unique(loader.loadClass("miui.systemui.util.DeviceUtils"),
            "isWideFoldDevice", Boolean::class.javaPrimitiveType)
        private val normal = SystemUiMemberContract.unique(type, "createMiPlayDetailView", View::class.java)
        private val land = SystemUiMemberContract.unique(type, "createMiPlayDetailViewSupportLand", View::class.java)
        private var factory: Method? = null
        private var configuration: Configuration? = null
        private var origin: WeakReference<Context>? = null
        private var prepared: SoftReference<View>? = null
        private var inflating = false
        private var done = false

        fun install(handles: MutableList<XC_MethodHook.Unhook>) {
            for (method in listOf(normal, land)) {
                handles += XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (done || inflating || p.thisObject !== controller || !Looper.getMainLooper().isCurrentThread) return
                        val view = prepared?.get()
                        val matches = factory == method && view != null && view.parent == null &&
                            !view.isAttachedToWindow && SystemUiGlass.config?.enabled == true &&
                            runCatching {
                                val current = context.invoke(controller) as Context
                                origin?.get() === current && configuration == current.resources.configuration
                            }.getOrDefault(false)
                        cancel()
                        if (matches) {
                            p.result = view
                            SystemUiGlass.diagnostic("media detail reused idle layout")
                        }
                    }
                })
            }
        }

        override fun queueIdle(): Boolean {
            if (done || SystemUiGlass.config?.enabled != true) return false
            runCatching {
                val ctx = context.invoke(controller) as Context
                val power = ctx.getSystemService(PowerManager::class.java) ?: return false
                if (!power.isInteractive || power.isPowerSaveMode) return false
                val method = if (vertical.invoke(common.getField("INSTANCE").get(null)) == true ||
                    wide.invoke(null) == true) normal else land
                inflating = true
                val view = try { method.invoke(controller) as View } finally { inflating = false }
                if (!done && view.parent == null && !view.isAttachedToWindow) {
                    configuration = Configuration(ctx.resources.configuration)
                    origin = WeakReference(ctx)
                    factory = method
                    prepared = SoftReference(view)
                }
            }.onFailure { SystemUiGlass.diagnostic("media idle inflation skipped: ${it.javaClass.simpleName}") }
            return false
        }

        fun cancel() {
            done = true
            prepared?.clear()
            origin = null
            configuration = null
            if (Looper.getMainLooper().isCurrentThread) Looper.myQueue().removeIdleHandler(this)
        }
    }
}
