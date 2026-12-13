package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Color
import android.graphics.RuntimeShader
import kotlin.math.roundToInt

/** Only neutral control colors are shared with the main panel. Geometry, optics and
 * drawing remain owned by the module. Read the plugin's data once per loader. */
internal object SystemUiPanelPalette {
    class Colors(private val glass: FloatArray?, private val linear: Int = 0, private val lab: Int = 0) {
        fun materialOpacity() = glass?.get(18)?.coerceIn(0f, 1f) ?: 1f

        // BionicsToken publishes RGB, base alpha and overall alpha separately
        // from the backdrop tone and color-blend controls.
        fun baseColor(): Int? = glass?.let { token ->
            fun channel(value: Float) = (value.coerceIn(0f, 1f) * 255f).roundToInt()
            Color.argb(channel(token[14] * token[18].coerceIn(0f, 1f)),
                channel(token[11]), channel(token[12]), channel(token[13]))
        }

        fun bind(shader: RuntimeShader, percent: Int) {
            val p = percent.coerceIn(0, 100) / 100f
            shader.setFloatUniform("paletteKind", if (p == 0f || this === clear) 0f else if (glass != null) 1f else 2f)
            if (p == 0f || this === clear) return
            if (glass == null) {
                shader.setFloatUniform("linearColor", Color.red(linear) / 255f, Color.green(linear) / 255f,
                    Color.blue(linear) / 255f, Color.alpha(linear) / 255f * p)
                shader.setFloatUniform("labRange", Color.red(lab) / 255f, Color.green(lab) / 255f, Color.alpha(lab) / 255f * p)
                return
            }
            val g = glass
            shader.setFloatUniform("colorStrength", p)
            shader.setFloatUniform("curve", -g[0] + 3f*g[1] - 3f*g[2] + g[3], 3f*g[0] - 6f*g[1] + 3f*g[2],
                -3f*g[0] + 3f*g[1], g[0])
            shader.setFloatUniform("tone", g[4]*p, 1f + (g[5]-1f)*p, g[6]*p, g[7]*p)
            shader.setFloatUniform("darkRange", g[8], g[9])
            shader.setFloatUniform("inner", g[15]*p, g[16]*p, 1f + (g[33]-1f)*p, g[34]*p)
            shader.setFloatUniform("mixColor", g[11], g[12], g[13], g[14]*p)
            shader.setFloatUniform("finish", g[35], g[36]*p, 1f + (g[17]-1f)*p, g[10]*p)
        }
    }
    val clear = Colors(null)
    class Palettes(val glass: Colors, val classic: Colors, private val bionics: java.lang.reflect.Method?) {
        // Read at the controller's style publication, never from the animated recipient
        // whose material mode is cleared while LiquidTab owns the surface.
        fun current() = if (runCatching { bionics?.invoke(null) == true }.getOrDefault(false)) glass else classic
    }

    fun read(loader: ClassLoader): Palettes {
        val glass = runCatching {
            val style = loader.loadClass("miui.systemui.util.MiBackgroundStyle")
            val token = loader.loadClass("miui.systemui.util.BionicsToken")
            val getter = SystemUiMemberContract.unique(style, "getDEFAULT_GLASS_TOKEN", token)
            val data = SystemUiMemberContract.unique(token, "getToBionicsParams", FloatArray::class.java)
            val values = data.invoke(getter.invoke(style.getField("INSTANCE").get(null))) as FloatArray
            require(values.size == 42 && values.all(Float::isFinite))
            Colors(values.copyOf())
        }.onFailure { SystemUiGlass.diagnostic("neutral panel glass colors: ${it.message}") }.getOrDefault(clear)
        val classic = runCatching {
            val style = loader.loadClass("miui.systemui.util.MiuiColorBlendToken")
            val token = loader.loadClass("miuix.theme.token.ColorBlendToken")
            val mode = loader.loadClass("miuix.theme.token.BlendModeToken")
            val instance = style.getField("INSTANCE").get(null)
            val getter = SystemUiMemberContract.unique(style, "getCC_TILE_DEFAULT_BLEND_COLORS", token)
            val palette = getter.invoke(instance)
            val modes = token.getField("blendModes").get(palette) as IntArray
            val colors = token.getField("colors").get(palette) as IntArray
            val value = mode.getField("value")
            require(colors.size == 2 && modes.contentEquals(intArrayOf(
                value.getInt(mode.getField("LINEAR_LIGHT").get(null)), value.getInt(mode.getField("LAB").get(null)))))
            Colors(null, colors[0], colors[1])
        }.onFailure { SystemUiGlass.diagnostic("neutral panel blend colors: ${it.message}") }.getOrDefault(clear)
        val bionics = runCatching {
            SystemUiMemberContract.unique(loader.loadClass("miui.systemui.util.MiBackgroundStyle"),
                "isBionicsMode", Boolean::class.javaPrimitiveType).also {
                require(java.lang.reflect.Modifier.isStatic(it.modifiers))
            }
        }.onFailure { SystemUiGlass.diagnostic("panel color mode: ${it.message}") }.getOrNull()
        return Palettes(glass, classic, bionics)
    }

