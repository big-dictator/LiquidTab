package io.github.offlineglass.hook.adapters.personalassistant

import android.view.View
import android.view.Window
import android.view.SurfaceControl
import android.os.SystemClock
import android.util.Log
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal class AssistantBackdropInput(
    private val isContainer: (View) -> Boolean,
    private val liquidEnabled: () -> Boolean,
    private val pagePercent: () -> Int,
    private val pageEnabled: () -> Boolean,
    private val scalePercent: () -> Int,
) {
    private val int = Int::class.javaPrimitiveType!!
    private var radius: java.lang.reflect.Method? = null
    private val pageRadii = WeakHashMap<View, Int>()
    private val containerRadii = WeakHashMap<View, Int>()
    private val windowRadii = WeakHashMap<Window, Int>()
    private var writeWindowRadius: java.lang.reflect.Method? = null
    private val viewScales = WeakHashMap<View, Float>()
    private val windowScales = WeakHashMap<Window, Float>()
    private var writeViewScale: java.lang.reflect.Method? = null
    private var readViewScale: java.lang.reflect.Method? = null
    private var writeWindowScale: java.lang.reflect.Method? = null
    private var scaleWindow: Window? = null
    class WidgetScale(val view: Float?, val window: Float?)
    private var heldScale: WidgetScale? = null
    private var holdUntil = 0L

    fun captureWidgetScale(host: View): WidgetScale {
        val decor = host.rootView
        val native = viewScales[decor] ?: (readViewScale?.invoke(decor) as? Float)
        val window = windowScales.entries.firstOrNull { it.key.peekDecorView() === decor }?.value
        if (android.os.Trace.isEnabled()) {
            android.os.Trace.setCounter("LiquidTab Assistant desktop scale percent", scalePercent().toLong())
            window?.let { android.os.Trace.setCounter("LiquidTab Assistant window zoom per mille", (scaled(it) * 1000).roundToInt().toLong()) }
            native?.let { android.os.Trace.setCounter("LiquidTab Assistant view zoom per mille", (scaled(it) * 1000).roundToInt().toLong()) }
        }
        return WidgetScale(native, window)
    }

    fun hold(scale: WidgetScale, durationMs: Long) {
        heldScale = scale
        holdUntil = SystemClock.uptimeMillis() + durationMs
    }

    fun release(scale: WidgetScale?) {
        if (heldScale === scale) heldScale = null
    }

    private fun activeScale(): WidgetScale? =
        heldScale?.takeIf { pageEnabled() && SystemClock.uptimeMillis() < holdUntil }
    // MIUI expresses this backdrop zoom as an offset, with zero at rest.
    private fun scaled(native: Float) = when (val percent = scalePercent()) {
        100 -> native
        0 -> 0f
        else -> native * (percent / 100f)
    }

    private var replaying = false

    fun install(loader: ClassLoader) {
        runCatching { installViewRadius() }
            .onFailure { Log.w("LiquidTabAssistant", "Overlay view blur radius unavailable", it) }
        runCatching { installWindowRadius(loader) }
            .onFailure { Log.w("LiquidTabAssistant", "Overlay window blur radius unavailable", it) }
        runCatching { installViewScale() }
            .onFailure { Log.w("LiquidTabAssistant", "Overlay view backdrop scale unavailable", it) }
        runCatching { installWindowScale(loader) }
            .onFailure { Log.w("LiquidTabAssistant", "Overlay window backdrop scale unavailable", it) }
    }

    private fun installViewScale() {
        val setter = View::class.java.getMethod("setMiBackgroundBlurScaleRatio", Float::class.javaPrimitiveType)
        require(setter.returnType == Void.TYPE && !Modifier.isStatic(setter.modifiers))
        XposedBridge.hookMethod(setter, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (replaying || !AssistantGlass.onMain()) return
                val view = p.thisObject as View
                if (view !== view.rootView || !AssistantGlass.inOverlay(view)) return
                val native = p.args[0] as Float
                viewScales[view] = native
                p.args[0] = scaled(activeScale()?.view ?: native)
            }
        })
        writeViewScale = setter
        readViewScale = runCatching { View::class.java.getMethod("getMiBackgroundBlurScaleRatio").also {
            require(it.returnType == Float::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers))
        } }.getOrNull()
    }

    private fun installWindowScale(loader: ClassLoader) {
        val util = Class.forName("${AssistantGlass.PACKAGE}.device.WindowBlurBlendColorUtil", false, loader)
        val direct = util.getMethod("setWindowBlurRadiusAndScaleRatio", Window::class.java, Float::class.javaPrimitiveType)
        val blend = util.getDeclaredMethod("applyBlendLayer", Window::class.java, ArrayList::class.java, Boolean::class.javaPrimitiveType)
        val write = SurfaceControl.Transaction::class.java.getMethod("setBlurScaleRatio", SurfaceControl::class.java, Float::class.javaPrimitiveType)
        require(listOf(direct, blend).all { Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE })
        require(!Modifier.isStatic(write.modifiers) && write.returnType == SurfaceControl.Transaction::class.java)
        val framework = XposedBridge.framework()
        // Both native producers resolve the passed window's surface and submit the scale synchronously.
        // Keep the native blend modes, colors and blur radius in their original transaction.
        for (writer in listOf(direct, blend)) {
            framework.hook(writer).intercept { chain ->
                if (replaying || !AssistantGlass.onMain()) return@intercept chain.proceed()
                val previous = scaleWindow
                val window = chain.getArg(0) as? Window
                scaleWindow = window?.takeIf { it.peekDecorView()?.let(AssistantGlass::inOverlay) == true }
                try { chain.proceed() } finally { scaleWindow = previous }
            }
        }
        XposedBridge.hookMethod(write, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (!AssistantGlass.onMain()) return
                val window = scaleWindow ?: return
                val native = p.args[1] as Float
                windowScales[window] = native
                p.args[1] = scaled(activeScale()?.window ?: native)
            }
        })
        writeWindowScale = direct
    }

    fun refreshScale() = replay {
        viewScales.forEach { (view, native) ->
            if (AssistantGlass.inOverlay(view)) writeViewScale?.invoke(view, scaled(activeScale()?.view ?: native))
        }
        windowScales.forEach { (window, native) ->
            if (window.peekDecorView()?.let(AssistantGlass::inOverlay) == true)
                writeWindowScale?.invoke(null, window, scaled(activeScale()?.window ?: native))
        }
    }

    private fun installViewRadius() {
        val setter = View::class.java.getMethod("setMiBackgroundBlurRadius", int)
        require(setter.returnType == Void.TYPE)
        XposedBridge.hookMethod(setter, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (replaying || !AssistantGlass.onMain()) return
                val view = p.thisObject as View
                if (!AssistantGlass.inOverlay(view)) return
                val original = p.args[0] as Int
                if (view === view.rootView) {
                    pageRadii[view] = original
                    p.args[0] = pageRadius(original)
                } else if (isContainer(view)) {
                    containerRadii[view] = original
                    p.args[0] = containerRadius(original)
                }
            }
        })
        radius = setter
    }

    private fun installWindowRadius(loader: ClassLoader) {
        val windowBlur = Class.forName("${AssistantGlass.PACKAGE}.device.WindowBlurBlendColorUtil", false, loader)
            .getMethod("setWindowBlurRadius", Window::class.java, int)
        require(windowBlur.returnType == Void.TYPE && Modifier.isStatic(windowBlur.modifiers))
        XposedBridge.hookMethod(windowBlur, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (replaying || !AssistantGlass.onMain()) return
                val window = p.args[0] as? Window ?: return
                if (!AssistantGlass.inOverlay(window.peekDecorView() ?: return)) return
                val original = p.args[1] as Int
                windowRadii[window] = original
                p.args[1] = pageRadius(original)
            }
        })
        writeWindowRadius = windowBlur
    }

    fun refreshPage() = replay {
        pageRadii.forEach { (view, native) ->
            if (AssistantGlass.inOverlay(view)) radius?.invoke(view, pageRadius(native))
        }
        windowRadii.forEach { (window, native) ->
            if (window.peekDecorView()?.let(AssistantGlass::inOverlay) == true) {
                writeWindowRadius?.invoke(null, window, pageRadius(native))
            }
        }
    }

    fun refreshContainers() = replay {
        containerRadii.forEach { (view, native) ->
            if (AssistantGlass.inOverlay(view)) radius?.invoke(view, containerRadius(native))
        }
    }

    private inline fun replay(block: () -> Unit) {
        replaying = true
        try {
            block()
        } finally {
            replaying = false
        }
    }

    // The native page request already includes swipe progress and the device-specific maximum.
    private fun pageRadius(native: Int): Int {
        val percent = pagePercent()
        return if (percent == 100 || native <= 0) native else (native * (percent / 100f)).roundToInt()
    }

    // Only the widget sampling containers need a pass-through input for their own glass filter.
    private fun containerRadius(native: Int) = if (liquidEnabled() && native > 0) 1 else native
}
