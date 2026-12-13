package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Point
import android.os.Looper
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Scale native color publications at their destination, after native state/animation interpolation. */
internal object SystemUiControlBlend {
    private class Palette(var background: ArrayList<Point>, var self: ArrayList<Point>)
    private val controls = WeakHashMap<View, Palette>()
    private val observed = WeakHashMap<View, Boolean>()
    private val indicators = WeakHashMap<View, Boolean>()
    private val attachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            if (SystemUiScope.inControlCenter(v)) bind(v)
        }
        override fun onViewDetachedFromWindow(v: View) = release(v)
    }
    private val originalGlass = WeakHashMap<View, FloatArray>()
    private val scaledGlass = WeakHashMap<View, FloatArray>()
    private val api = View::class.java
    private val list = ArrayList::class.java
    private val int = Int::class.javaPrimitiveType!!
    private lateinit var write: Method
    private lateinit var self: Method
    private lateinit var glass: Method
    private lateinit var read: Method
    private lateinit var readSelf: Method
    private lateinit var radius: Method
    private lateinit var extend: Method
    private var installed = false
    private var replay = false
    private val percent get() = SystemUiShadeBlend.percent(SystemUiGlass.config)

    private fun points(value: Any?): ArrayList<Point> {
        val result = ArrayList<Point>()
        (value as? List<*>)?.forEach { result.add(Point(it as Point)) }
        return result
    }

    private fun color(argb: Int, p: Int): Int =
        (argb and 0xFFFFFF) or ((((argb ushr 24) * p + 50) / 100) shl 24)

    private fun colors(source: ArrayList<Point>, p: Int, selected: Int = 0): ArrayList<Point> {
        if (p == 100 || selected == Int.MAX_VALUE) return source
        val result = ArrayList<Point>(source.size)
        source.forEachIndexed { index, entry ->
            if (index < selected || (selected < 0 && index >= source.size + selected)) result.add(entry)
            else if (p > 0) result.add(Point(color(entry.x, p), entry.y))
        }
        return result
    }

    // GlassToken.fillBlendParams/fillInnerParams/fillGlassAndBionicParams and
    // HWUI applyGlassColorProcess. Keep overall alpha, edge, lights, IOR and press mask.
    private fun token(source: FloatArray, p: Int, selection: SystemUiButtonColors.Glass? = null): FloatArray {
        if (p == 100 || selection?.weight == 1f || source.size != 42 || source.all { it == 0f }) return source
        val removed = (100 - p) * .01f
        // The native animator interpolates these parameters linearly. Remove
        // only the neutral state's contribution, including on a reversed animation.
        fun adjusted(index: Int, neutral: Float): Float {
            val protected = selection?.let { (it.selected[index] - neutral) * it.weight } ?: 0f
            return source[index] - removed * (source[index] - neutral - protected)
        }
        return source.copyOf().also {
            for (index in intArrayOf(4, 6, 7, 10, 14, 15, 16, 34, 36)) it[index] = adjusted(index, 0f)
            for (index in intArrayOf(5, 17, 33)) it[index] = adjusted(index, 1f)
        }
    }

    // With a non-stock lockscreen the shade controller applies a single shared
    // self-blur palette to its own view list instead of fading the container.
    // Scope this to that synchronous call, not to arbitrary self-blurred children.
    private var shadeTargets: List<*>? = null
    private var shadeInput: ArrayList<*>? = null
    private var shadeOutput: ArrayList<Point>? = null

    private fun installShadeSelfBlur(loader: ClassLoader) = runCatching {
        val controller = loader.loadClass("com.miui.systemui.shade.blur.ShadeWindowBlurControllerImpl")
        val apply = SystemUiMemberContract.unique(controller, "applyMiSelfBlurEffect",
            Void.TYPE, List::class.java, Float::class.javaPrimitiveType)
        XposedBridge.hookMethod(apply, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (Looper.getMainLooper().isCurrentThread && (p.args[1] as Float) > 0f &&
                    SystemUiGlass.enabled(SystemUiScope.Mode.SHADE)) shadeTargets = p.args[0] as? List<*>
            }
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!Looper.getMainLooper().isCurrentThread) return
                shadeTargets = null
                shadeInput = null
                shadeOutput = null
            }
        })
        SystemUiGlass.diagnostic("themed lockscreen shade blur bound")
    }.onFailure { SystemUiGlass.diagnostic("lockscreen shade blur: ${it.message}") }

    private fun adjustShadeSelfBlur(args: XC_MethodHook.MethodHookParam) {
        val native = args.args[0] as Int
        if (native > 0) args.args[0] = SystemUiBlurPolicy.scaledRadius(native, SystemUiBlur.fraction(SystemUiGlass.config))
        val strength = percent
        val palette = args.args[1] as? ArrayList<*> ?: return
        if (strength == 100 || palette.isEmpty()) return
        if (shadeInput !== palette) {
            val dim = palette.singleOrNull() as? Point ?: return
            shadeOutput = scaledDim(dim, strength)
            shadeInput = palette
        }
        args.args[1] = shadeOutput
    }

    private fun scaledDim(dim: Point, strength: Int): ArrayList<Point> =
        if (strength == 0) arrayListOf() else arrayListOf(Point(color(dim.x, strength), dim.y))

    fun install(loader: ClassLoader) {
        val hooks = mutableListOf<XC_MethodHook.Unhook>()
        runCatching {
            write = SystemUiMemberContract.unique(api, "setMiBackgroundBlendColors", Void.TYPE, list)
            read = SystemUiMemberContract.unique(api, "getMiBackgroundBlendColors", list)
            val add = SystemUiMemberContract.unique(api, "addMiBackgroundBlendColor", Void.TYPE, int, int)
            val clear = SystemUiMemberContract.unique(api, "clearMiBackgroundBlendColor", Void.TYPE)
            self = SystemUiMemberContract.unique(api, "setMiSelfBlur", Void.TYPE, int, list, int)
            readSelf = SystemUiMemberContract.unique(api, "getMiSelfColorModes", list)
            radius = SystemUiMemberContract.unique(api, "getMiSelfBlurRadius", int)
            extend = SystemUiMemberContract.unique(api, "getMiSelfBlurExtend", int)
            glass = SystemUiMemberContract.unique(api, "setMiGlass", Void.TYPE, FloatArray::class.java)
            fun before(method: Method, callback: (XC_MethodHook.MethodHookParam, View) -> Unit) {
                hooks += XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (!replay && Looper.myLooper() === Looper.getMainLooper()) callback(p, p.thisObject as View)
                    }
                })
            }
            before(glass) { args, v ->
                scaledGlass.remove(v)
                val raw = args.args[0] as? FloatArray
                if (raw?.size == 42) {
                    if (originalGlass[v]?.contentEquals(raw) != true) originalGlass[v] = raw.copyOf()
                    if (SystemUiIslandExpanded.active(v)) {
                        args.args[0] = islandBase(raw)
                    } else if (controls.containsKey(v) && percent != 100) {
                        val adjusted = if (v.isSelected) raw else token(raw, percent, SystemUiButtonColors.lens(v))
                        scaledGlass[v] = adjusted
                        args.args[0] = adjusted
                    }
                } else originalGlass.remove(v)
            }
            before(write) { args, v ->
                val indicator = SystemUiSliderColor.publishBlend(v, args.args[0])
                if (indicator != null) args.args[0] = indicator
                else controls[v]?.let {
                    it.background = points(args.args[0])
                    if (percent != 100) args.args[0] = colors(it.background, percent, SystemUiButtonColors.palette(v))
                }
            }
            before(clear) { _, v -> controls[v]?.background?.clear() }
            before(add) { args, v -> controls[v]?.let {
                val raw = args.args[0] as Int
                it.background.add(Point(raw, args.args[1] as Int))
                if (percent != 100 && SystemUiButtonColors.palette(v) == 0) {
                    if (percent == 0) args.result = null else args.args[0] = color(raw, percent)
                }
            } }
            before(self) { args, v ->
                if (shadeTargets?.contains(v) == true) adjustShadeSelfBlur(args)
                else controls[v]?.let {
                    it.self = points(args.args[1])
                    if (percent != 100 && !v.isSelected) args.args[1] = colors(it.self, percent)
                }
            }
            installed = true
            installShadeSelfBlur(loader)
            SystemUiGlass.diagnostic("control background palette and glass color contracts installed")
        }.onFailure {
            hooks.forEach { hook -> hook.unhook() }
            SystemUiGlass.diagnostic("control background blend: ${it.message}")
        }
    }

    fun observeMaterialBackground(v: View) {
        if (!installed || indicators.containsKey(v)) return
        if (observed.put(v, true) == null) v.addOnAttachStateChangeListener(attachment)
        if (v.isAttachedToWindow && SystemUiScope.inControlCenter(v)) bind(v)
    }

    fun bind(v: View) {
        if (!installed || indicators.containsKey(v) || controls.containsKey(v)) return
        val state = Palette(points(read.invoke(v)), points(readSelf.invoke(v)))
        controls[v] = state
        if (percent != 100) apply(v, state, percent)
    }

    fun preserveIndicator(view: View) {
        if (indicators.put(view, true) == null) release(view)
    }

    fun indicatorCount() = indicators.keys.count { it.isAttachedToWindow }

    fun release(v: View) {
        val state = controls.remove(v) ?: return
        if (percent != 100) apply(v, state, 100)
    }

    fun refresh() {
        controls.forEach { (v, state) -> apply(v, state, percent) }
    }

    fun publishedGlass(v: View, native: FloatArray?) = scaledGlass[v] ?: native
    fun nativeGlassToken(v: View) = originalGlass[v]?.takeUnless { it.all { value -> value == 0f } }

    // BionicsToken.toBionicsParams: keep every colour, alpha, edge and blur
    // parameter. The module supplies refraction, reflection and edge lights.
    private fun islandBase(raw: FloatArray) = raw.copyOf().apply {
        this[32] = 1f
        this[24] = 0f
        this[28] = 0f
        this[29] = 0f
    }

    fun islandOptics(view: View, enabled: Boolean) {
        val original = nativeGlassToken(view) ?: return
        val previous = replay
        replay = true
        try { glass.invoke(view, if (enabled) islandBase(original) else original) }
        finally { replay = previous }
    }

    private fun apply(v: View, state: Palette, p: Int) {
        replay = true
        try {
            if (state.background.isNotEmpty()) write.invoke(v, colors(state.background, p, SystemUiButtonColors.palette(v)))
            if (state.self.isNotEmpty()) self.invoke(v, radius.invoke(v), colors(state.self, if (v.isSelected) 100 else p), extend.invoke(v))
            originalGlass[v]?.let {
                val adjusted = if (v.isSelected) it else token(it, p, SystemUiButtonColors.lens(v))
                if (p == 100) scaledGlass.remove(v) else scaledGlass[v] = adjusted
                glass.invoke(v, adjusted)
            }
        } finally { replay = false }
    }

    fun verify(): Int {
        val dim = Point(0x80334455.toInt(), 9)
        check(scaledDim(dim, 0).isEmpty())
        check(scaledDim(dim, 50).single() == Point(0x40334455, 9))
        check(scaledDim(dim, 100).single() == dim && dim.x == 0x80334455.toInt())
        val palette = arrayListOf(Point(0xC0804020.toInt(), 18))
        val raw = FloatArray(42) { .75f }
        for (p in listOf(0, 50, 100)) {
            val scaled = colors(palette, p)
            if (p == 0) check(scaled.isEmpty()) else check(scaled.single() == Point(color(palette[0].x, p), 18))
            val result = token(raw, p)
            check(result[4] == raw[4] * (p / 100f) && result[5] == 1f + (raw[5] - 1f) * (p / 100f))
            check((18..32).all { result[it] == raw[it] } && raw.all { it == .75f })
        }
        val active = FloatArray(42) { .25f }
        val other = Point(0xA0312030.toInt(), 5)
        val pair = arrayListOf(palette.single(), other)
        for (p in listOf(0, 50, 100)) {
            check(colors(pair, p, 1).first() == pair.first())
            check(colors(pair, p, -1).last() == pair.last())
            check(colors(pair, p, Int.MAX_VALUE) === pair)
            for (weight in listOf(0f, .25f, .5f, .75f, 1f)) {
                val frame = FloatArray(42) { raw[it] * (1f - weight) + active[it] * weight }
                val adjusted = token(frame, p, SystemUiButtonColors.Glass(active, weight))
                val base = token(raw, p)
                check(adjusted.indices.all { kotlin.math.abs(adjusted[it] -
                    (base[it] * (1f - weight) + active[it] * weight)) < .00001f })
            }
        }
        return 21
    }
}
