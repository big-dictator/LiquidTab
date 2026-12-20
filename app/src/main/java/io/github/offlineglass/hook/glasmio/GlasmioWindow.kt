package io.github.offlineglass.hook.glasmio

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.AndroidUiDispatcher
import io.github.offlineglass.hook.compat.XposedBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

// One scheduler for the controls sharing an Android UI context. Each view still
// owns its saved state, gesture state and composition. Do not install any owner
// on the application's decor, or keep an Activity alive through the registry.
internal class GlasmioWindow {
    private val scope = CoroutineScope(AndroidUiDispatcher.Main)
    val recomposer = Recomposer(scope.coroutineContext)
    private var users = 0
    private var focusedUsers = 0
    init { scope.launch { recomposer.runRecomposeAndApplyChanges() } }

    fun focusChanged(focused: Boolean) {
        if (focused) {
            if (++focusedUsers == 1) recomposer.resumeCompositionFrameClock()
        } else if (--focusedUsers == 0) recomposer.pauseCompositionFrameClock()
    }

    fun release(context: Context, active: Boolean) {
        if (active) focusChanged(false)
        if (--users != 0) return
        windows.remove(context)
        recomposer.cancel()
        scope.cancel()
    }

    companion object {
        private val windows = java.util.WeakHashMap<Context, java.lang.ref.WeakReference<GlasmioWindow>>()
        fun acquire(context: Context): GlasmioWindow {
            val scheduler = windows[context]?.get() ?: GlasmioWindow().also {
                windows[context] = java.lang.ref.WeakReference(it)
            }
            scheduler.users++
            scheduler.focusChanged(true)
            return scheduler
        }
    }
}

internal class GlasmioContext(base: Context) : ContextWrapper(base) {
    private companion object {
        var cached: java.lang.ref.WeakReference<Resources>? = null
    }
    private val moduleResources = cached?.get() ?: runCatching {
        base.packageManager.getResourcesForApplication(XposedBridge.framework().moduleApplicationInfo)
    }.recoverCatching {
        base.createPackageContext("io.github.offlineglass", 0).resources
    }.getOrNull()?.also { cached = java.lang.ref.WeakReference(it) } ?: base.resources
    // The library reads packed symbols from applicationContext.assets.
    // Never retain the Activity through this process-wide resource context.
    private val assetContext = object : ContextWrapper(base.applicationContext) {
        override fun getAssets() = moduleResources.assets
        override fun getResources() = moduleResources
    }
    override fun getApplicationContext(): Context = assetContext
    override fun getResources(): Resources = moduleResources
    override fun getAssets() = moduleResources.assets
    override fun getClassLoader() = GlasmioContext::class.java.classLoader!!
}

