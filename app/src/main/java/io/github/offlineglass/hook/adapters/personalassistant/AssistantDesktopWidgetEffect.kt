package io.github.offlineglass.hook.adapters.personalassistant

import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.util.Log
import android.util.LruCache
import android.view.View
import kotlin.math.hypot

/** Android backdrop equivalent of the widget role in Home's kyant_folder_scene filter. */
internal object AssistantDesktopWidgetEffect {
    data class Spec(val tint: Int, val blurDp: Float, val refraction: Float, val highlight: Float,
                    val edgesEnabled: Boolean)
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

    fun createDrag(view: View, spec: Spec, geometry: Geometry): DragSession? =
        prepare(spec, geometry, view.resources.displayMetrics.density, AssistantLiveGlass.isDark(view))

    private fun prepare(spec: Spec, geometry: Geometry, density: Float, dark: Boolean): DragSession? {
        if (shaderFailed) return null
        val shader = try {
            RuntimeShader(SOURCE)
        } catch (e: IllegalArgumentException) {
            shaderFailed = true
            Log.w("LiquidTabAssistant", "Desktop widget backdrop shader unavailable", e)
            return null
        }
        val rect = RectF(geometry.left.toFloat(), geometry.top.toFloat(),
            geometry.right.toFloat(), geometry.bottom.toFloat())
        if (rect.isEmpty) return null
        val radius = geometry.radius.coerceIn(0f, minOf(rect.width(), rect.height()) * .5f)
        val curve = geometry.smoothing.coerceIn(0f, 2f)
        shader.setFloatUniform("center", rect.centerX(), rect.centerY())
        shader.setFloatUniform("extent", rect.width() / 2f, rect.height() / 2f)
        shader.setFloatUniform("corner", radius)
        shader.setFloatUniform("curve", curve)
        if (curve > 0f && radius > 0f) AssistantDesktopWidgetCurve.bind(shader, rect, radius, curve, density)
        shader.setFloatUniform("density", density)
        shader.setFloatUniform("amount", -20f * density * spec.refraction)
        shader.setFloatUniform("light", if (spec.edgesEnabled) spec.highlight.coerceIn(0f, 2f) else 0f)
        shader.setFloatUniform("edge", if (spec.edgesEnabled) 1f else 0f)
        shader.setFloatUniform("dark", if (dark) 1f else 0f)
        shader.setColorUniform("baseColor", spec.tint)
        return DragSession(shader, spec.blurDp * density)
    }

    /** A moving widget keeps one shader and its shape uniforms throughout the gesture. */
    class DragSession internal constructor(private val shader: RuntimeShader, private val radius: Float) {
        private var previous: Mapping? = null
        private var previousEffect: RenderEffect? = null
        private var blur: RenderEffect? = null
        private var blurX = Float.NaN
        private var blurY = Float.NaN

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

