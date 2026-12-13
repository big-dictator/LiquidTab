package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.view.View
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** MIUI shade provider only. Ratios, blend, PassBlur scheduling and animation stay native. */
internal object SystemUiBlur {
    const val REPORT = "systemui_native_blur_report"
    private const val STATUS = "systemui_native_blur_status"
    private class State(owner: Any, view: View, val method: Method, val original: IntArray) {
        val owner = WeakReference(owner)
        val view = WeakReference(view)
    }
    private val states = WeakHashMap<Any, State>()
    private var blurRatio: java.lang.reflect.Field? = null
    private var glassRatio: java.lang.reflect.Field? = null
    private class PanelSources(control: View, combined: View, notification: View?) {
        val control = WeakReference(control)
        val combined = WeakReference(combined)
        val notification = WeakReference(notification)
    }
    private val panelSources = WeakHashMap<Any, PanelSources>()
    private val providerEnabled = WeakHashMap<View, Boolean>()
    var providerGeneration = 0L
        private set

    fun panelSource(root: View, previous: View?, notification: Boolean): View? {
        fun eligible(view: View?) = view != null && view.isAttachedToWindow &&
            view.rootView === root && providerEnabled[view] == true
        if (eligible(previous)) return previous
        for (pair in panelSources.values) {
            val local = if (notification) pair.notification else pair.control
            local.get()?.takeIf(::eligible)?.let { return it }
            pair.combined.get()?.takeIf(::eligible)?.let { return it }
        }
        return null
    }
    private val reporter by lazy { Executors.newSingleThreadExecutor { Thread(it, "LiquidTab-SystemUiStatus").apply { isDaemon = true } } }
    // Keep the native request, including the transient notification window's initial scale,
    // so config changes can be replayed without accumulating scale or restarting SystemUI.
    private val nativeScales = WeakHashMap<View, Float>()
    private class MirrorRadius(val setter: Method, val radii: IntArray)
    private val mirrorRadii = WeakHashMap<View, MirrorRadius?>()
    private var scaleSetter: Method? = null
    private var reported = -1
    val activeMaximum: Int get() = reported.coerceAtLeast(0)
    fun statusPreferences(context: Context) = context.getSharedPreferences(STATUS, Context.MODE_PRIVATE)
    fun nativeMaximum(context: Context): Int = statusPreferences(context).getInt("maximum", 0)

    fun receiveReport(context: Context, extras: Bundle?): Bundle {
        val uid = Binder.getCallingUid()
        // HyperOS can assign SystemUI its own shared UID. Verify the native
        // package and its system-app flag instead of assuming a numeric UID.
        val accepted = runCatching {
            val app = context.packageManager.getApplicationInfo("com.android.systemui", 0)
            val systemFlags = android.content.pm.ApplicationInfo.FLAG_SYSTEM or
                android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
            app.uid == uid && (app.flags and systemFlags) != 0
        }.getOrDefault(false)
        val value = extras?.getInt("maximum", 0) ?: 0
        if (accepted && value in 1..10000) context.getSharedPreferences(STATUS, Context.MODE_PRIVATE)
            .edit().putInt("maximum", value).apply()
        return Bundle().apply { putBoolean("accepted", accepted && value in 1..10000) }
    }

