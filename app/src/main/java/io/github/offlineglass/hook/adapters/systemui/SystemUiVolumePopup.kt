package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.graphics.Outline
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Physical-key dialog only. The embedded control-center panel has a different owner. */
internal object SystemUiVolumePopup {
    private class Metrics(val gap: Int, val radius: Int)
    private val buttons = WeakHashMap<View, Metrics>()
    private var dimensions: List<Method> = emptyList()
    private val ratio = ThreadLocal<Float>()
    private class Request(val args: IntArray, val ratio: Float)
    private val requests = WeakHashMap<View, MutableMap<Method, Request>>()
    private class BlurStep(var target: Int = -1, var pixel: Int = -1, var phase: Int = -1)
    private val blurSteps = WeakHashMap<View, BlurStep>()
    private var replay = false
    private var lastBlur = -1

    fun install(loader: ClassLoader, hooks: MutableList<XC_MethodHook.Unhook>) {
        val res = Class.forName("com.android.systemui.miui.volume.RingerButtonRes", false, loader)
        dimensions = listOf("getWidth", "getHeight", "getButtonRadius").map {
            SystemUiMemberContract.unique(res, it, Int::class.javaPrimitiveType, Context::class.java,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
        }
        val dialog = Class.forName("com.android.systemui.miui.volume.VolumePanelDialogController", false, loader)
        val animate = SystemUiMemberContract.unique(dialog, "setMiBgBlurForExpanded", Void.TYPE,
            View::class.java, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        val handle = XposedBridge.framework().hook(animate)
            .setExceptionMode(io.github.libxposed.api.XposedInterface.ExceptionMode.PASSTHROUGH).intercept { chain ->
                val view = chain.args[0] as? View ?: return@intercept chain.proceed()
                val progress = (chain.args[1] as Float).coerceIn(0f, 1f)
                val target = targetPx()
                val pixel = (target * progress).roundToInt()
                // The vendor reapplies mode, palette and radii on every animator tick.
                // Preserve its endpoint cleanup even when the configured radius is zero.
                val phase = (if ((chain.args[2] as Float) != 0f) 3 else 0) +
                    when (progress) { 0f -> 0; 1f -> 2; else -> 1 }
                val step = if (SystemUiGlass.enabled(SystemUiScope.Mode.POPUP) && SystemUiBlur.activeMaximum > 0)
                    blurSteps.getOrPut(view) { BlurStep() } else null
                if (step != null && progress > 0f && progress < 1f && step.pixel == pixel &&
                    step.phase == phase && step.target == target) return@intercept null
                val previous = ratio.get()
                ratio.set(progress)
                try {
                    chain.proceed().also {
                        if (step != null) { step.pixel = pixel; step.phase = phase; step.target = target }
                    }
                } finally { if (previous == null) ratio.remove() else ratio.set(previous) }
            }
        hooks.add(XC_MethodHook.Unhook { handle.unhook() })
    }

    fun bind(button: View, blur: View?) {
        if (dimensions.size != 3) return
        val values = dimensions.map { it.invoke(null, button.context, false, true) as Int }
        val metrics = Metrics(values[0] - values[1], values[2])
        if (metrics.gap <= 0 || metrics.radius <= 0) return
        buttons[button] = metrics
        if (blur != null && button.parent === blur) {
            buttons[blur] = metrics
            SystemUiShadeOutline.bind(blur, button)
        }
        button.invalidateOutline()
    }

    fun isButton(view: View) = buttons.containsKey(view)

    fun radius(view: View): Float? {
        val native = buttons[view] ?: return null
        val config = SystemUiGlass.config ?: return null
        if (!config.enabled || view.width <= 0 || view.height <= 0) return null
        val half = minOf(view.width, view.height) * .5f
        val collapsed = ((view.width - view.height).toFloat() / native.gap).coerceIn(0f, 1f)
        val scaled = (native.radius * config.systemUiShadeCornerPercent / 100f).coerceIn(0f, half)
        return half + (scaled - half) * collapsed
    }

    fun publish(view: View, source: Outline, out: Outline, rect: android.graphics.Rect): Boolean {
        val radius = radius(view) ?: return false
        if (!source.getRect(rect) || rect.isEmpty) return false
        out.setRoundRect(rect, minOf(radius, minOf(rect.width(), rect.height()) * .5f))
        out.alpha = source.alpha
        return true
    }

    fun targetPx(): Int = (SystemUiBlur.activeMaximum * SystemUiBlur.fraction(SystemUiGlass.config)).roundToInt()

    private fun adjusted(args: IntArray, progress: Float): IntArray {
        if (!SystemUiGlass.enabled(SystemUiScope.Mode.POPUP) || SystemUiBlur.activeMaximum <= 0) return args
        val value = (targetPx() * progress).roundToInt()
        lastBlur = value
        return IntArray(args.size) { if (args[it] > 0) value else 0 }
    }

    fun windowRadius(view: View, method: Method, values: Array<Any?>) {
        if (replay) return
        if (ratio.get() == null) blurSteps.remove(view)
        val args = IntArray(values.size) { values[it] as Int }
        val progress = ratio.get() ?: 1f
        requests.getOrPut(view) { mutableMapOf() }[method] = Request(args, progress)
        val effective = adjusted(args, progress)
        for (i in effective.indices) values[i] = effective[i]
    }

    fun configChanged() {
        blurSteps.clear()
        replay = true
        try {
            requests.forEach { (view, methods) ->
                if (view.isAttachedToWindow) methods.forEach { (method, req) ->
                    method.invoke(view, *adjusted(req.args, req.ratio).toTypedArray())
                }
            }
        } finally { replay = false }
        buttons.keys.forEach { it.invalidateOutline(); it.invalidate() }
    }

    fun status() = "popupBlur=${lastBlur}/${targetPx()} popupShape=" + buttons.keys
        .filter { it.isShown && it.width > 0 }.map { "${it.width}x${it.height}/${radius(it)?.roundToInt()}" }.distinct().joinToString(",")
}

