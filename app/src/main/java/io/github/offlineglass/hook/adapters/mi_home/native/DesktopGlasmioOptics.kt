package io.github.offlineglass.hook.adapters.mi_home

/**
 * Glasmio 0.1.6 regular glass with caller-provided appearance and diffusion.
 * Shared by the desktop Impeller filter and the assistant widget RuntimeShader.
 * Distances are signed dp, negative inside. Each backend supplies its own
 * contour, premultiplied backdrop samples and final silhouette coverage.
 */
internal const val DESKTOP_GLASMIO_OPTICS = """
// Glasmio GlassSdf regular rounded field. xy = outward normal, z = signed
// pixel distance. The shape does not depend on the selected optical recipe.
float3 desktopG2(float2 point, float2 halfSize, float2 radii, float strength) {
    float2 gap = halfSize - abs(point);
    float2 signs = float2(point.x < 0.0 ? -1.0 : 1.0, point.y < 0.0 ? -1.0 : 1.0);
    float3 side = gap.x < gap.y ? float3(signs.x, 0.0, -gap.x) : float3(0.0, signs.y, -gap.y);
    float reach = 1.52866495;
    radii = min(radii, halfSize);
    if (min(radii.x, radii.y) < 0.0001 ||
        gap.x >= reach * radii.x || gap.y >= reach * radii.y) return side;
    float2 xy = gap / radii;
    float2 span = min(halfSize / radii, float2(reach));
    float3 circular = side;
    if (strength < 1.0) {
        float2 q = max(1.0 - xy, 0.0);
        float n = length(q);
        if (n > 0.00001) {
            float2 v = (q / n) / radii;
            circular = float3(signs * v, n - 1.0) / max(length(v), 0.000001);
        }
        if (strength <= 0.0) return circular;
    }
    if (strength > 1.0) {
        float2 w = clamp(1.0 - xy / span, 0.0, 1.0);
        float shoulder = w.x * w.y;
        xy *= 1.0 + 1.3 * (strength - 1.0) * shoulder * shoulder;
    }
    float2 curvature = clamp(2.89155704 * (1.0 - span / reach), 0.0, 1.0);
    float base = mix(reach, 1.0, max(curvature.x, curvature.y));
    float2 z = max(1.0 - xy / reach, 0.0);
    float t = min(z.x,z.y) / max(max(z.x,z.y), 0.000001);
    float d = length(z);
    float poly = ((((-0.926054*t + 3.15601)*t - 3.64122)*t + 1.26803)*t + 0.268531)*t*t;
    float raw = d + 1.0 - 1.0 / (1.0 - poly * clamp(d,0.0,1.0));
    float alternate = 1.0 + (length(max(1.0 - xy,0.0)) - 1.0) / reach;
    float weight = clamp((z.y > z.x ? 1.0 : -1.0) * (t - 1.0) + 0.5, 0.0, 1.0);
    // Finish a truncated shoulder tangentially at the symmetry axis.
    float2 endWeight = smoothstep(float2(0.0), float2(1.0),
        1.0 - (span - xy) / max(reach - span, 0.000001));
    float2 tangent = mix(curvature, float2(1.0), endWeight);
    float corrected = mix(raw, alternate, mix(tangent.x, tangent.y, weight));
    float sd = min(base - min(xy.x,xy.y), 0.0) + reach * (corrected - 1.0);
    float2 normal = max(base - xy, 0.0);
    float norm = length(normal);
    if (norm <= 0.000001) return side;
    normal = signs * (normal / norm) / radii;
    float3 field = float3(normal,sd) / max(length(normal),0.000001);
    if (strength >= 1.0) return field;
    float3 blended = mix(circular,field,strength);
    return blended / max(length(blended.xy),0.000001);
}

float glasmioDisplacement(float sd, float sizeDp, bool outer) {
    float height = outer ? max(16.0, sizeDp * 0.2) : min(sizeDp * 0.25, 20.0);
    float amplitude = outer ? max(16.0, sizeDp * 0.25) : -min(sizeDp * 0.5, 60.0);
    float u = clamp(-sd / max(height, 0.0001), 0.0, 1.0);
    return amplitude * (1.0 - sqrt(u * (2.0 - u)));
}

float glasmioFrost(float distanceDp, float sizeDp) {
    float progress = clamp((sizeDp - 64.0) / 96.0, 0.0, 1.0);
    float start = -0.5 * sizeDp;
    float t = clamp((distanceDp - start) / max(-1.0 - start, 0.0001), 0.0, 1.0);
    float opacity = distanceDp < -1.0 ? mix(0.8, 0.4, t) * progress
        : distanceDp < 0.0 ? mix(0.4 * progress, 0.5, distanceDp + 1.0) : 1.0;
    return 5.0 * opacity;
}

float glasmioOuterWeight(float sd) {
    return 0.6 * clamp(sd + 1.0, 0.0, 1.0);
}

// Only the independent SystemUI lock card uses this local brightness helper.
// Sum premultiplied probes first, so transparent texels carry no weight.
// A runtime effect has no previous frame: interpolate the two recipes within
// the dead band instead of toggling a theme bit or reading back the GPU.
float glasmioAdaptiveDark(float4 probes) {
    if (probes.a <= 0.00001) return 0.5;
    float luma = dot(probes.rgb, float3(0.2126, 0.7152, 0.0722)) / probes.a;
    return 1.0 - smoothstep(0.2, 0.5, luma);
}

float4 glasmioMenuFrost(float4 inner, float4 fill, float darkWeight, float diffusion) {
    float3 c = inner.rgb / max(inner.a, 0.00001);
    float3 f = fill.rgb / max(fill.a, 0.00001);
    float strength = 0.9 * (0.75 + 0.25 * min(2.0 * diffusion, 1.0)) * fill.a;
    float3 blended = mix(c, mix(max(c, f), min(c, f), darkWeight), strength);
    return mix(float4(blended * inner.a, inner.a), fill, diffusion);
}

float3 glasmioFace(float3 color, float sizeDp, float darkWeight, float diffusion) {
    float3 coefficients = float3(0.2126, 0.7152, 0.0722);
    float luma = dot(color, coefficients);
    float lower = min(2.0 * diffusion, 1.0);
    float upper = max(2.0 * diffusion - 1.0, 0.0);
    float3 day = float3(luma * 0.63 + 0.4) + (color - luma) * 1.2;
    day = mix(day, float3(1.0), 0.2 * lower + 0.3 * upper);
    if (darkWeight <= 0.0) return day;
    float clearRollOff = 0.4 + 0.15 * clamp((sizeDp - 64.0) / 40.0, 0.0, 1.0);
    float rollOff = mix(clearRollOff, sizeDp > 128.0 ? 0.65 : 0.4, lower);
    float gain = clamp(1.0 - luma * rollOff, 0.0, 1.0);
    float3 night = mix(float3(luma * gain), color * gain, 1.0 + 0.3 * (1.0 - gain));
    luma = dot(night, coefficients);
    night = float3(luma + 0.125) + (night - luma) * 1.3;
    night = mix(night, float3(0.125), 0.5 * upper);
    return mix(day, night, darkWeight);
}

// Integral of three unit box filters along the screen-space normal.
// The engine can stencil away everything past sd=0. Place the footprint
// inside that clip, so the stencil cannot cut a half-covered rim in two.
float desktopCoverage(float sd, float pixel) {
    float x = -sd / max(pixel, 0.0001) - 1.0;
    float tail = max(1.5 - abs(x), 0.0);
    if (x <= -0.5) return tail * tail * tail * (1.0 / 6.0);
    if (x >= 0.5) return 1.0 - tail * tail * tail * (1.0 / 6.0);
    return 0.5 + x * (0.75 - x * x / 3.0);
}

// x is the complete lens coverage, y the fraction of that coverage
// belonging to the stroke. Both edges move together at subpixel scales.
float2 desktopInk(float sd, float pixel, float width) {
    if (sd <= -width - 2.5 * pixel) return float2(1.0, 0.0);
    float cover = desktopCoverage(sd, pixel);
    float inset = desktopCoverage(sd + width, pixel);
    return float2(cover, clamp((cover - inset) / max(cover, 0.00001), 0.0, 1.0));
}

float3 glasmioRim(float3 color, float strip, float normalX, float darkWeight) {
    if (strip <= 0.0) return color;
    float threshold = mix(-0.27563736, 0.25881905, darkWeight);
    float key = clamp((normalX - threshold) / (1.0 - threshold), 0.0, 1.0);
    float fill = clamp((-normalX - threshold) / (1.0 - threshold), 0.0, 1.0);
    float bias = key / (1.5 - 0.5 * key) + fill / (1.5 - 0.5 * fill);
    float3 lit = color * (1.0 - 0.3 * bias * (3.0 - 2.0 * color));
    lit = mix(lit, float3(1.0), (1.0 - normalX * normalX) * 0.45);
    // Integrate after the nonlinear lighting calculation so fractional
    // coverage changes only the amount of ink, not the light response.
    return mix(color, lit, strip);
}
"""