    fun install(loader: ClassLoader) = runCatching {
        val owner = Class.forName("com.miui.systemui.shade.blur.ShadeBlendBlurControllerImpl\$BlurProvider", false, loader)
        val viewField = owner.getDeclaredField("view").apply { isAccessible = true; require(type == View::class.java) }
        runCatching {
            val controller = loader.loadClass("com.miui.systemui.shade.blur.ShadeBlendBlurControllerImpl")
            fun provider(name: String) = controller.getDeclaredField(name).apply {
                require(type == owner); isAccessible = true
            }
            val control = provider("controlCenterBlurProvider")
            val combined = provider("combinedBlurProvider")
            val notification = runCatching { provider("notificationBlurProvider") }
                .onFailure { SystemUiGlass.diagnostic("notification backdrop provider: ${it.message}") }.getOrNull()
            val enabled = owner.getDeclaredField("enabled").apply {
                require(type == Boolean::class.javaPrimitiveType); isAccessible = true
            }
            val start = SystemUiMemberContract.unique(controller, "start", Void.TYPE)
            val enable = SystemUiMemberContract.unique(owner, "setEnabled", Void.TYPE, Boolean::class.javaPrimitiveType)
            XposedBridge.hookMethod(enable, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    val view = viewField.get(p.thisObject) as? View ?: return
                    val value = enabled.getBoolean(p.thisObject)
                    if (providerEnabled.put(view, value) != value) providerGeneration++
                }
            })
            XposedBridge.hookMethod(start, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable()) return
                    fun source(field: java.lang.reflect.Field): View? {
                        val provider = field.get(p.thisObject) ?: return null
                        val view = viewField.get(provider) as? View ?: return null
                        providerEnabled[view] = enabled.getBoolean(provider)
                        return view
                    }
                    val panel = source(control) ?: return
                    val window = source(combined) ?: return
                    panelSources[p.thisObject] = PanelSources(panel, window, notification?.let(::source))
                    providerGeneration++
                }
            })
        }.onFailure { SystemUiGlass.diagnostic("primary panel backdrop contract: ${it.message}") }
        listOf("maxRadius", "maxGlassSmallBlurRadius", "maxGlassBigBlurRadius").forEach {
            require(owner.getDeclaredField(it).type == Int::class.javaPrimitiveType)
        }
        fun ratio(name: String) = owner.getDeclaredField(name).apply {
            require(type == Float::class.javaPrimitiveType)
            isAccessible = true
        }
        blurRatio = ratio("blurRatio")
        glassRatio = ratio("glassBlurRatio")
        val update = SystemUiMemberContract.unique(owner, "updateMaxRadius", Void.TYPE,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        XposedBridge.hookMethod(update, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val view = viewField.get(p.thisObject) as? View ?: return
                val original = IntArray(3) { (p.args[it] as Int).coerceAtLeast(0) }
                states[p.thisObject] = State(p.thisObject, view, update, original)
                val fraction = fraction(SystemUiGlass.config)
                repeat(3) { p.args[it] = SystemUiBlurPolicy.scaledRadius(original[it], fraction) }
                if (original[0] > 0 && original[0] != reported) {
                    reported = original[0]
                    SystemUiGlass.nativeBlurMaximumChanged()
                    SystemUiGlass.diagnostic("MIUI native blur maximum=${original[0]} px; glass=${original[1]},${original[2]}; fraction=$fraction")
                    val context = view.context.applicationContext
                    reporter.execute {
                        runCatching { context.contentResolver.call(ConfigContract.URI, REPORT, null,
                            Bundle().apply { putInt("maximum", original[0]) }) }
                            .onFailure { SystemUiGlass.diagnostic("MIUI blur status: ${it.javaClass.simpleName}") }
                    }
                }
            }
        })
        runCatching {
            SystemUiMemberContract.unique(owner, "setBlurRatio", Void.TYPE, Float::class.javaPrimitiveType)
            val setter = SystemUiMemberContract.unique(View::class.java, "setMiBackgroundBlurScaleRatio",
                Void.TYPE, Float::class.javaPrimitiveType)
            XposedBridge.hookAllConstructors(owner, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!p.hasThrowable()) (viewField.get(p.thisObject) as? View)?.let { nativeScales.putIfAbsent(it, 0f) }
                }
            })
            XposedBridge.hookMethod(setter, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val view = p.thisObject as View
                    if (!nativeScales.containsKey(view)) return
                    val original = p.args[0] as Float
                    nativeScales[view] = original
                    val config = SystemUiGlass.config
                    if (config?.enabled != true || !config.usesShadeLiquidGlass) return
                    val modal = if (modalInputs.isEmpty()) null else modalInputs[view]
                    val requested = modal?.input?.scale(original, modal.initialScale) ?: original
                    val percent = scalePercent(config)
                    if (modal != null || percent != 100) p.args[0] = requested * (percent / 100f)
                }
            })
            scaleSetter = setter
        }.onFailure { SystemUiGlass.diagnostic("shade background scale contract: ${it.message}") }
        SystemUiGlass.diagnostic("MIUI shade blur provider contract installed")
    }.onFailure { SystemUiGlass.diagnostic("MIUI shade blur contract: ${it.javaClass.simpleName}") }

    fun bindMirror(holder: Class<*>, provider: java.lang.reflect.Field, loader: ClassLoader,
        handles: MutableList<XC_MethodHook.Unhook>) = runCatching {
        val style = Class.forName("miui.systemui.util.MiBackgroundStyle", false, loader)
        val int = Int::class.javaPrimitiveType
        val radius = SystemUiMemberContract.unique(style, "setBackgroundBlurRadius", Void.TYPE, View::class.java, int, int, int)
        require(java.lang.reflect.Modifier.isStatic(radius.modifiers))
        val update = SystemUiMemberContract.unique(holder, "updateBlendBlur", Void.TYPE, Boolean::class.javaPrimitiveType)
        handles.add(XposedBridge.hookMethod(update, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val view = provider.get(p.thisObject) as? View ?: return
                if (!mirrorRadii.containsKey(view)) mirrorRadii[view] = null
                nativeScales.putIfAbsent(view, 0f)
            }
        }))
        handles.add(XposedBridge.hookMethod(radius, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val view = p.args[0] as? View ?: return
                if (!mirrorRadii.containsKey(view)) return
                val raw = IntArray(3) { p.args[it + 1] as Int }
                mirrorRadii[view] = MirrorRadius(radius, raw)
                val fraction = fraction(SystemUiGlass.config)
                if (fraction != 1f) repeat(3) { p.args[it + 1] = SystemUiBlurPolicy.scaledRadius(raw[it], fraction) }
            }
        }))
    }.onFailure { SystemUiGlass.diagnostic("brightness mirror provider contract: ${it.message}") }

    fun fraction(config: GlassConfig?): Float =
        config?.takeIf { it.enabled && it.usesShadeLiquidGlass }?.systemUiBlurFraction ?: 1f

    fun scalePercent(config: GlassConfig?): Int =
        config?.takeIf { it.enabled && it.usesShadeLiquidGlass }?.systemUiShadeBackgroundScalePercent ?: 100

    private val scaleGetter by lazy {
        SystemUiMemberContract.unique(View::class.java, "getMiBackgroundBlurScaleRatio", Float::class.javaPrimitiveType)
    }

    private class ModalInput(val input: SystemUiBlurPolicy.NotificationInput?, val initialScale: Float, val progress: Float) {
        var background: Method? = null
        var glass: Method? = null
        val original = IntArray(3)
        val effective = IntArray(3)

        fun adjust(args: Array<Any?>, settings: GlassConfig?) {
            val enabled = settings?.enabled == true && settings.usesShadeLiquidGlass
            val fraction = fraction(settings)
            for (i in args.indices) {
                val channel = if (args.size == 1) 0 else i + 1
                val raw = args[i] as Int
                original[channel] = raw
                // A cold shade may still be publishing its provider. In that case
                // use this window's incoming radius with the configured fraction.
                val value = if (!enabled) raw else input?.radius(channel, raw, fraction, progress)
                    ?: SystemUiBlurPolicy.scaledRadius(raw, fraction)
                effective[channel] = value
                if (raw != value) args[i] = value
            }
        }
    }
    private val modalInputs = WeakHashMap<View, ModalInput>()
    private val modalDetach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = endNotificationModal(v)
    }

    /** Called once during show, before the original notification panel fades out. */
    private fun notificationInput(row: View): SystemUiBlurPolicy.NotificationInput? {
        val view = panelSource(row.rootView, null, notification = true) ?: return null
        val state = states.values.singleOrNull { it.view.get() === view } ?: return null
        val owner = state.owner.get() ?: return null
        val blur = blurRatio?.getFloat(owner) ?: return null
        val glass = glassRatio?.getFloat(owner) ?: return null
        if (!blur.isFinite() || blur <= 0f || !glass.isFinite() || glass < 0f) return null
        val raw = state.original
        return SystemUiBlurPolicy.NotificationInput(raw[0], raw[1], raw[2], blur, glass,
            nativeScales[view] ?: return null)
    }

    fun beginNotificationModal(root: View, row: View, progress: Float) {
        if (!root.isAttachedToWindow || !row.isAttachedToWindow || row.rootView === root.rootView ||
            row.display?.displayId != root.display?.displayId || !progress.isFinite() || progress <= 0f) return
        val previous = modalInputs[root]
        val input = previous?.input ?: notificationInput(row)
        val initial = previous?.initialScale ?: runCatching { scaleGetter.invoke(root) as Float }
            .onFailure { SystemUiGlass.diagnostic("notification modal scale: ${it.message}") }.getOrDefault(0f)
        modalInputs[root] = ModalInput(input, initial, progress)
        if (previous == null) root.addOnAttachStateChangeListener(modalDetach)
        // setBlurRatio precedes show(), so bring the initial scale onto the same
        // path as the following native animation ticks before the first draw.
        if (previous == null && initial > 0f) {
            val setter = scaleSetter ?: return
            nativeScales[root] = initial
            setter.invoke(root, initial)
        }
    }

    fun modalRadius(view: View, method: Method, args: Array<Any?>) {
        val state = modalInputs[view] ?: return
        if (args.size == 1) state.background = method else state.glass = method
        state.adjust(args, SystemUiGlass.config)
    }

    fun endNotificationModal(root: View) {
        if (modalInputs.remove(root) == null) return
        root.removeOnAttachStateChangeListener(modalDetach)
        val raw = nativeScales.remove(root) ?: return
        runCatching { scaleSetter?.invoke(root, raw) }
            .onFailure { SystemUiGlass.diagnostic("modal scale restore: ${it.message}") }
    }

    fun modalStatus() = modalInputs.values.joinToString { state ->
        "${if (state.input != null) "panel" else "local"}:${state.original.joinToString("/")}->${state.effective.joinToString("/")}"
    }
    fun debugScales(): String = runCatching {
        nativeScales.entries.joinToString(",") { (view, raw) -> "$raw/${scaleGetter.invoke(view)}" }
    }.getOrDefault("unavailable")

    fun refreshScale() {
        val setter = scaleSetter ?: return
        for ((view, native) in nativeScales.toMap()) {
            runCatching { setter.invoke(view, native) }
                .onFailure { SystemUiGlass.diagnostic("shade background scale refresh: ${it.message}") }
        }
    }

    fun configure() {
        refreshNotificationModals()
        mirrorRadii.toMap().forEach { (view, state) ->
            if (state != null && view.isAttachedToWindow) runCatching {
                state.setter.invoke(null, view, *state.radii.toTypedArray())
            }.onFailure { SystemUiGlass.diagnostic("brightness mirror blur refresh: ${it.message}") }
        }
        states.values.toList().forEach { state ->
            val owner = state.owner.get() ?: return@forEach
            runCatching { state.method.invoke(owner, *state.original.toTypedArray()) }
                .onSuccess {
                    val fraction = fraction(SystemUiGlass.config)
                    SystemUiGlass.diagnostic("MIUI blur limit fraction=$fraction; maxima=" + state.original.joinToString(",") { SystemUiBlurPolicy.scaledRadius(it, fraction).toString() })
                }
                .onFailure { SystemUiGlass.diagnostic("MIUI blur update: ${it.javaClass.simpleName}") }
        }
    }

    fun refreshNotificationModals() {
        modalInputs.forEach { (view, state) ->
            if (view.isAttachedToWindow) runCatching {
                state.background?.invoke(view, state.original[0])
                state.glass?.invoke(view, state.original[1], state.original[2])
            }.onFailure { SystemUiGlass.diagnostic("modal blur refresh: ${it.message}") }
        }
    }

    fun verifyNotificationBlur(): Int {
        val enabled = GlassConfig(systemUiShadeEnabled = true, systemUiGlassEnabled = false, systemUiBlurFraction = 30f / 130)
        val state = ModalInput(SystemUiBlurPolicy.NotificationInput(130, 47, 591, 1f, 1f, 0f), .075f, 1f)
        val native = intArrayOf(130, 130, 130)
        var cases = 0
        fun verify(request: ModalInput, config: GlassConfig, expected: IntArray) {
            val background = arrayOf<Any?>(native[0])
            val glass = arrayOf<Any?>(native[1], native[2])
            request.adjust(background, config)
            request.adjust(glass, config)
            check(background[0] == expected[0] && glass[0] == expected[1] && glass[1] == expected[2])
            check(request.original.contentEquals(native))
            cases++
        }
        verify(state, enabled, intArrayOf(30, 11, 136))
        verify(state, enabled.copy(systemUiBlurFraction = 0f), IntArray(3))
        verify(state, enabled.copy(enabled = false), native)
        verify(state, enabled.copy(systemUiShadeEnabled = false, systemUiGlassEnabled = true), native)
        verify(state, enabled.copy(systemUiShadeSoftGlass = true), native)
        verify(state, enabled, intArrayOf(30, 11, 136))
        verify(ModalInput(null, .075f, 1f), enabled, intArrayOf(30, 30, 30))
        return cases
    }

}
