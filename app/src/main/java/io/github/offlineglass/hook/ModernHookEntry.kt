package io.github.offlineglass.hook

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage

/** The only framework entry; all adapter routing remains in HookEntry. */
class ModernHookEntry : XposedModule() {
    private var processName = ""
    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
        XposedBridge.initialize(this)
        android.util.Log.i("LiquidTabModern", "api=$apiVersion framework=$frameworkName process=$processName")
        // HyperOS's native launcher APK can have no DEX: its Java shell lives
        // in a platform shared library, so PackageReady is not a reliable sole
        // entry. Framework scope still decides whether this callback is loaded.
        if (processName == "com.miui.home" &&
            io.github.offlineglass.targets.XiaomiSystemTargets.isAvailable(processName)
        ) runCatching {
            io.github.offlineglass.hook.adapters.mi_home.HomeLspBootstrap.installProcess(processName)
        }.onFailure { XposedBridge.log("LiquidTab native launcher process entry failed: $it") }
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
