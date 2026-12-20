package io.github.offlineglass.hook.adapters.wechat

import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Member

/** Main-thread registration only. No lookup or indirection on the draw/touch path. */
internal object WeChatUiHooks {
    private class Binding(var loader: ClassLoader) {
        val types = LinkedHashMap<String, Class<*>?>()
        val handles = ArrayList<XC_MethodHook.Unhook>()
        var failed = false
        var retried = false

        fun matches(loader: ClassLoader): Boolean = types.all { (name, old) ->
            // A resolved class cannot be redefined by adding another dex to
            // that same Android loader. Only misses need another lookup.
            (old != null && this.loader === loader) ||
                runCatching { Class.forName(name, false, loader) }.getOrNull() === old
        }

        fun release() {
            for (handle in handles.asReversed()) runCatching { handle.unhook() }.onFailure {
                XposedBridge.log("[LiquidTab][WeChat] retiring UI registration failed: $it")
            }
        }
    }

    private val bindings = HashMap<String, Binding>()
    private var registering: Binding? = null
    private var liveOwner: Class<*>? = null
    private var lastMissCheck: Long? = null

    // Called only on a verified navigation event, never on a timer. A feature
    // missing during startup can appear later without replacing the loader.
    fun hasRecoveredType(loader: ClassLoader): Boolean {
        val now = System.nanoTime()
        lastMissCheck?.let { if (now - it < 2_000_000_000L) return false }
        lastMissCheck = now
        return bindings.values.any { binding ->
            binding.loader === loader && binding.types.any { (name, type) ->
                type == null && runCatching { Class.forName(name, false, loader) }.isSuccess
            }
        }
    }

    // A secondary window can come from a different split. Its loader is
    // authoritative only for features which actually depend on that owner.
    fun withLiveOwner(type: Class<*>, repair: () -> Unit) {
        if (registering != null || liveOwner != null) return
        if (bindings.values.none { it.needsOwner(type) }) return
        liveOwner = type
        try { repair() } finally { liveOwner = null }
    }

    private fun Binding.needsOwner(type: Class<*>): Boolean =
        types.containsKey(type.name) && types[type.name] !== type

    // A changed loader can delegate most classes to its parent. Keep matching
    // features, including framework-only hooks, exactly once. Also compare misses:
    // an in-place dex update can make an optional type available on the same loader.
    fun bind(name: String, loader: ClassLoader, install: () -> Unit): Boolean {
        check(registering == null)
        val previous = bindings[name]
        liveOwner?.let { if (previous?.needsOwner(it) != true) return false }
        if (previous != null && previous.matches(loader)) {
            // A delegating replacement may currently yield the same definitions
            // and the same misses. Check future misses against the new context.
            previous.loader = loader
            if (!previous.failed || previous.retried) return false
            previous.retried = true
        }
        val next = Binding(loader)
        registering = next
        try {
            install()
        } catch (error: Throwable) {
            // Keep any useful initial partial installation. On a failed replacement
            // leave the previous callbacks in place, never stack the two sets.
            if (previous == null) {
                next.failed = true
                bindings[name] = next
            } else next.release()
            throw error
        } finally {
            registering = null
        }
        bindings[name] = next
        previous?.release()
        return true
    }

    fun findClass(name: String, loader: ClassLoader): Class<*> {
        val types = checkNotNull(registering).types
        types[name] = null
        return Class.forName(name, false, loader).also { types[name] = it }
    }

    fun hookMethod(member: Member, callback: XC_MethodHook) {
        checkNotNull(registering).handles.add(XposedBridge.hookMethod(member, callback))
    }

    // Record each successful registration even if a later overload throws.
    fun hookAllMethods(type: Class<*>, name: String, callback: XC_MethodHook) {
        for (method in type.declaredMethods) if (method.name == name) hookMethod(method, callback)
    }

    fun hookAllConstructors(type: Class<*>, callback: XC_MethodHook) {
        for (constructor in type.declaredConstructors) hookMethod(constructor, callback)
    }
}
