package io.github.offlineglass.hook.adapters.systemui

import android.view.View
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** The shade controller owns three full-screen blend views. Card color tokens use other views. */
internal object SystemUiShadeBlend {
    private class Background(owner: Any) {
        val owner = WeakReference(owner)
        var palette: IntArray? = null
        var progress = 0f
    }

    private val backgrounds = WeakHashMap<View, Background>()
    private val noColors = IntArray(0)
    private var enabledField: Field? = null
    private var setColors: Method? = null
    private var replaying = false

    fun percent(config: GlassConfig?) =
        config?.takeIf { it.enabled && it.usesShadeLiquidGlass }?.systemUiShadeBackgroundBlendPercent ?: 100

    fun strength(native: Float, percent: Int) = if (percent == 100) native else native * (percent / 100f)

    fun install(loader: ClassLoader) = runCatching {
        val controller = Class.forName("com.miui.systemui.shade.blur.ShadeBlendBlurControllerImpl", false, loader)
        val type = controller.getDeclaredField("controlCenterBlendBackground").type
        // R8 strips EnclosingClass metadata on this ROM. The owner reference and
        // the constructor descriptor are retained and independent of the inner type name.
        require(type.declaredFields.count { it.type == controller && Modifier.isFinal(it.modifiers) } == 1)
        require(listOf("combinedBlendBackground", "notificationBlendBackground")
            .all { controller.getDeclaredField(it).type == type })
        val constructor = type.getDeclaredConstructor(controller, View::class.java)
        SystemUiMemberContract.unique(type, "applyBlendColors", Void.TYPE)
        val enabled = type.getDeclaredField("enabled").apply {
            require(this.type == Boolean::class.javaPrimitiveType)
            isAccessible = true
        }
        val compat = Class.forName("com.miui.systemui.util.MiBlurCompat", false, loader)
        val setter = SystemUiMemberContract.unique(compat, "setMiBackgroundBlendColors", Void.TYPE,
            View::class.java, IntArray::class.java, Float::class.javaPrimitiveType)
        require(Modifier.isStatic(setter.modifiers))

        // The constructor starts disabled. Its first palette publication comes from setEnabled(true).
        val registration = XposedBridge.hookMethod(constructor, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!p.hasThrowable()) backgrounds[p.args[1] as View] = Background(p.thisObject)
            }
        })
        try {
            XposedBridge.hookMethod(setter, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (replaying || android.os.Looper.myLooper() !== android.os.Looper.getMainLooper()) return
                    val state = backgrounds[p.args[0] as View] ?: return
                    // Retain exactly what the producer requested, including its temporary dim palette.
                    state.palette = p.args[1] as IntArray
                    state.progress = p.args[2] as Float
                    val percent = percent(SystemUiGlass.config)
                    if (percent == 0) p.args[1] = noColors
                    else if (percent != 100) p.args[2] = strength(state.progress, percent)
                }
            })
        } catch (e: Throwable) {
            registration.unhook()
            throw e
        }
        setColors = setter
        enabledField = enabled
        SystemUiGlass.diagnostic("shade background blend installed")
    }.onFailure { SystemUiGlass.diagnostic("shade background blend contract: ${it.message}") }

    fun status() = "shadeBlend=${backgrounds.size}/${backgrounds.values.count { it.palette != null }}"

    fun refresh() {
        val setter = setColors ?: return
        val enabled = enabledField ?: return
        val percent = percent(SystemUiGlass.config)
        replaying = true
        try {
            for ((view, state) in backgrounds) {
                val palette = state.palette ?: continue
                val owner = state.owner.get() ?: continue
                if (enabled.getBoolean(owner)) {
                    // With an empty palette the native setter clears all modes and adds none.
                    setter.invoke(null, view, if (percent == 0) noColors else palette, strength(state.progress, percent))
                }
            }
        } catch (e: ReflectiveOperationException) {
            SystemUiGlass.diagnostic("shade background blend refresh: ${e.message}")
        } finally {
            replaying = false
        }
    }
}