/* Disabled desktop fog. Previously compiled into Home and the assistant widget. The other Glasmio
// consumers (including lock cards) do not use the desktop fill slider.
internal const val DESKTOP_GLASMIO_FOG = """
// A launcher snapshot does not expose Glasmio's native mip atlas. Match
// the variance of Compute13Tap on each output grid and interpolate the
// adjacent levels. Keep the two original-coordinate probe offsets.
// Per axis: 2*inner + 4*diagonal + 8*outer + 1/16 (bilinear downsample).
float2 desktopFogSpread(float radiusPx, float preblurVariance) {
    float packedRadius = 1.6 * radiusPx;
    float lod = log2(packedRadius < 2.0 ? 1.0 + packedRadius * 0.5 : packedRadius);
    float level = floor(lod);
    float grid2 = exp2(2.0 * level) * (1.0 + 3.0 * (lod - level));
    float variance = (grid2 - 1.0) * (1.001953125 * 4.0 / 3.0 + 1.0 / 6.0);
    return float2(sqrt(max(0.0, variance - preblurVariance)), lod * 0.25);
}

// Symmetric quadrature on the two probes, with no screen-space noise.
// Balance the tap directions to minimize covariance with the probe offset.
// RuntimeShader has no constant array constructors. Write direct
// symmetric pairs here; the Impeller compiler packs them into a table.
float4 desktopFogSamples(float2 image, float2 spread) {
    return desktopFogPair(image, float2(-0.36409422, -0.04760070) * spread.x + spread.y)
         + desktopFogPair(image, float2(-0.04760070, 0.36409422) * spread.x + spread.y)
         + desktopFogPair(image, float2(0.53922651, -0.37818490) * spread.x + spread.y)
         + desktopFogPair(image, float2(-0.37818490, -0.53922651) * spread.x + spread.y)
         + desktopFogPair(image, float2(0.19095272, -0.86390194) * spread.x + spread.y)
         + desktopFogPair(image, float2(-0.86390194, -0.19095272) * spread.x + spread.y)
         + desktopFogPair(image, float2(0.54865155, 0.94921097) * spread.x + spread.y)
         + desktopFogPair(image, float2(0.94921097, -0.54865155) * spread.x + spread.y)
         + desktopFogPair(image, float2(-1.25349104, -0.39473137) * spread.x - spread.y)
         + desktopFogPair(image, float2(0.39473137, -1.25349104) * spread.x - spread.y)
         + desktopFogPair(image, float2(1.41264543, -0.65910948) * spread.x - spread.y)
         + desktopFogPair(image, float2(-0.65910948, -1.41264543) * spread.x - spread.y)
         + desktopFogPair(image, float2(-0.71549717, 1.72778638) * spread.x - spread.y)
         + desktopFogPair(image, float2(-1.72778638, -0.71549717) * spread.x - spread.y)
         + desktopFogPair(image, float2(0.82303925, 2.26162561) * spread.x - spread.y)
         + desktopFogPair(image, float2(2.26162561, -0.82303925) * spread.x - spread.y);
}

// Default regular navigation glass. LIGHTEN/DARKEN at 0.9, then a
// 0.5 SRC_OVER fill. Premultiplied alpha matters on transparent captures.
// Fade the complete fill so 0% is an exact bypass even in dark mode.
float4 desktopFogBlend(float4 ray, float4 fill, float dark, float amount) {
    float3 a = ray.rgb * fill.a;
    float3 b = fill.rgb * ray.a;
    float3 extrema = mix(max(a,b), min(a,b), dark);
    float4 blend = ray + 0.9 * float4(fill.rgb * (1.0 - ray.a) + extrema - a,
                                     fill.a * (1.0 - ray.a));
    float4 normal = blend * (1.0 - 0.5 * fill.a) + 0.5 * fill;
    return mix(ray, normal, amount);
}
"""
*/
