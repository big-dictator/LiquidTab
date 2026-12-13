package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.View
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.InvocationTargetException

/** Keep MIUI's header fade on the destination canvas so children can still sample its backdrop. */
internal object SystemUiShadeHeader {
    private var centerDraws = 0L
    private var notificationDraws = 0L
    val draws get() = "$centerDraws/$notificationDraws"

    fun install(loader: ClassLoader) = runCatching {
        val owner = Class.forName("com.miui.systemui.shade.header.ShadeHeaderClipController", false, loader)
        val parent = Class.forName("com.miui.interfaces.shade.DrawChildParent", false, loader)
        val center = Class.forName("com.miui.systemui.controlcenter.container.ControlCenterContainer", false, loader)
        require(parent.isInterface && parent.isAssignableFrom(center))
        val draw = SystemUiMemberContract.unique(owner, "drawChild", Boolean::class.javaPrimitiveType,
            parent, Canvas::class.java, View::class.java, Long::class.javaPrimitiveType)
        val superDraw = SystemUiMemberContract.unique(parent, "superDrawChild", Boolean::class.javaPrimitiveType,
            Canvas::class.java, View::class.java, Long::class.javaPrimitiveType)
        val getView = SystemUiMemberContract.unique(parent, "getView", View::class.java)
        val gradient = SystemUiMemberContract.unique(owner, "getUseGradientBlur", Boolean::class.javaPrimitiveType)
        val ratio = owner.getField("clipRatio")
        val value = SystemUiMemberContract.unique(ratio.type, "getValue", Any::class.java)
        val heightAnimator = owner.getField("heightAnimator")
        val animator = heightAnimator.type.getField("animator")
        val state = animator.type.getField("state").also { require(it.type == ratio.type) }
        val gradientPaint = owner.getField("gradientPaint").also { require(it.type == Paint::class.java) }
        val clipPaint = owner.getField("clipPaint").also { require(it.type == Paint::class.java) }
        val gradientPercent = owner.getField("headerGradientHeight").getInt(null)
        val mask = RuntimeShader(MASK)
        val solid = LinearGradient(0f, 0f, 0f, 1f, Color.WHITE, Color.WHITE, Shader.TileMode.CLAMP)
        var lastInput: Shader? = null
        var lastHeight = -1f
        var lastWidth = -1
        var lastAlpha = -1
        XposedBridge.hookMethod(draw, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val config = SystemUiGlass.config ?: return
                if (!config.enabled || !config.usesShadeLiquidGlass) return
                val canvas = p.args[1] as Canvas
                val child = p.args[2] as View
                if (!canvas.isHardwareAccelerated || SystemUiScope.mode(child) != SystemUiScope.Mode.SHADE) return
                if ((value.invoke(ratio.get(p.thisObject)) as Number).toFloat() == 0f) return
                val host = getView.invoke(p.args[0]) as? View ?: return
                val gradientEnabled = gradient.invoke(p.thisObject) == true
                val paint = (if (gradientEnabled) gradientPaint else clipPaint).get(p.thisObject) as Paint
                val animatedHeight = value.invoke(state.get(animator.get(heightAnimator.get(p.thisObject)))) as Number
                val height = animatedHeight.toFloat() * (if (gradientEnabled) gradientPercent / 100f else 1f)
                val save = canvas.save()
                try {
                    if (height > 0f && paint.alpha > 0) {
                        val input = paint.shader ?: solid
                        if (input !== lastInput) {
                            mask.setInputShader("header", input)
                            lastInput = input
                        }
                        if (height != lastHeight || host.width != lastWidth || paint.alpha != lastAlpha) {
                            mask.setFloatUniform("edge", host.width.toFloat(), height, paint.alpha / 255f)
                            lastHeight = height
                            lastWidth = host.width
                            lastAlpha = paint.alpha
                        }
                        // One draw keeps the backdrop filter's coordinate origin continuous
                        // for a card straddling the animated bottom of the header.
                        canvas.clipShader(mask)
                    }
                    p.result = superDraw.invoke(p.args[0], canvas, child, p.args[3])
                    if (io.github.offlineglass.BuildConfig.DEBUG) {
                        if (center.isInstance(p.args[0])) centerDraws++ else notificationDraws++
                    }
                } catch (e: InvocationTargetException) {
                    p.throwable = e.targetException
                } finally { canvas.restoreToCount(save) }
            }
        })
        SystemUiGlass.diagnostic("shade header backdrop clip installed")
    }.onFailure { SystemUiGlass.diagnostic("shade header clip contract: ${it.message}") }

    // Equivalent coverage to the native DST_OUT rectangle within the header.
    private const val MASK = """
        uniform shader header;
        uniform float3 edge;
        half4 main(float2 p) {
            float2 inside = clamp(min(p, edge.xy - p) + 0.5, 0.0, 1.0);
            half keep = half(1.0 - inside.x * inside.y * edge.z * header.eval(p).a);
            return half4(keep);
        }
    """
}
