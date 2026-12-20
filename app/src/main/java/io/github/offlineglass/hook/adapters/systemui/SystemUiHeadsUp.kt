package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Point
import android.graphics.Outline
import android.graphics.Rect
import android.os.Looper
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Keep heads-up notifications on the system compositor, including the drag into a mini window. */
internal object SystemUiHeadsUp {
    private const val LAB = 106
    private const val LINEAR_LIGHT = 107
    private var owner: Field? = null
    private var isHeadsUp: Method? = null
    private class Drag(val radius: Float, val overlay: Boolean) {
        val resolved = FloatArray(8)
    }
    private val miniWindowRadii = WeakHashMap<View, Drag>()
    fun forget(view: View) { miniWindowRadii.remove(view) }

    // SystemUI can rewrite the drawable after applying the launch parameters.
    // Discard grouped-row radii during the mini-window drag and never mutate its shared radii array.
    fun resolveCorners(view: View, native: FloatArray): FloatArray {
        val drag = miniWindowRadii[view] ?: return native
        if (native[0] >= drag.radius && native[4] >= drag.radius) return native
        for (i in native.indices) drag.resolved[i] =
            if (native[i] >= drag.radius) native[i] else drag.radius
        return drag.resolved
    }
    fun isDragging(view: View) = miniWindowRadii.containsKey(view)

    fun ownsBackground(view: View): Boolean {
        miniWindowRadii[view]?.let { return it.overlay }
        val state = isHeadsUp ?: return false
        val parent = view.parent ?: return false
        return state.declaringClass.isInstance(parent) && owner?.get(parent) === view && state.invoke(parent) == true
    }

    fun install(row: Class<*>, normal: Field) {
        val state = SystemUiMemberContract.unique(row, "isHeadsUpState", Boolean::class.javaPrimitiveType)
        owner = normal
        isHeadsUp = state
        runCatching { SystemUiHeadsUpShadow.install(row, normal) }
            .onFailure { SystemUiGlass.diagnostic("heads-up shadow contract: ${it.message}") }
        runCatching { installMiniWindow(row, normal) }
            .onFailure { SystemUiGlass.diagnostic("heads-up mini window contract: ${it.message}") }
        runCatching { installPalette(row.classLoader, normal.type) }
            .onFailure { SystemUiGlass.diagnostic("heads-up material contract: ${it.message}") }
    }

