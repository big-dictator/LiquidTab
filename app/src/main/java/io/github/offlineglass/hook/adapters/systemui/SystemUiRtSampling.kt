package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Matrix
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Observe native RT properties without replacing or synchronizing the native animation. */
internal object SystemUiRtSampling {
    private class Properties(view: View) {
        var flags = 0
        var x = view.translationX; var y = view.translationY
        var sx = view.scaleX; var sy = view.scaleY
        var px = view.pivotX; var py = view.pivotY
        var rotation = view.rotation; var alpha = view.alpha
        fun matrix(view: View, out: Matrix) {
            val pivotX = if (flags and 16 != 0) px else view.pivotX
            val pivotY = if (flags and 32 != 0) py else view.pivotY
            out.setScale(if (flags and 4 != 0) sx else view.scaleX,
                if (flags and 8 != 0) sy else view.scaleY, pivotX, pivotY)
            out.postRotate(if (flags and 64 != 0) rotation else view.rotation, pivotX, pivotY)
            out.postTranslate(if (flags and 1 != 0) x else view.translationX, if (flags and 2 != 0) y else view.translationY)
        }
    }
    private val lock = Any()
    private val nodes = WeakHashMap<Any, WeakReference<View>>()
    private val properties = WeakHashMap<View, Properties>()
    private val wrapperFields = WeakHashMap<Class<*>, Result<java.lang.reflect.Field>>()
    private var nativeType: Class<*>? = null
    fun alpha(view: View): Float = synchronized(lock) { properties[view]?.takeIf { it.flags and 128 != 0 }?.alpha ?: view.alpha }

    fun install() = runCatching {
        val type = Class.forName("android.graphics.animation.RTAnimatorNode")
        nativeType = type
        val create = type.getMethod("create", View::class.java)
        require(create.returnType == type)
        XposedBridge.hookMethod(create, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val view = p.args[0] as? View ?: return
                val node = p.result ?: return
                if (SystemUiWindowBlur.usesPopupCapture(view)) synchronized(lock) { nodes[node] = WeakReference(view) }
            }
        })
        val setters = listOf("setTranslationX", "setTranslationY", "setX", "setY", "setScaleX", "setScaleY",
            "setPivotX", "setPivotY", "setRotation", "setAlpha")
        for (semantic in setters) {
            val flag = when (semantic) {
                "setTranslationX", "setX" -> 1; "setTranslationY", "setY" -> 2
                "setScaleX" -> 4; "setScaleY" -> 8; "setPivotX" -> 16; "setPivotY" -> 32
                "setRotation" -> 64; else -> 128
            }
            val method = type.getMethod(semantic, Float::class.javaPrimitiveType)
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    synchronized(lock) {
                        val view = nodes[p.thisObject]?.get() ?: return
                        val value = p.args[0] as Float
                        if (!value.isFinite()) return
                        val state = properties.getOrPut(view) { Properties(view) }
                        state.flags = state.flags or flag
                        when (semantic) {
                            "setTranslationX" -> state.x = value
                            "setTranslationY" -> state.y = value
                            "setX" -> state.x = value - view.left
                            "setY" -> state.y = value - view.top
                            "setScaleX" -> state.sx = value
                            "setScaleY" -> state.sy = value
                            "setPivotX" -> state.px = value
                            "setPivotY" -> state.py = value
                            "setRotation" -> state.rotation = value
                            "setAlpha" -> state.alpha = value
                        }
                    }
                }
            })
            // A subsequent native UI animation owns the View properties again.
            XposedBridge.hookMethod(View::class.java.getMethod(semantic, Float::class.javaPrimitiveType), object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val view = p.thisObject as? View ?: return
                    synchronized(lock) {
                        properties[view]?.let {
                            it.flags = it.flags and flag.inv()
                            if (it.flags == 0) properties.remove(view)
                        }
                    }
                }
            })
        }
        SystemUiGlass.diagnostic("volume RT property observation contract installed")
    }.onFailure { SystemUiGlass.diagnostic("volume RT property contract: ${it.javaClass.simpleName}") }

    fun bindExisting(map: Map<*, *>) {
        val type = nativeType ?: return
        require(map.size <= 32) { "Native RT node bound exceeded" }
        synchronized(lock) {
            for ((key, wrapper) in map) {
                val view = key as? View ?: error("Native RT owner is not a View")
                if (!SystemUiWindowBlur.usesPopupCapture(view) || wrapper == null) continue
                val field = wrapperFields.getOrPut(wrapper.javaClass) { runCatching {
                    wrapper.javaClass.declaredFields.single { it.type == type && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
                        .apply { isAccessible = true }
                } }.getOrThrow()
                field.get(wrapper)?.let { nodes[it] = WeakReference(view) }
            }
        }
    }

    fun forget(loader: ClassLoader) = synchronized(lock) {
        wrapperFields.keys.removeAll { it.classLoader === loader }
    }

    internal class Mapping {
        private val desired = Matrix()
        private val inverse = Matrix()
        private val prefix = Matrix()
        private val correction = Matrix()
        private val temporary = Matrix()
        fun apply(view: View, global: Matrix) {
            if (synchronized(lock) { properties.isEmpty() }) return
            var node: View? = view
            repeat(32) {
                val current = node ?: return
                val present = synchronized(lock) { properties[current]?.let { it.matrix(current, desired); it.flags and 127 != 0 } ?: false }
                if (present) {
                    val parent = current.parent as? View
                    prefix.reset()
                    if (parent != null) {
                        parent.transformMatrixToGlobal(prefix)
                        prefix.preTranslate(-parent.scrollX.toFloat(), -parent.scrollY.toFloat())
                    } else current.transformMatrixToGlobal(prefix)
                    if (parent != null) prefix.preTranslate(current.left.toFloat(), current.top.toFloat())
                    // G' = P * desired * old^-1 * P^-1 * G. Apply inner ancestors first.
                    if (parent != null) replace(global, prefix, current.matrix, desired)
                }
                node = current.parent as? View
            }
        }
        internal fun replace(global: Matrix, parent: Matrix, original: Matrix, replacement: Matrix) {
            if (!original.invert(inverse)) return
            correction.setConcat(replacement, inverse)
            temporary.setConcat(parent, correction)
            if (!parent.invert(inverse)) return
            correction.setConcat(temporary, inverse)
            global.postConcat(correction)
        }
    }
    fun verifyMapping(): Int {
        val mapping = Mapping()
        var cases = 0
        for (scale in listOf(.65f, 1f, 1.25f)) for (angle in listOf(-20f, 0f, 90f)) for (x in listOf(-80f, 0f, 90f)) {
            val parent = Matrix().apply { setScale(1.1f, .9f); postRotate(angle); postTranslate(77f, 230f) }
            val old = Matrix().apply { setScale(.8f, .8f, 100f, 140f); postTranslate(12f, 17f) }
            val replacement = Matrix().apply { setScale(scale, scale, 100f, 140f); postTranslate(x, -40f) }
            val child = Matrix().apply { setTranslate(35f, 52f) }
            val actual = Matrix(parent).apply { preConcat(old); preConcat(child) }
            mapping.replace(actual, parent, old, replacement)
            val expected = Matrix(parent).apply { preConcat(replacement); preConcat(child) }
            val points = floatArrayOf(0f, 0f, 140f, 290f, -20f, 90f)
            val reference = points.copyOf()
            actual.mapPoints(points); expected.mapPoints(reference)
            check(points.indices.all { kotlin.math.abs(points[it] - reference[it]) < .002f })
            cases++
        }
        return cases
    }
}
