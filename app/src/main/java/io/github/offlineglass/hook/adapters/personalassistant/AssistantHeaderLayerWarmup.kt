package io.github.offlineglass.hook.adapters.personalassistant

import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** A child backdrop needs the live scene even while the host prewarms its entry animation. */
internal object AssistantHeaderLayerWarmup {
    private const val TAG = "LiquidTabAssistant"
    private class Binding(val owner: Field, val layered: Field, val enable: Method)
    private var binding: Binding? = null
    private class Use(val changedOverlap: Boolean, var count: Int = 1)
    private val users = WeakHashMap<ViewGroup, Use>()
    private var reportedSkip = false

    fun install(loader: ClassLoader) {
        if (binding != null) return
        val content = Class.forName("${AssistantGlass.PACKAGE}.core.view.AssistContentView", false, loader)
            .asSubclass(ViewGroup::class.java)
        // Identify the content's frame-batched layer producer by its single frame callback,
        // owned layer set, collection entry point and unique static boolean(View) decision.
        val matches = content.declaredFields.mapNotNull { owner ->
            val type = owner.type
            if (Modifier.isStatic(owner.modifiers) || !Modifier.isFinal(owner.modifiers) ||
                type.packageName != content.packageName) return@mapNotNull null
            val fields = type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }
            if (fields.count { it.type == Choreographer.FrameCallback::class.java } != 1) return@mapNotNull null
            val layered = fields.singleOrNull { it.type == Set::class.java } ?: return@mapNotNull null
            val methods = type.declaredMethods
            if (methods.count { !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                    it.parameterTypes.contentEquals(arrayOf(Collection::class.java)) } != 1) return@mapNotNull null
            val enable = methods.singleOrNull { Modifier.isStatic(it.modifiers) &&
                it.returnType == Boolean::class.javaPrimitiveType &&
                it.parameterTypes.contentEquals(arrayOf(View::class.java)) } ?: return@mapNotNull null
            Binding(owner, layered, enable)
        }
        val native = matches.singleOrNull() ?: error("No unique assistant enter-layer producer")
        native.owner.isAccessible = true
        native.layered.isAccessible = true
        // enable(View) is small enough to inline. Its caller belongs to this producer's
        // private, zero-argument batch machinery, which runs only during native warmup.
        val batchMethods = native.owner.type.declaredMethods.filter {
            !Modifier.isStatic(it.modifiers) && Modifier.isPrivate(it.modifiers) &&
                it.returnType == Void.TYPE && it.parameterCount == 0
        }
        require(batchMethods.size in 1..8)
        XposedBridge.hookMethod(native.enable, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val header = p.args[0] as? ViewGroup ?: return
                if (Looper.myLooper() != Looper.getMainLooper() || !users.containsKey(header)) return
                p.result = false
                if (!reportedSkip) {
                    reportedSkip = true
                    Log.i(TAG, "Kept live assistant backdrop during entry warmup")
                }
            }
        })
        binding = native
        batchMethods.forEach { method ->
            runCatching { XposedBridge.framework().deoptimize(method) }
                .onFailure { Log.w(TAG, "Header warmup caller deoptimization unavailable", it) }
        }
    }

    fun retain(header: ViewGroup) {
        users[header]?.let { it.count++; return }
        // scrollWidget animates the outer card/header alpha even on the return spring.
        // Without this, fractional alpha can isolate its children onto a transparent
        // render target independently of the explicit ScrollLayerWarmer layer.
        val overlap = header.getHasOverlappingRendering()
        users[header] = Use(overlap)
        if (overlap) {
            header.forceHasOverlappingRendering(false)
            header.invalidate()
        }
        val native = binding ?: return
        if (header.layerType != View.LAYER_TYPE_HARDWARE) return
        // A button may acquire a usable size after the host has warmed this header.
        // Only release a layer which that specific content instance still owns.
        var ancestor: View? = header
        repeat(32) {
            val view = ancestor ?: return
            if (native.owner.declaringClass.isInstance(view)) {
                val warmer = native.owner.get(view) ?: return
                val warmed = native.layered.get(warmer) as? MutableSet<*> ?: return
                if (warmed.contains(header)) {
                    header.setLayerType(View.LAYER_TYPE_NONE, null)
                    warmed.remove(header)
                }
                return
            }
            ancestor = view.parent as? View
        }
    }

    fun release(header: ViewGroup) {
        val use = users[header] ?: return
        if (--use.count > 0) return
        users.remove(header)
        if (use.changedOverlap && !header.getHasOverlappingRendering()) {
            header.forceHasOverlappingRendering(true)
            header.invalidate()
        }
    }
}
