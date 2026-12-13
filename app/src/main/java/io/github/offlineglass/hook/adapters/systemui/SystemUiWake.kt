package io.github.offlineglass.hook.adapters.systemui

import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import android.view.SurfaceControl

/** AOD can remain View.SCREEN_STATE_ON. Use the actual keyguard lifecycles. */
internal object SystemUiWake {
    @Volatile private var screen: Int? = null
    @Volatile private var wake: Int? = null
    @Volatile private var fading = false
    @Volatile var ready = true
        private set
    // Stable names assigned by the native SurfaceControl builders. Keep them
    // out of keyguard samples even before the controller has run its first hook.
    val fadeLayerNames = listOf("ScreenFadeAnim", "screenFade-container")
    fun debugState() = "screen=$screen wake=$wake fade=$fading ready=$ready excluded=$fadeLayerNames"

    @Synchronized private fun changed() {
        val next = !fading && (screen == null || screen == 2) && (wake == null || wake == 2)
        if (ready != next) {
            ready = next
            SystemUiGlass.wakeChanged(next)
            SystemUiIslandAudio.wakeChanged()
        }
    }

    fun install(loader: ClassLoader) {
        bind(loader, "ScreenLifecycle", "mScreenState", setOf("onScreenTurningOn", "onScreenTurnedOn", "onScreenTurningOff", "onScreenTurnedOff")) { screen = it }
        bind(loader, "WakefulnessLifecycle", "mWakefulness", setOf("onStartedWakingUp", "onFinishedWakingUp", "onPostFinishedWakingUp", "onStartedGoingToSleep", "onFinishedGoingToSleep")) { wake = it }
        bindFade(loader)
    }

    private fun bind(loader: ClassLoader, semantic: String, stateName: String, callbacks: Set<String>, update: (Int) -> Unit) = runCatching {
        val owner = Class.forName("com.android.systemui.keyguard.$semantic", false, loader)
        val observer = Class.forName("${owner.name}\$Observer", false, loader)
        require(observer.isInterface && observer.methods.filter { it.declaringClass == observer }.all {
            it.name in callbacks && it.parameterCount == 0 && it.returnType == Void.TYPE
        } && callbacks.all { name -> observer.methods.any { it.name == name } })
        val state = owner.getDeclaredField(stateName).apply { require(type == Int::class.javaPrimitiveType); isAccessible = true }
        val lifecycle = owner.superclass
        require(lifecycle.name == "com.android.systemui.keyguard.Lifecycle")
        val dispatch = SystemUiMemberContract.unique(lifecycle, "dispatch", Void.TYPE, java.util.function.Consumer::class.java)
        var bound = WeakReference<Any>(null)
        fun updateOwner(instance: Any) {
                if (!owner.isInstance(instance)) return
                if (bound.get() != null) { SystemUiGlass.diagnostic("ambiguous $semantic owner"); return }
                bound = WeakReference(instance)
                update(state.getInt(instance))
                changed()
        }
        XposedBridge.hookAllConstructors(owner, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) { p.thisObject?.let { instance ->
                if (bound.get() === instance) { update(state.getInt(instance)); changed() }
                else updateOwner(instance)
            } }
        })
        XposedBridge.hookMethod(dispatch, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val instance = p.thisObject ?: return
                if (!owner.isInstance(instance)) return
                if (bound.get() === instance) { update(state.getInt(instance)); changed() }
                else updateOwner(instance)
            }
        })
    }.onFailure { SystemUiGlass.diagnostic("$semantic lifecycle contract: ${it.javaClass.simpleName}") }

    private fun bindFade(loader: ClassLoader) = runCatching {
        val owner = Class.forName("com.android.keyguard.screenfade.DisplayStateShaderController", false, loader)
        val visible = owner.getDeclaredField("mSurfaceVisible").apply { require(type == Boolean::class.javaPrimitiveType); isAccessible = true }
        val surface = owner.getDeclaredField("mScreenFadeSurfaceControl").apply {
            require(type == SurfaceControl::class.java)
        }
        check(surface.declaringClass == visible.declaringClass)
        val (show, hide) = fadeMethods(owner)
        for (method in listOf(show, hide)) XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!p.hasThrowable()) {
                    fading = visible.getBoolean(p.thisObject)
                    changed()
                }
            }
        })
        SystemUiGlass.diagnostic("keyguard screen fade lifecycle bound")
    }.onFailure { SystemUiGlass.diagnostic("screen fade lifecycle contract: ${it.javaClass.simpleName}: ${it.message}") }

    private fun fadeMethods(owner: Class<*>): Pair<java.lang.reflect.Method, java.lang.reflect.Method> {
        val flag = Boolean::class.javaPrimitiveType
        val transaction = SurfaceControl.Transaction::class.java
        val showPrefix = listOf(Float::class.javaPrimitiveType, flag, flag, flag)
        val methods = owner.declaredMethods.filter { it.returnType == flag && !it.isSynthetic }
        val show = methods.single { method ->
            method.name == "showScreenFadeSurface" && method.parameterTypes.toList().let {
                it == showPrefix || it == showPrefix + transaction
            }
        }
        val hide = methods.single { method ->
            method.name.endsWith("HideSurface", ignoreCase = true) &&
                method.parameterTypes.toList() == listOf(transaction, flag, flag)
        }
        return show to hide
    }
}
