package io.github.offlineglass.hook.adapters.systemui

import android.os.Looper
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Method
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap

/** QS publishes the selected palette separately, even on intermediate animation frames. */
internal object SystemUiButtonColors {
    class Glass(val selected: FloatArray, val weight: Float)
    // Positive count protects the leading entries, negative count the trailing entries.
    private val palettes = WeakHashMap<View, Int>()
    private val lenses = WeakHashMap<View, Glass>()
    var selectedSurfaceTint: Int? = null
        private set
    fun palette(view: View) = palettes[view] ?: if (view.isSelected) Int.MAX_VALUE else 0
    fun lens(view: View) = lenses[view]

    fun install(loader: ClassLoader, handles: MutableList<XC_MethodHook.Unhook>) {
        val installed = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            fun type(name: String) = Class.forName(name, false, loader)
            val styles = type("miui.systemui.util.MiBackgroundStyle")
            val colors = type("miui.systemui.util.MiuiColorBlendToken")
            val compat = type("miui.systemui.util.MiBlurCompat")
            val on = colors.getDeclaredMethod("getCC_TILE_ON_BLEND_COLORS")
            val detail = SystemUiMemberContract.unique(colors, "getCC_BRIGHTNESS_PANEL_ACTIVE_BIONICS_COLORS", on.returnType)
            val active = styles.getDeclaredMethod("getACTIVATED_GLASS_TOKEN")
            val floats = SystemUiMemberContract.unique(active.returnType, "getToBionicsParams", FloatArray::class.java)
            val instance = colors.getField("INSTANCE").get(null)
            val selectedColors = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
            // modeAware returns a different singleton after switching material modes.
            for (getter in listOf(on, detail)) {
                getter.invoke(instance)?.let(selectedColors::add)
                installed += XposedBridge.hookMethod(getter, object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        if (Looper.myLooper() === Looper.getMainLooper()) p.result?.let(selectedColors::add)
                    }
                })
            }
            val selectedLens = active.invoke(styles.getField("INSTANCE").get(null))
            val params = (floats.invoke(selectedLens) as FloatArray).copyOf()
            require(params.size == 42)
            val entries = on.returnType.getField("colors").apply { require(type == IntArray::class.java) }
            runCatching {
                val blendModes = on.returnType.getField("blendModes").apply { require(type == IntArray::class.java) }
                fun palette(token: Any): ArrayList<android.graphics.Point> {
                    val modes = blendModes.get(token) as IntArray
                    val values = entries.get(token) as IntArray
                    require(modes.size == values.size && modes.isNotEmpty())
                    return ArrayList(modes.indices.map { android.graphics.Point(values[it], modes[it]) })
                }
                val modeType = type("miuix.theme.token.BlendModeToken")
                val sourceOver = modeType.getField("value").getInt(modeType.getField("SRC_OVER").get(null))
                val selected = palette(on.invoke(instance))
                selectedSurfaceTint = selected.singleOrNull { it.y == sourceOver }?.x
                // Match the active progress palettes published by the toggle
                // holder, expanded brightness and the volume column resource.
                val active = listOf("getCC_SLIDER_BLEND_COLORS_CLASSIC", "getCC_SLIDER_GLASS_BLEND_COLORS",
                    "getCC_DETAIL_PANEL_SLIDER_BLEND_COLORS_CLASSIC", "getCC_BRIGHTNESS_PANEL_ACTIVE_BIONICS_COLORS",
                    "getVC_PROGRESS", "getVC_PROGRESS_GLASS", "getVC_PROGRESS_CC", "getVC_PROGRESS_CC_GLASS",
                    "getVC_PROGRESS_CC_MAIN", "getVC_PROGRESS_CC_MAIN_GLASS", "getVC_PROGRESS_EXPANDED",
                    "getVC_PROGRESS_EXPANDED_GLASS").mapNotNull { semantic ->
                    runCatching { palette(SystemUiMemberContract.unique(colors, semantic, on.returnType).invoke(instance)) }
                        .getOrNull()
                }.toSet()
                SystemUiSliderColor.configurePalette(selected, active + setOf(selected))
            }.onFailure { SystemUiGlass.diagnostic("selected tint overlay: ${it.javaClass.simpleName}") }
            val v = View::class.java
            val c = on.returnType
            val g = active.returnType
            val f = Float::class.javaPrimitiveType!!
            val b = Boolean::class.javaPrimitiveType!!
            fun before(method: Method, action: (View, Array<Any?>) -> Unit) {
                installed += XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (Looper.myLooper() === Looper.getMainLooper()) action(p.args[0] as View, p.args)
                    }
                })
            }
            fun palette(view: View, count: Int) {
                if (count == 0) palettes.remove(view) else palettes[view] = count
            }
            before(SystemUiMemberContract.unique(compat, "setMiBackgroundBlendColors", Void.TYPE, v, c)) { view, a ->
                palette(view, if (a[1] in selectedColors) Int.MAX_VALUE else 0)
            }
            before(SystemUiMemberContract.unique(compat, "setMiBackgroundBlendColors", Void.TYPE, v, c, c, f, b)) { view, a ->
                val progress = a[3] as Float
                val from = a[1] in selectedColors && 1f - progress >= .01f
                val to = a[2] in selectedColors && progress >= .01f
                val count = when {
                    from && to -> Int.MAX_VALUE
                    from || to -> {
                        val n = (entries.get(if (from) a[1] else a[2]) as IntArray).size
                        if (to == a[4] as Boolean) n else -n
                    }
                    else -> 0
                }
                palette(view, count)
            }
            fun glass(view: View, weight: Float) {
                if (weight <= 0f) lenses.remove(view)
                else if (lenses[view]?.weight != weight) lenses[view] = Glass(params, weight.coerceAtMost(1f))
            }
            before(SystemUiMemberContract.unique(styles, "setMiBackgroundStyle", Void.TYPE, v, c, g)) { view, a ->
                glass(view, if (a[2] === selectedLens) 1f else 0f)
            }
            before(SystemUiMemberContract.unique(styles, "setMiBackgroundStyle", Void.TYPE, v, c, c, f, g, g, f, b, b, f,
                type("miui.systemui.util.LightParams"))) { view, a ->
                val p = a[6] as Float
                glass(view, (if (a[4] === selectedLens) 1f - p else 0f) + (if (a[5] === selectedLens) p else 0f))
            }
            handles.addAll(installed)
            SystemUiGlass.diagnostic("native selected button colors bound")
        }.onFailure {
            installed.forEach { hook -> hook.unhook() }
            SystemUiGlass.diagnostic("selected button color contract: ${it.message}")
        }
    }
}