    // Copyright 2025 Kyant, Apache-2.0. Adapted from LiquidTab's Home widget role.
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
    private const val SOURCE = """
        uniform shader content;
        uniform float contentOpacity;
        uniform float2 center;
        uniform float2 extent;
        uniform float corner;
        uniform float curve;
        uniform float4 topOctant, rightOctant; // offset, semiaxis, exponent
        uniform float4 topArc, rightArc;      // join, circle center
        uniform float2 arcRadii;
        uniform float2 shapeOrigin, logicalCenter;
        uniform float density;
        uniform float amount;
        uniform float light;
        uniform float edge;
        uniform float dark;
        uniform float2 narrowBlur;
        uniform float2 imageOrigin;
        uniform float4 imageToLocal; // xy, zw are the local steps along image x, y
        uniform float4 localToImage;
        uniform float2 pixelSpan;
        uniform float2 imageSize;    // only a clipped source needs an explicit texel clamp
        layout(color) uniform half4 baseColor;
        $WIDGET_EDGE

        float2 imageVector(float2 v) { return v.x*localToImage.xy + v.y*localToImage.zw; }
        float edgePixelWidth(float2 normal) {
            return max(abs(dot(normal,imageToLocal.xy))+abs(dot(normal,imageToLocal.zw)),pixelSpan.x);
        }

        // Desktop uses the hard arc join for coverage and a tangent-space blend for the
        // refracted ray. Evaluate the two together so the power and circle are each computed once.
        // This widget's four native corner radii are equal, so only one quadrant is needed.
        float3 contour(float2 point, bool wantLens, out float3 lens) {
            float2 local = point - center, p = abs(local), signs = sign(local);
            float2 side = p - extent;
            float2 q = side + corner, outside = max(q, 0.0);
            float len = length(outside);
            float3 straight = side.x >= side.y ? float3(side.x, signs.x, 0) : float3(side.y, 0, signs.y);
            float3 rounded = len > 0.0 ? float3(len - corner, signs * outside / len) : straight;
            if (curve <= 0.0 || corner <= 0.0) { lens = rounded; return rounded; }

            float2 nativeLocal = (point - shapeOrigin) / density - logicalCenter;
            float2 quadrant = abs(nativeLocal);
            float2 top = quadrant - topOctant.xy;
            bool upper = top.y >= top.x;
            float4 oct = upper ? topOctant : rightOctant;
            float2 pos = upper ? top : (quadrant - oct.xy).yx;
            float4 arc = upper ? topArc : rightArc;
            float r = upper ? arcRadii.x : arcRadii.y;
            float3 hard, soft;
            if (oct.w < 2.0) {
                hard = float3(pos.y - oct.z, 0, 1);
                soft = hard;
            } else {
                bool inArc = pos.x > arc.x;
                float weight = inArc ? 1.0 : 0.0;
                if (wantLens && r > 0.0001) {
                    float2 tangent = (arc.xy - arc.zw).yx * float2(1,-1) / r;
                    float width = max(0.75, r * 0.35);
                    weight = smoothstep(-width, width, dot(pos - arc.xy, tangent));
                }
                float3 circle = float3(0), power = float3(0);
                if (inArc || weight > 0.0) {
                    float2 delta = pos - arc.zw;
                    float d = length(delta);
                    circle = float3(d - r, delta / max(d, 0.0001));
                }
                if (!inArc || weight < 1.0) {
                    float a = max(oct.z, 0.0001);
                    float2 v = max(pos / a, float2(0.000001));
                    float2 vp = pow(v, float2(oct.w));
                    float sum = max(vp.x + vp.y, 1.0e-12);
                    float norm = pow(sum, 1.0 / oct.w);
                    float2 grad = (vp / v) * (norm / (sum * a));
                    float g = length(grad);
                    power = g < 1.0e-6 ? float3(-a,0,1) : float3((norm - 1.0) / g, grad / g);
                }
                hard = inArc ? circle : power;
                soft = mix(power, circle, weight);
            }
            if (!upper) { hard = hard.xzy; soft = soft.xzy; }
            hard.yz *= sign(nativeLocal);
            soft.yz *= sign(nativeLocal);
            hard /= max(length(hard.yz), 0.00001);
            soft /= max(length(soft.yz), 0.00001);
            hard.x *= density;
            soft.x *= density;

            if (curve < 1.0) { hard = mix(rounded,hard,curve); soft = mix(rounded,soft,curve); }
            if (curve > 1.0) {
                float3 fourth = rounded;
                if (min(q.x,q.y) > 0.0) {
                    float longest = max(q.x,q.y);
                    float2 t = q / longest, t2 = t*t, grad = t*t2;
                    float norm = max(length(grad), 0.00001);
                    float root = sqrt(sqrt(dot(t2,t2)));
                    fourth = float3((longest*root-corner)*root*root*root/norm, signs*grad/norm);
                }
                hard = mix(hard,fourth,curve-1.0);
                soft = mix(soft,fourth,curve-1.0);
            }
            lens = soft;
            return hard;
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
            float3 lens;
            contour(p, true, lens);
            return warp(p, lens);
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

        half4 opticalSample(float2 image, float2 p, float3 shape) {
            float2 warped = warp(p,shape);
            // Preserve the identity ray exactly, including partial offscreen snapshots.
            float2 sampleAt = image+imageVector(warped-p);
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

        half4 main(float2 image) {
            if (contentOpacity <= 0.0) return half4(0);
            float2 p = imageOrigin+image.x*imageToLocal.xy+image.y*imageToLocal.zw;
            // Inside the rectangle inset by the entire corner radius, no corner can reach
            // this pixel. Also leave room for every effect sampling the boundary, including
            // the AA footprint when a returning card is scaled down on screen.
            float2 inner = extent - corner - abs(p-center);
            float margin = max(18.0*density, 1.8*max(0.75,2.0*extent.y*0.004)) + 3.0*pixelSpan.y;
            float3 shape, lens;
            if (min(inner.x,inner.y) > margin) {
                shape = float3(-margin,0,-1);
                lens = shape;
            } else {
                shape = contour(p, amount != 0.0, lens);
            }
            float sd = shape.x;
            float aa = edgePixelWidth(shape.yz);
            if (sd >= aa) return half4(0);
            half4 src = opticalSample(image,p,lens);
            // Filter input is premultiplied and may contain transparent wallpaper.
            float alpha = baseColor.a+src.a*(1.0-baseColor.a);
            float3 color = (baseColor.rgb*baseColor.a+src.rgb*(1.0-baseColor.a))/max(alpha,0.0001);
            float lightAlpha=widgetLight(sd,shape.yz,2.0*extent.y,density,light,dark);
            color += lightAlpha*(1.0-color);
            float cover=1.0-smoothstep(-aa,aa,sd);
            float outline=edge*widgetOutline(sd,aa,density,dark,cover);
            return half4(color*(cover-outline),cover)*half(alpha*contentOpacity);
        }
    """
}
