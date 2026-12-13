package io.github.offlineglass.hook

import android.os.Handler
import android.os.Looper
import io.github.offlineglass.targets.XiaomiSystemTargets
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import io.github.offlineglass.BuildConfig
import io.github.offlineglass.hook.adapters.personalassistant.AssistantWidgetTaskBridge
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage

/** Routes application entry points and the optional Xiaomi framework entry. */
class ModernHookEntry : XposedModule() {
    private var processName = ""
    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
        XposedBridge.initialize(this)
        if (processName == "com.android.systemui" && XiaomiSystemTargets.isAvailable(processName)) runCatching {
            io.github.offlineglass.hook.adapters.systemui.SystemUiBootstrap.atProcessStart()
        }.onFailure { XposedBridge.log("LiquidTab SystemUI process entry failed: $it") }
        if (processName == "com.miui.securitycenter:ui" &&
            XiaomiSystemTargets.isAvailable("com.miui.securitycenter")) {
            io.github.offlineglass.hook.adapters.securitycenter.SidebarGlass.installAtAttach()
        }
        android.util.Log.i("LiquidTabModern", "api=$apiVersion framework=$frameworkName process=$processName")
        // HyperOS's native launcher APK can have no DEX: its Java shell lives
        // in a platform shared library, so PackageReady is not a reliable sole
        // entry. Framework scope still decides whether this callback is loaded.
        if (processName == "com.miui.home" &&
            XiaomiSystemTargets.isAvailable(processName)
        ) runCatching {
            io.github.offlineglass.hook.adapters.mi_home.HomeLspBootstrap.installProcess(processName)
        }.onFailure { XposedBridge.log("LiquidTab native launcher process entry failed: $it") }
    }
    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        if (!BuildConfig.INCLUDE_ASSISTANT) return
        // Package manager is published during system-server startup. Check
        // the installed launcher only once the main loop can service work.
        val loop = Looper.getMainLooper() ?: return
        val loader = param.classLoader
        Handler(loop).post {
            if (!XiaomiSystemTargets.isAvailable("com.miui.personalassistant")) return@post
            runCatching { AssistantWidgetTaskBridge.install(loader) }
                .onFailure { XposedBridge.log("Assistant widget task bridge unavailable: $it") }
        }
    }

    override fun onPackageReady(param: PackageReadyParam) {
        val input = XC_LoadPackage.LoadPackageParam().apply {
            packageName = param.packageName
            processName = this@ModernHookEntry.processName
            classLoader = param.classLoader
        }
        HookEntry().handleLoadPackage(input)
    }
}
