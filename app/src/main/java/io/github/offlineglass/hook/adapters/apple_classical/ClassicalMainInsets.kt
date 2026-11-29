package io.github.offlineglass.hook.adapters.apple_classical

import android.content.Context
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference

/** Adjusts the native Scaffold's list padding, preserving its viewport and scroll behavior. */
internal object ClassicalMainInsets {
    private class Padding(val owner: WeakReference<View>, val top: Float, val bottom: Float)
    private var installed = false
    private var current: Padding? = null

    fun publish(owner: View, top: Float, bottom: Float): Boolean {
        val previous = current
        if (previous?.owner?.get() === owner && previous.top == top && previous.bottom == bottom) return false
        current = Padding(WeakReference(owner), top, bottom)
        owner.requestLayout()
        owner.invalidate()
        return true
    }

    fun clear(owner: View) {
        if (current?.owner?.get() !== owner) return
        current = null
        if (owner.isAttachedToWindow) owner.requestLayout()
    }

    fun install(context: Context, loader: ClassLoader) {
        if (installed) return
        installed = true
        runCatching {
            val info = context.applicationInfo
            val contract = ClassicalPaletteContract.resolveScaffold(listOf(info.sourceDir) + info.splitSourceDirs.orEmpty())
            val type = Class.forName(contract.measure(), false, loader)
            val invoke = type.declaredMethods.single {
                it.name == "invoke" && it.returnType == Any::class.java &&
                    it.parameterTypes.contentEquals(arrayOf(Any::class.java, Any::class.java))
            }
            val paddingType = contract.padding().map { Class.forName(it, false, loader) }.single {
                it.superclass == Any::class.java && it.declaredFields.count { f -> f.type == Float::class.javaPrimitiveType } == 4
            }
            val constructor = paddingType.declaredConstructors.single {
                it.parameterCount == 4 && it.parameterTypes.all { type -> type == Float::class.javaPrimitiveType }
            }
            val scope = ThreadLocal<Padding>()
            val saved = java.util.IdentityHashMap<XC_MethodHook.MethodHookParam, Padding?>()
            XposedBridge.hookMethod(constructor, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val insets = scope.get() ?: return
                    scope.remove()
                    param.args[1] = insets.top.coerceAtMost(param.args[1] as Float)
                    param.args[3] = maxOf(param.args[3] as Float, insets.bottom)
                }
            })
            XposedBridge.hookMethod(invoke, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    saved[param] = scope.get()
                    val insets = current
                    if (insets?.owner?.get()?.isShown == true) scope.set(insets) else scope.remove()
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val previous = saved.remove(param)
                    if (previous == null) scope.remove() else scope.set(previous)
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab][Classical] main scaffold insets unavailable: $it") }
    }
}

