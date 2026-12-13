package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap

/** Only the two surfaces published by the expanded island's background owner. */
internal object SystemUiIslandExpanded : View.OnAttachStateChangeListener {
    private val hooks = mutableMapOf<ClassLoader, XC_MethodHook.Unhook>()
    private class Surface(val loader: ClassLoader, val radius: Int) {
        var material: SystemUiMaterial? = null
        var resumeSkip = false
        val outline = Outline()
    }
    private val surfaces = WeakHashMap<View, Surface>()

    fun install(loader: ClassLoader, context: Context) {
        if (hooks.containsKey(loader)) return
        runCatching {
            val base = loader.loadClass("miui.systemui.dynamicisland.window.content.DynamicIslandBaseContentView")
            val update = SystemUiMemberContract.unique(base, "updateBackgroundBg", Void.TYPE,
                View::class.java, Boolean::class.javaPrimitiveType!!)
            val expanded = SystemUiMemberContract.unique(base, "getExpandedView", ViewGroup::class.java)
            val replica = SystemUiMemberContract.unique(base, "getFakeExpandedView", ViewGroup::class.java)
            val radius = context.resources.getIdentifier("island_radius", "dimen", context.packageName)
            hooks[loader] = XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || Looper.myLooper() !== Looper.getMainLooper()) return
                    val view = p.args[0] as? ViewGroup ?: return
                    if (expanded.invoke(p.thisObject) !== view && replica.invoke(p.thisObject) !== view) return
                    val surface = surfaces.getOrPut(view) {
                        view.addOnAttachStateChangeListener(this@SystemUiIslandExpanded)
                        Surface(loader, radius)
                    }
                    sync(view, surface)
                }
            })
        }.onFailure { SystemUiGlass.diagnostic("expanded island unavailable: ${it.message}") }
    }

    fun active(view: View) = surfaces.isNotEmpty() && surfaces[view]?.material != null

    private fun sync(view: View, surface: Surface, enabled: Boolean = view.isAttachedToWindow &&
        SystemUiGlass.enabled(SystemUiScope.Mode.SHADE) && SystemUiMaterial.livePopup) {
        if (enabled && surface.material == null) {
            surface.resumeSkip = view.willNotDraw()
            surface.material = SystemUiMaterial(view)
            SystemUiControlBlend.islandOptics(view, true)
        } else if (!enabled && surface.material != null) {
            surface.material?.release()
            surface.material = null
            if (surface.resumeSkip) view.setWillNotDraw(true)
            SystemUiControlBlend.islandOptics(view, false)
        }
        if (enabled && view.willNotDraw()) view.setWillNotDraw(false)
        view.invalidate()
    }

    fun draw(view: View, canvas: Canvas) {
        if (view !is ViewGroup || surfaces.isEmpty() || !canvas.isHardwareAccelerated) return
        val entry = surfaces[view] ?: return
        val material = entry.material ?: return
        val settings = SystemUiGlass.config ?: return
        if (view.width <= 0 || view.height <= 0 || view.alpha <= 0f) return
        val save = canvas.save()
        try {
            val outline = entry.outline
            outline.setEmpty()
            view.outlineProvider?.getOutline(view, outline)
            val radius = when {
                !outline.isEmpty && outline.radius > 0 -> outline.radius
                entry.radius != 0 -> view.resources.getDimension(entry.radius)
                else -> return
            }
            canvas.translate(view.scrollX.toFloat(), view.scrollY.toFloat())
            material.drawIslandLens(canvas, view, settings, minOf(radius, minOf(view.width, view.height) * .5f))
        } catch (failure: Exception) {
            sync(view, entry, false)
            SystemUiGlass.diagnostic("expanded island lens: ${failure.message}")
        } finally { canvas.restoreToCount(save) }
    }

    fun refresh() {
        if (Looper.myLooper() !== Looper.getMainLooper()) {
            android.os.Handler(Looper.getMainLooper()).post { refresh() }
            return
        }
        surfaces.forEach { (view, entry) -> sync(view, entry) }
    }

    override fun onViewAttachedToWindow(v: View) { surfaces[v]?.let { sync(v, it) } }
    override fun onViewDetachedFromWindow(v: View) { surfaces[v]?.let { sync(v, it, false) } }

    fun unload(loader: ClassLoader) {
        hooks.remove(loader)?.unhook()
        surfaces.keys.toList().forEach { v ->
            val entry = surfaces[v] ?: return@forEach
            if (entry.loader !== loader) return@forEach
            v.removeOnAttachStateChangeListener(this)
            sync(v, entry, false)
            surfaces.remove(v)
        }
    }
}
