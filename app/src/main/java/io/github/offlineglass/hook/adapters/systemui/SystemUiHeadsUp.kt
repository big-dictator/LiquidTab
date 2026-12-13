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
    private val miniWindowRadii = WeakHashMap<View, Float>()
    fun isDragging(view: View) = miniWindowRadii.containsKey(view)

    fun ownsBackground(view: View): Boolean {
        if (miniWindowRadii.containsKey(view)) return true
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
        val corners = SystemUiMemberContract.unique(normal.type, "getCornerRadii", FloatArray::class.java)
        XposedBridge.hookMethod(finish, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val view = p.thisObject as View
                if (p.args[0] == false && miniWindowRadii.remove(view) != null) view.invalidateOutline()
            }
        })
        XposedBridge.framework().hook(apply).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val params = chain.args[0]
                if (SystemUiGlass.config?.enabled != true || !mini.isInstance(params)) return@intercept chain.proceed()
                val view = normal.get(chain.thisObject) as? View ?: return@intercept chain.proceed()
                if (!ownsBackground(view)) return@intercept chain.proceed()
                val oldTop = top.getFloat(params)
                val oldBottom = bottom.getFloat(params)
                val radius = miniWindowRadii[view] ?: run {
                    val current = (corners.invoke(view) as FloatArray).firstOrNull()
                    val size = current?.takeIf { it.isFinite() && it > 0f } ?: SystemUiGlass.radius(view)
                    miniWindowRadii[view] = size
                    size
                }
                try {
                    if (oldTop == 0f) top.setFloat(params, radius)
                    if (oldBottom == 0f) bottom.setFloat(params, radius)
                    chain.proceed()
                } finally {
                    if (oldTop == 0f) top.setFloat(params, oldTop)
                    if (oldBottom == 0f) bottom.setFloat(params, oldBottom)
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
