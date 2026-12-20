package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.util.Log
import android.util.LruCache
import android.view.View
import io.github.offlineglass.hook.adapters.mi_home.DESKTOP_GLASMIO_OPTICS
import io.github.offlineglass.hook.adapters.systemui.SYSTEM_UI_GLASMIO_LIGHT
import kotlin.math.hypot

/** Android backdrop equivalent of the widget role in Home's kyant_folder_scene filter. */
internal object AssistantDesktopWidgetEffect {
    data class Spec(val tint: Int, val blurDp: Float, val refraction: Float, val highlight: Float,
                    val edgesEnabled: Boolean, val glasmio: Boolean = false, val diffusion: Float = 50f)
    data class Geometry(val left: Int, val top: Int, val right: Int, val bottom: Int,
                        val radius: Float, val smoothing: Float)
    /** The columns of the Jacobian take one cropped-image texel into widget space. */
    data class Mapping(val offsetLocalX: Float, val offsetLocalY: Float,
                       val localPerPixelX: Float, val localPerPixelY: Float,
                       val imageWidth: Int = 0, val imageHeight: Int = 0,
                       val localYPerPixelX: Float = 0f, val localXPerPixelY: Float = 0f,
                       val opacity: Float = 1f)
    private data class Key(val shape: Geometry, val spec: Spec, val density: Float, val dark: Boolean)
    // Effects only capture uniforms and platform filters. No view or backdrop image is retained.
    private val effects = LruCache<Key, RenderEffect>(16)
    private val identity = Mapping(0f, 0f, 1f, 1f)
    private var shaderFailed = false
    private var panelShaderFailed = false

    fun geometry(view: View): Geometry? {
        val outline = Outline()
        val provider = view.outlineProvider ?: return null
        if (provider is AssistantWidgetContour) return provider.opticalGeometry(view, outline)
        provider.getOutline(view, outline)
        val rect = Rect()
        val radius = outline.radius
        if (!outline.getRect(rect) || rect.isEmpty || !radius.isFinite() || radius < 0f) return null
        return Geometry(rect.left, rect.top, rect.right, rect.bottom, radius, 0f)
    }

    fun create(view: View, spec: Spec, geometry: Geometry): RenderEffect? {
        val density = view.resources.displayMetrics.density
        val dark = AssistantLiveGlass.isDark(view)
        val key = Key(geometry, spec, density, dark)
        effects.get(key)?.let { return it }
        val effect = prepare(spec, geometry, density, dark)?.effect(identity) ?: return null
        effects.put(key, effect)
        return effect
    }

    fun createDrag(view: View, spec: Spec, geometry: Geometry, panel: Boolean = false): DragSession? =
        prepare(spec, geometry, view.resources.displayMetrics.density, AssistantLiveGlass.isDark(view), panel)

    internal fun prepare(spec: Spec, geometry: Geometry, density: Float, dark: Boolean, panel: Boolean = false): DragSession? {
        if (if (panel) panelShaderFailed else shaderFailed) return null
        val shader = try {
            RuntimeShader(if (panel) PANEL_SOURCE else SOURCE)
        } catch (e: IllegalArgumentException) {
            if (panel) panelShaderFailed = true else shaderFailed = true
            Log.w("LiquidTabAssistant", "Desktop widget backdrop shader unavailable", e)
            return null
        }
        if (geometry.right <= geometry.left || geometry.bottom <= geometry.top) return null
        shader.setFloatUniform("density", density)
        shader.setFloatUniform("glasmio", if (spec.glasmio) 1f + spec.diffusion.coerceIn(0f, 100f) * .01f else 0f)
        shader.setFloatUniform("amount", -20f * density * spec.refraction)
        shader.setFloatUniform("edge", if (spec.edgesEnabled) 1f else 0f)
        shader.setFloatUniform("dark", if (dark) 1f else 0f)
        shader.setColorUniform("baseColor", spec.tint)
        // Glasmio integrates only the distorted rays and needs the unblurred source.
        return DragSession(shader, if (spec.glasmio && panel) 0f else spec.blurDp * density).also { it.resize(geometry) }
    }

