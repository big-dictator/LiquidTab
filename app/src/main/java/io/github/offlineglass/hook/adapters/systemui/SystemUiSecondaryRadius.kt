package io.github.offlineglass.hook.adapters.systemui

import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.lang.ref.WeakReference

/** Supply the visible source radius to the native animation's own interpolation. */
internal object SystemUiSecondaryRadius {
    private data class Transition(val radius: Float, val progress: java.lang.reflect.Field)
    private val transitions = WeakHashMap<Any, Transition>()
    private val views = WeakHashMap<View, WeakReference<Any>>()
    fun bind(view: View, animator: Any) { views[view] = WeakReference(animator) }
    fun unbind(view: View, animator: Any) { if (views[view]?.get() === animator) views.remove(view) }
    fun active(view: View) = views[view]?.get()?.let(transitions::containsKey) == true

    fun corrected(view: View, raw: Float, scale: Float): Float? {
        val animator = views[view]?.get() ?: return null
        val transition = transitions[animator] ?: return null
        if (scale == 1f) return raw
        return interpolateRadius(raw, transition.radius, transition.progress.getFloat(animator), scale)
    }

    // The native interpolation has already used the configured source. Apply
    // the destination's multiplier only to its share of the current frame.
    fun interpolateRadius(raw: Float, source: Float, progress: Float, destinationScale: Float): Float {
        val sourceShare = source * (1f - progress)
        return (sourceShare + (raw - sourceShare) * destinationScale).coerceAtLeast(0f)
    }

    fun install(animator: Class<*>, role: String, handles: MutableList<XC_MethodHook.Unhook>) = runCatching {
        val loader = animator.classLoader ?: return@runCatching
        val secondary = "miui.systemui.controlcenter.panel.secondary"
        val sourceType = loader.loadClass("$secondary.${when (role) {
            "media" -> "MediaFromView"
            "detail" -> "DetailFromView"
            else -> "SliderFromView"
        }}")
        require(sourceType.isInterface)
        val source = animator.declaredFields.single { it.type == sourceType }.apply { isAccessible = true }
        val frame = sourceType.getMethod(when (role) {
            "media" -> "getContentView"
            "detail" -> "getItemFrame"
            else -> "getContent"
        }).apply { require(ViewGroup::class.java.isAssignableFrom(returnType)) }
        val iconFrame = if (role == "detail") sourceType.getMethod("getIconFrame").apply {
            require(View::class.java.isAssignableFrom(returnType))
        } else null
        val calculate = SystemUiMemberContract.unique(animator, "calculateViewValues", Void.TYPE)
        val progress = animator.getDeclaredField("size").apply {
            require(type == Float::class.javaPrimitiveType)
            isAccessible = true
        }
        val payload = animator.getDeclaredField("animValue").apply {
            require(type.enclosingClass == animator)
            isAccessible = true
        }
        val start = SystemUiMemberContract.unique(payload.type, when (role) {
            "media" -> "getFromCornerRadius"
            "detail" -> "getFromRadius"
            else -> "getFromOutlineRadius"
        }, Float::class.javaPrimitiveType)
        val complete = SystemUiMemberContract.unique(animator, "onAnimComplete", Void.TYPE)
        val active = WeakHashMap<Any, Any>()
        val radii = IdentityHashMap<Any, Float>()
        fun release(owner: Any) {
            active.remove(owner)?.let(radii::remove)
            transitions.remove(owner)
        }
        handles += XposedBridge.hookMethod(start, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                radii[p.thisObject]?.let { p.result = it }
            }
        })
        handles += XposedBridge.hookMethod(calculate, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                val owner = p.thisObject
                release(owner)
                if (SystemUiGlass.config?.enabled != true) return
                runCatching {
                    val values = payload.get(owner) ?: return
                    val from = source.get(owner) ?: return
                    val group = frame.invoke(from) as? ViewGroup ?: return
                    val surface = when (role) {
                        "detail" -> if (iconFrame?.invoke(from) != null)
                            SystemUiControlGeometry.tileImage(group) ?: return else group
                        "media" -> group
                        else -> {
                            val id = group.resources.getIdentifier("progress_bg", "id", "miui.systemui.plugin")
                            group.findViewById<View>(id)?.takeIf(SystemUiGlass::isSlider) ?: return
                        }
                    }
                    if (!SystemUiGlass.isPlate(surface) || surface.width <= 0 || surface.height <= 0) return
                    val radius = SystemUiMaterial.fittedRadius(surface.width.toFloat(), surface.height.toFloat(),
                        SystemUiGlass.radius(surface))
                    if (radius.isFinite()) {
                        active[owner] = values
                        radii[values] = radius
                        transitions[owner] = Transition(radius, progress)
                    }
                }.onFailure { SystemUiGlass.diagnostic("secondary $role radius: ${it.javaClass.simpleName}") }
            }
        })
        handles += XposedBridge.hookMethod(complete, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) { release(p.thisObject) }
        })
        if (role == "media") SystemUiMediaReturn.install(animator, sourceType, source, frame, progress, handles)
    }.onFailure { SystemUiGlass.diagnostic("secondary $role radius contract: ${it.message}") }
}
