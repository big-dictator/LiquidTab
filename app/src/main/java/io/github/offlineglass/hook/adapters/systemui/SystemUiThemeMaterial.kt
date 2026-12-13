package io.github.offlineglass.hook.adapters.systemui

import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap

/**
 * HyperOS reduces the presence of either theme archive (even an icon-only one)
 * to two booleans. The plugin reads them for QS and volume, and publishes their
 * conjunction to MiuiMaterialUtils for shade blur and notification materials.
 * Keep the three consumers in sync at that boundary. Leave Resources, lockscreen
 * ownership, material mode, power saving and blur support alone.
 */
internal object SystemUiThemeMaterial {
    private val bindings = WeakHashMap<ClassLoader, Binding>()

    private class Binding(loader: ClassLoader) {
        private val type = loader.loadClass("miui.systemui.util.ThemeUtils")
        private val instance = type.getField("INSTANCE").get(null).also { require(type.isInstance(it)) }
        private val flags = listOf("DefaultPluginTheme", "DefaultSysUiTheme").map { name ->
            val getter = SystemUiMemberContract.unique(type, "get$name", Boolean::class.javaPrimitiveType)
            val setter = SystemUiMemberContract.unique(type, "set$name", Void.TYPE, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }
            val update = SystemUiMemberContract.unique(type, "update$name", Void.TYPE)
            Flag(setter, update, getter.invoke(instance) as Boolean)
        }
        private class Flag(val setter: java.lang.reflect.Method, val update: java.lang.reflect.Method,
            @Volatile var native: Boolean)
        private val hooks = mutableListOf<XC_MethodHook.Unhook>()
        @Volatile private var active = false
        private var replaying = false

        fun install() {
            // Verify that this is the plugin that also publishes material state to SystemUI.
            require(SystemUiMemberContract.unique(type, "getDefaultTheme", Any::class.java).returnType.isInterface)
            for (flag in flags) {
                hooks += XposedBridge.hookMethod(flag.setter, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (p.thisObject !== instance) return
                        if (!replaying) flag.native = p.args[0] as Boolean
                        if (active) p.args[0] = true
                    }
                })
                // These run only on configuration changes, never per frame.
                runCatching { XposedBridge.framework().deoptimize(flag.update) }
            }
            refresh()
        }

        fun refresh(enable: Boolean = SystemUiGlass.enabled(SystemUiScope.Mode.SHADE)) {
            if (enable == active) return
            active = enable
            // Replay the last real inputs, including changes made while glass was on.
            // The native setters suppress unchanged emissions. No file checks on draws.
            replaying = true
            try {
                for (flag in flags) flag.setter.invoke(instance, enable || flag.native)
            } finally {
                replaying = false
            }
        }

        fun close() {
            hooks.forEach { it.unhook() }
            refresh(false)
        }
    }

    fun install(loader: ClassLoader) {
        if (bindings.containsKey(loader)) return
        runCatching {
            val binding = Binding(loader)
            try {
                binding.install()
                bindings[loader] = binding
            } catch (error: Throwable) {
                binding.close()
                throw error
            }
            SystemUiGlass.diagnostic("plugin theme material state bound")
        }.onFailure { SystemUiGlass.diagnostic("theme material contract: ${it.message}") }
    }

    fun refresh() {
        bindings.values.forEach { binding ->
            runCatching { binding.refresh() }.onFailure { SystemUiGlass.diagnostic("theme material update: ${it.message}") }
        }
    }

    fun forget(loader: ClassLoader) {
        runCatching { bindings.remove(loader)?.close() }
            .onFailure { SystemUiGlass.diagnostic("theme material release: ${it.message}") }
    }
}