    /** A moving widget keeps one shader and its shape uniforms throughout the gesture. */
    class DragSession internal constructor(private val shader: RuntimeShader, private val radius: Float) {
        private var previous: Mapping? = null
        private var previousEffect: RenderEffect? = null
        private var blur: RenderEffect? = null
        private var blurX = Float.NaN
        private var blurY = Float.NaN

        // An animated panel can change its outline every frame. Keep the compiled program.
        internal fun resize(geometry: Geometry) {
            val w = (geometry.right - geometry.left) * .5f
            val h = (geometry.bottom - geometry.top) * .5f
            shader.setFloatUniform("center", geometry.left + w, geometry.top + h)
            shader.setFloatUniform("extent", w, h)
            shader.setFloatUniform("corner", geometry.radius.coerceIn(0f, minOf(w, h)))
            shader.setFloatUniform("curve", geometry.smoothing.coerceIn(0f, 2f))
            previous = null
        }

        fun effect(mapping: Mapping): RenderEffect? {
            if (mapping == previous) return previousEffect
            val xx = mapping.localPerPixelX
            val yy = mapping.localPerPixelY
            val yx = mapping.localYPerPixelX
            val xy = mapping.localXPerPixelY
            val det = xx * yy - xy * yx
            if (!mapping.offsetLocalX.isFinite() || !mapping.offsetLocalY.isFinite() ||
                !det.isFinite() || det == 0f ||
                mapping.imageWidth < 0 || mapping.imageHeight < 0 ||
                !(1f / det).isFinite()) return null
            val invXX = yy / det
            val invYX = -yx / det
            val invXY = -xy / det
            val invYY = xx / det
            val rx = radius * hypot(invXX, invXY)
            val ry = radius * hypot(invYX, invYY)
            if (!rx.isFinite() || !ry.isFinite()) return null
            if (blurX != rx || blurY != ry) {
                blurX = rx
                blurY = ry
                // Home uses sigma = radius / sqrt(3). HWUI's positive-radius mapping adds 0.5.
                val bx = (rx - .8660254f).coerceAtLeast(0f)
                val by = (ry - .8660254f).coerceAtLeast(0f)
                blur = if (bx > 0f || by > 0f) RenderEffect.createBlurEffect(bx, by, Shader.TileMode.CLAMP) else null
                shader.setFloatUniform("narrowBlur", if (bx == 0f) rx else 0f, if (by == 0f) ry else 0f)
            }
            shader.setFloatUniform("imageOrigin", mapping.offsetLocalX, mapping.offsetLocalY)
            shader.setFloatUniform("imageToLocal", xx, yx, xy, yy)
            shader.setFloatUniform("localToImage", invXX, invYX, invXY, invYY)
            val stepX = hypot(xx, yx)
            val stepY = hypot(xy, yy)
            shader.setFloatUniform("pixelSpan", .75f * minOf(stepX, stepY), maxOf(stepX, stepY))
            shader.setFloatUniform("imageSize", mapping.imageWidth.toFloat(), mapping.imageHeight.toFloat())
            shader.setFloatUniform("contentOpacity", mapping.opacity)
            val lens = RenderEffect.createRuntimeShaderEffect(shader, "content")
            val next = blur?.let { RenderEffect.createChainEffect(lens, it) } ?: lens
            previous = mapping
            previousEffect = next
            return next
        }
    }

