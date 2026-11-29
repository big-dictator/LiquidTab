package io.github.offlineglass.hook.adapters.hongguo

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Process
import android.util.Log
import android.view.Surface
import android.view.View
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

internal object HongguoVideoTexture {
    private const val TAG = "HongguoGlass"
    private val discoveryStarted = AtomicBoolean()

    fun install(context: Context, loader: ClassLoader) {
        if (!discoveryStarted.compareAndSet(false, true)) return
        val app = context.applicationInfo
        val paths = listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()
        Thread({
            runCatching {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                bind(loader, HongguoTextureContract.inspect(paths))
            }.onFailure { Log.w(TAG, "Player texture contract unavailable", it) }
        }, "HongguoTextureDiscovery").start()
    }

    private fun bind(loader: ClassLoader, binding: HongguoTextureContract.Binding) {
        val owner = loadType(loader, binding.owner())
        val holder = loadType(loader, binding.holder())
        val factory = owner.getDeclaredMethod(
            binding.method(), Context::class.java, Boolean::class.javaObjectType,
        )
        check(!Modifier.isStatic(factory.modifiers) && factory.returnType == holder)
        check(View::class.java.isAssignableFrom(holder.getMethod("getView").returnType))
        check(holder.getMethod("getSurface").returnType == Surface::class.java)
        val isSurface = holder.getMethod("isSurfaceView")
        check(isSurface.returnType == Boolean::class.javaPrimitiveType)
        val verifiedTexture = AtomicBoolean()
        XposedBridge.hookMethod(factory, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val activity = findActivity(param.args[0] as? Context) ?: return
                if (activity.isFinishing || activity.isDestroyed ||
                    activity.componentName.className !in targetSpec.activityHints ||
                    activity.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT
                ) return
                val config = HookConfigReader.startupSnapshot(activity.packageName) ?: return
                if (!config.enabled || !config.backdropCapture || !config.liquidGlassEnabled) return
                param.args[1] = true
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.args[1] != true || verifiedTexture.get()) return
                val result = param.result ?: return
                if (runCatching { isSurface.invoke(result) == false }.getOrDefault(false) &&
                    verifiedTexture.compareAndSet(false, true)
                ) Log.i(TAG, "Native player returned a texture holder")
            }
        })
        Log.i(TAG, "Native player texture contract bound")
    }

    private fun loadType(loader: ClassLoader, descriptor: String): Class<*> {
        check(descriptor.startsWith('L') && descriptor.endsWith(';'))
        return Class.forName(descriptor.substring(1, descriptor.length - 1).replace('/', '.'), false, loader)
    }

    private fun findActivity(context: Context?): Activity? {
        var current = context
        repeat(8) {
            val candidate = current
            if (candidate is Activity) return candidate
            current = (current as? ContextWrapper)?.baseContext ?: return null
        }
        return null
    }
}