    private fun installMiniWindow(row: Class<*>, normal: Field) {
        val pkg = row.name.substringBeforeLast(".row.")
        val loader = checkNotNull(row.classLoader)
        val launch = loader.loadClass("$pkg.LaunchAnimationParameters")
        val mini = loader.loadClass("$pkg.MiniWindowExpandParameters")
        require(mini.superclass == launch)
        val apply = SystemUiMemberContract.unique(row, "applyLaunchAnimationParams", Void.TYPE, launch)
        val top = launch.getField("topCornerRadius").also { require(it.type == Float::class.javaPrimitiveType) }
        val bottom = launch.getField("bottomCornerRadius").also { require(it.type == Float::class.javaPrimitiveType) }
        val finish = SystemUiMemberContract.unique(normal.type, "setExpandAnimationRunning", Void.TYPE, Boolean::class.javaPrimitiveType)
        // A grouped row can report the 4dp seam in its drawable. Read the full
        // row radius once per drag, just as a standalone notification would.
        val maxRadius = runCatching { row.getMethod("getMaxRadius") }.getOrNull()
            ?.takeIf { it.returnType == Float::class.javaPrimitiveType &&
                !java.lang.reflect.Modifier.isStatic(it.modifiers) }
        XposedBridge.hookMethod(finish, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val view = p.thisObject as View
                if (p.args[0] == false && miniWindowRadii.remove(view) != null) view.invalidateOutline()
            }
        })
        XposedBridge.framework().hook(apply).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val params = chain.args[0]
                val view = normal.get(chain.thisObject) as? View ?: return@intercept chain.proceed()
                if (SystemUiGlass.config?.enabled != true || !mini.isInstance(params)) {
                    if (miniWindowRadii.remove(view) != null) view.invalidateOutline()
                    return@intercept chain.proceed()
                }
                val oldTop = top.getFloat(params)
                val oldBottom = bottom.getFloat(params)
                val drag = miniWindowRadii[view] ?: run {
                    val overlay = ownsBackground(view)
                    val current = runCatching { maxRadius?.invoke(chain.thisObject) as? Float }
                        .getOrNull()?.takeIf { it.isFinite() && it > 0f }
                    val fallback = current ?: run {
                        val id = view.resources.getIdentifier("notification_item_bg_radius", "dimen", "com.android.systemui")
                        if (id != 0) view.resources.getDimension(id)
                        else SystemUiGlass.radius(view)
                    }
                    Drag(fallback, overlay).also { miniWindowRadii[view] = it }
                }
                val radius = drag.radius
                try {
                    if (oldTop < radius) top.setFloat(params, radius)
                    if (oldBottom < radius) bottom.setFloat(params, radius)
                    chain.proceed().also {
                        if (drag.overlay) SystemUiGlass.headsUpMotion(view)
                        else view.invalidateOutline()
                    }
                } finally {
                    if (oldTop < radius) top.setFloat(params, oldTop)
                    if (oldBottom < radius) bottom.setFloat(params, oldBottom)
                }
            }
    }

    fun publishMiniWindowOutline(view: View, source: Outline, output: Outline, bounds: Rect): Boolean {
        if (!miniWindowRadii.containsKey(view)) return false
        val shape = SystemUiGlass.launchShape(view) ?: return false
        if (shape.width <= 0 || shape.height <= 0) return false
        bounds.set(shape.left, 0, shape.left + shape.width, shape.height)
        val radius = SystemUiMaterial.fittedRadius(shape.width.toFloat(), shape.height.toFloat(),
            minOf(shape.topRadius, shape.bottomRadius))
        output.setRoundRect(bounds, radius)
        output.alpha = source.alpha
        return true
    }

    private val classic = WeakHashMap<View, SystemUiPanelPalette.Colors>()
    private val glass = WeakHashMap<View, Pair<FloatArray, SystemUiPanelPalette.Colors>>()
    private var readBlend: Method? = null

    private fun installPalette(loader: ClassLoader, surface: Class<*>) {
        val read = SystemUiMemberContract.unique(View::class.java, "getMiBackgroundBlendColors", ArrayList::class.java)
        val compat = loader.loadClass("com.miui.systemui.util.MiBlurCompat")
        val publish = SystemUiMemberContract.unique(compat, "setMiBackgroundBlendColors", Void.TYPE,
            View::class.java, IntArray::class.java, Float::class.javaPrimitiveType)
        val clear = SystemUiMemberContract.unique(View::class.java, "clearMiBackgroundBlendColor", Void.TYPE)
        XposedBridge.hookMethod(publish, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() != Looper.getMainLooper() || !surface.isInstance(p.args[0]) || p.hasThrowable()) return
                classic.remove(p.args[0] as View)
            }
        })
        XposedBridge.hookMethod(clear, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() == Looper.getMainLooper() && surface.isInstance(p.thisObject))
                    classic.remove(p.thisObject as View)
            }
        })
        readBlend = read
    }

    fun palette(view: View, nativeGlass: Boolean, nativeBlur: Boolean): SystemUiPanelPalette.Colors {
        if (nativeGlass) {
            val token = SystemUiControlBlend.nativeGlassToken(view)
            if (token != null) {
                val cached = glass[view]
                if (cached?.first === token) return cached.second
                val colors = SystemUiPanelPalette.Colors(token)
                glass[view] = token to colors
                return colors
            }
        }
        if (!nativeBlur) return SystemUiPanelPalette.clear
        return classic.getOrPut(view) {
            val points = readBlend?.invoke(view) as? List<*> ?: return@getOrPut SystemUiPanelPalette.clear
            val linear = (points.getOrNull(0) as? Point)?.takeIf { it.y == LINEAR_LIGHT }
            val lab = (points.getOrNull(1) as? Point)?.takeIf { it.y == LAB }
            if (linear == null || lab == null) SystemUiPanelPalette.clear
            else SystemUiPanelPalette.Colors(null, linear.x, lab.x)
        }
    }
}