    // Legacy sidebar shader only. Copyright 2025 Kyant, Apache-2.0.
    internal const val WIDGET_EDGE = """
        float widgetLight(float sd, float2 normal, float height, float density, float light, float dark) {
            float illumination = 0.15+0.35*max(dot(normal,normalize(float2(-0.65,-1))),0.0);
            if (dark > 0.5) {
                float width=max(0.75,height*0.004);
                return clamp((1.0-smoothstep(0.0,1.8*width,abs(sd)))*illumination*light,0.0,0.75);
            }
            return (1.0-smoothstep(0.0,4.25*density,max(-sd,0.0)))*illumination*light*(200.0/255.0);
        }
        float widgetOutline(float sd, float aa, float density, float dark, float cover) {
            float inset=1.0-smoothstep(-aa,aa,sd+0.75*density);
            return ((dark > 0.5 ? 78.0 : 70.0)/255.0)*max(cover-inset,0.0);
        }
    """
    /* Desktop fog disabled. The independent panel still owns its Glasmio lens.
        float4 desktopFogPair(float2 image, float2 delta) {
            float2 d = imageVector(delta);
            return scene(image+d) + scene(image-d);
        }
        $DESKTOP_GLASMIO_FOG
        half4 desktopFog(half4 ray, float2 image) {
            if (fog.x <= 0.0) return ray;
            // Only the HWUI broad blur precedes this shader. The narrow
            // optical blur is applied to the lens ray alone.
            float variance = max(narrowBlur.x,narrowBlur.y) > 0.0 ? 0.0 : fog.y * fog.y / 3.0;
            float2 spread = desktopFogSpread(max(8.0*density, 1.6*fog.y), variance);
            float4 sum = desktopFogSamples(image, spread);
            return half4(desktopFogBlend(float4(ray), sum * (1.0 / 32.0), dark, fog.x));
        }
        half4 src = desktopFog(opticalSample(uv,p,shape,warped), image);
    */
    private const val OPTICS = """
        uniform shader content;
        uniform float contentOpacity;
        uniform float2 center;
        uniform float2 extent;
        uniform float corner;
        uniform float curve;
        uniform float density;
        uniform float glasmio;
        uniform float amount;
        uniform float edge;
        uniform float dark;
        uniform float2 narrowBlur;
        uniform float2 imageOrigin;
        uniform float4 imageToLocal; // xy, zw are the local steps along image x, y
        uniform float4 localToImage;
        uniform float2 pixelSpan;
        uniform float2 imageSize;    // only a clipped source needs an explicit texel clamp
        layout(color) uniform half4 baseColor;
        $DESKTOP_GLASMIO_OPTICS

        float2 imageVector(float2 v) { return v.x*localToImage.xy + v.y*localToImage.zw; }
        float edgePixelWidth(float2 normal) {
            return max(abs(dot(normal,imageToLocal.xy))+abs(dot(normal,imageToLocal.zw)),pixelSpan.x);
        }

        float3 contour(float2 point) {
            return desktopG2(point - center, extent, float2(corner), curve).zxy;
        }

        float2 warp(float2 p, float3 shape) {
            float band = 18.0*density;
            float inward = max(-shape.x/band, 0.0);
            if (inward >= 1.0 || amount == 0.0) return p;
            float aa = edgePixelWidth(shape.yz);
            float join = min(0.85*aa/band,0.08);
            float profile;
            if (inward >= join) {
                profile = 1.0-sqrt(inward*(2.0-inward));
            } else {
                float root = sqrt(join*(2.0-join));
                float slope = join*(1.0-join)/root;
                float x = inward/join;
                profile = 1.0-x*x*((3.0-2.0*x)*root+(x-1.0)*slope);
            }
            float2 delta = p-center;
            float2 direction = shape.yz+0.2*delta/max(length(delta),0.00001);
            return p+amount*profile*direction/max(length(direction),0.25);
        }

        float2 nearbyRay(float2 p) {
            return warp(p, contour(p));
        }

        half4 scene(float2 uv) {
            if (imageSize.x > 0.0) uv.x = clamp(uv.x,0.5,imageSize.x-0.5);
            if (imageSize.y > 0.0) uv.y = clamp(uv.y,0.5,imageSize.y-0.5);
            return content.eval(uv);
        }

        half4 sampleNarrow(float2 uv, half4 base, float2 dx, float2 dy, float weight) {
            // Separable Gaussian quadrature; merge the warped pixel's covariance
            // with each active small-radius axis as Home does on its narrow path.
            float2 variance = narrowBlur*narrowBlur/3.0;
            float2 u=float2(dx.x,dy.x), v=float2(dx.y,dy.y);
            float w=weight/12.0;
            float xx=sqrt(variance.x+w*dot(u,u));
            float yx=w*dot(u,v)/max(xx,0.00001);
            float yy=sqrt(max(variance.y,variance.y+w*dot(v,v)-yx*yx));
            float2 x=1.7320508*float2(xx,yx), y=float2(0,1.7320508*yy);
            return base*(4.0/9.0)+(scene(uv-x)+scene(uv+x)+scene(uv-y)+scene(uv+y))*(1.0/9.0)
                +(scene(uv-x-y)+scene(uv+x-y)+scene(uv-x+y)+scene(uv+x+y))*(1.0/36.0);
        }

        half4 opticalSample(float2 sampleAt, float2 p, float3 shape, float2 warped) {
            half4 base = scene(sampleAt);
            bool narrow = narrowBlur.x > 0.0 || narrowBlur.y > 0.0;
            bool inBand = amount != 0.0 && -shape.x < 18.0*density+pixelSpan.y;
            if (!inBand && !narrow) return base;
            // AGSL has no fragment derivatives. The same one-pixel footprint is
            // evaluated from the two adjacent rays, only within the optical band.
            float2 dx=float2(1,0), dy=float2(0,1);
            float weight=0.0;
            if (inBand) {
                float2 cx=p+imageToLocal.xy, cy=p+imageToLocal.zw;
                dx=imageVector(nearbyRay(cx)-warped);
                dy=imageVector(nearbyRay(cy)-warped);
                float footprint=max(length(dx),length(dy));
                weight=smoothstep(1.05,1.85,footprint);
                float limit=min(1.0,24.0/max(footprint,0.00001));
                dx*=limit;
                dy*=limit;
            }
            if (narrow) return sampleNarrow(sampleAt,base,dx,dy,weight);
            if (weight <= 0.0) return base;
            float2 a=(dx+3.0*dy)/16.0,b=(3.0*dx-dy)/16.0;
            float2 c=(5.0*dx-7.0*dy)/16.0,d=(7.0*dx+5.0*dy)/16.0;
            half4 filtered = (scene(sampleAt+a)+scene(sampleAt-a)+scene(sampleAt+b)
                +scene(sampleAt-b)+scene(sampleAt+c)+scene(sampleAt-c)+scene(sampleAt+d)+scene(sampleAt-d))*0.125;
            return mix(base,filtered,weight);
        }

        // AGSL does not expose fragment derivatives. Integrate over one
        // local pixel only where refraction stretches it across image texels.
        float4 glasmioRay(float2 image, float2 normal, float offsetDp, float sd, float sizeDp, float pixel, bool outer) {
            float2 position = image + normal * offsetDp;
            float4 centerRay = float4(scene(position));
            if (offsetDp == 0.0) return centerRay;
            float span = glasmioDisplacement(sd+0.5*pixel,sizeDp,outer)
                       - glasmioDisplacement(sd-0.5*pixel,sizeDp,outer);
            float2 axis = normal*span;
            float width = length(axis);
            if (width <= 1.05) return centerRay;
            axis *= min(1.0,24.0/width);
            float4 taps = float4(scene(position+axis*0.2)+scene(position-axis*0.2)
                               +scene(position+axis*0.4)+scene(position-axis*0.4));
            return mix(centerRay,(centerRay+taps)*0.2,smoothstep(1.05,1.85,width));
        }

    """
    private const val WIDGET_FINISH = """
        float coatingSize(float sizeDp) { return sizeDp; }

        half4 finishWidget(float3 color, float3 shape, float aa, float darkWeight, float opacity) {
            float2 ink = desktopInk(shape.x, aa, 0.53333333*density);
            if (edge > 0.5) color = glasmioRim(color, ink.y, shape.y, darkWeight);
            float alpha = opacity * ink.x * contentOpacity;
            return half4(clamp(color, 0.0, 1.0) * alpha, alpha);
        }

    """
    // The panel is already clipped by its native outline. Use the library's
    // CASDF light and hairline together, with one coverage and no widget rim.
    private const val PANEL_FINISH = SYSTEM_UI_GLASMIO_LIGHT + """
        // The dock animates its layout height. Keep the face's 128 dp contrast
        // breakpoint independent of that spring. Rays still use both dimensions.
        float coatingSize(float sizeDp) { return 2.0 * extent.x / density; }

        half4 finishWidget(float3 color, float3 shape, float aa, float darkWeight, float opacity) {
            float4 base = float4(baseColor);
            float3 face = mix(clamp(color, 0.0, 1.0) * opacity, base.rgb, base.a);
            float alpha = opacity + base.a * (1.0 - opacity);
            float4 light = edge > 0.5 ? systemUiGlassRim(
                float3(shape.x / aa, shape.yz), density / aa, darkWeight, 1.0, 1.0) : float4(0.0);
            return half4(face * (1.0 - light.a) + light.rgb * alpha, alpha) * contentOpacity;
        }
    """
    private const val MAIN = """
        half4 glasmioWidget(float2 image, float3 shape, float aa) {
            float darkWeight = dark;
            float diffusion = clamp(glasmio - 1.0, 0.0, 1.0);
            float sizeDp = 2.0 * min(extent.x, extent.y) / density;
            float sd = shape.x / density;
            float2 normal = imageVector(shape.yz * (density / max(length(shape.yz), 0.25)));
            float inner = glasmioDisplacement(sd, sizeDp, false);
            float4 ray = glasmioRay(image, normal, inner, sd, sizeDp, aa/density, false);
            float weight = glasmioOuterWeight(shape.x / density);
            if (weight > 0.0) {
                float outer = glasmioDisplacement(sd, sizeDp, true);
                float4 second = glasmioRay(image, normal, outer, sd, sizeDp, aa/density, true);
                ray = mix(ray, second, weight);
            }
            float3 color = glasmioFace(ray.rgb / max(ray.a, 0.00001), coatingSize(sizeDp), darkWeight, diffusion);
            return finishWidget(color, shape, aa, darkWeight, ray.a);
        }

        half4 main(float2 image) {
            if (contentOpacity <= 0.0) return half4(0);
            float2 p = imageOrigin+image.x*imageToLocal.xy+image.y*imageToLocal.zw;
            // Inside the rectangle inset by the entire corner radius, no corner can reach
            // this pixel. Also leave room for every effect sampling the boundary, including
            // the AA footprint when a returning card is scaled down on screen.
            float2 inner = extent - (curve > 0.0 ? 1.52866495 : 1.0)*corner - abs(p-center);
            float margin = (glasmio > 0.5 ? 20.0 : 18.0)*density + 3.0*pixelSpan.y;
            float3 shape;
            if (min(inner.x,inner.y) > margin) {
                float2 gap = extent - abs(p-center);
                float depth = glasmio > 0.5 ? min(gap.x, gap.y) : margin;
                shape = float3(-depth,0,-1);
            } else {
                shape = contour(p);
            }
            float sd = shape.x;
            float2 pixelAxes = float2(dot(shape.yz,imageToLocal.xy),dot(shape.yz,imageToLocal.zw));
            float aa = max(pixelSpan.x, length(pixelAxes));
            if (sd >= aa) return half4(0);
            if (glasmio > 0.5) return glasmioWidget(image,shape,aa);
            float2 warped = warp(p,shape);
            float2 uv = image + imageVector(warped-p);
            half4 src = opticalSample(uv,p,shape,warped);
            // Filter input is premultiplied and may contain transparent wallpaper.
            float alpha = baseColor.a+src.a*(1.0-baseColor.a);
            float3 color = (baseColor.rgb*baseColor.a+src.rgb*(1.0-baseColor.a))/max(alpha,0.0001);
            return finishWidget(color, shape, aa, dark, alpha);
        }
    """
    private const val SOURCE = OPTICS + WIDGET_FINISH + MAIN
    private const val PANEL_SOURCE = OPTICS + PANEL_FINISH + MAIN
}