    // Scalar color data only. In particular, no native glass effect, atlas, second
    // backdrop or opaque pigment is involved. Preserve coverage at window edges.
    const val SHADER = """
uniform float paletteKind;
uniform float colorStrength;
uniform float4 curve, tone, inner, mixColor, finish, linearColor;
uniform float2 darkRange;
uniform float3 labRange;
float luminance(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float3 adjustTone(float3 c, float saturation, float brightness) {
    return mix(float3(dot(c, float3(0.2125, 0.7153, 0.0721))), c, saturation) + brightness;
}
float labF(float t) { return t > 0.008856 ? pow(t, 1.0/3.0) : 7.787*t + 16.0/116.0; }
float labInv(float t) { return t > 6.0/29.0 ? t*t*t : (t-16.0/116.0)/7.787; }
float3 classicColor(float3 rgb) {
    rgb = mix(rgb, clamp(rgb + 2.0*linearColor.rgb - 1.0, 0.0, 1.0), linearColor.a);
    float3 lin = toLinearSrgb(rgb);
    float3 f = float3(labF(dot(lin, float3(0.4124564,0.3575761,0.1804375))/0.95047),
        labF(luminance(lin)), labF(dot(lin,float3(0.0193339,0.1191920,0.9503041))/1.08883));
    float light = 116.0*f.y - 16.0;
    f += float3(((labRange.y - labRange.x - 1.0)*light + 100.0*labRange.x)/116.0);
    float3 xyz = float3(0.95047*labInv(f.x), labInv(f.y), 1.08883*labInv(f.z));
    float3 mapped = float3(dot(xyz,float3(3.24045,-1.53714,-0.49853)),
        dot(xyz,float3(-0.96927,1.87601,0.04156)),dot(xyz,float3(0.05564,-0.20403,1.05723)));
    return mix(rgb,fromLinearSrgb(clamp(mapped,0.0,1.0)),labRange.z);
}
half4 panelSample(float2 point, float2 coord) {
    half4 sampleColor = sampleBackdrop(point);
    if (paletteKind < 0.5 || sampleColor.a <= 0.0) return sampleColor;
    float3 rgb = clamp(float3(sampleColor.rgb) / sampleColor.a, 0.0, 1.0);
    if (paletteKind > 1.5) rgb = classicColor(rgb);
    else {
        float dark = tone.w * smoothstep(darkRange.x, max(darkRange.y, darkRange.x + 0.0001), luminance(rgb));
        rgb = mix(rgb,float3(0.07874,0.02848,0.09278),dark);
        float l = luminance(rgb);
        float mapped = clamp(((curve.x*l + curve.y)*l + curve.z)*l + curve.w, 0.0, 1.0);
        float3 base = adjustTone(mix(rgb,float3(mapped),tone.x),tone.y,tone.z);
        float3 ambient = mix(adjustTone(rgb,inner.z,inner.w),float3(1.0),inner.x);
        float energy = clamp(luminance(ambient),0.0,1.0);
        float burn = (finish.x == 0.0 ? 1.0 : pow(max(energy,0.0001),finish.x)) - 0.5;
        float ratio = 0.8 * mix(energy,1.0,1.587*burn*burn*burn+0.5);
        float3 light = mix(float3(1.0),ambient,ratio);
        float mean = dot(light,float3(1.0/3.0));
        light = mix(mix(float3(mean),light,smoothstep(0.0,0.4,length(ambient-mean))),mixColor.rgb,mixColor.a);
        rgb = mix(base * mix(float3(1.0),light,colorStrength),light,inner.y*ratio);
        float y = smoothstep(0.0,1.0,(coord.y + offset.y)/max(size.y,1.0));
        rgb = clamp(rgb + y*y*finish.w,0.0,1.0);
        if (finish.z != 1.0) rgb = pow(rgb,float3(finish.z));
        rgb = mix(rgb,mixColor.rgb,finish.y);
    }
    return half4(clamp(rgb,0.0,1.0)*sampleColor.a, sampleColor.a);
}
"""
}

