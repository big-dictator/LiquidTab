// Copyright 2025 Kyant. Apache License 2.0.
// Adapted from Kyant0/AndroidLiquidGlass through LiquidTab KyantLensShader.kt.
#version 460 core
#include <flutter/runtime_effect.glsl>
uniform vec2 inputSize;
uniform vec2 canvasSize;

uniform sampler2D content;
uniform sampler2D desktopWallpaper;
uniform vec2 lensSize;
#define size lensSize
uniform vec2 offset;
uniform vec4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
float sampledYScale;
float radiusAt(vec2 coord, vec4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}
float sdRoundedRect(vec2 coord, vec2 halfSize, float radius) {
    vec2 cornerCoord = abs(coord) - (halfSize - vec2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}
vec2 gradSdRoundedRect(vec2 coord, vec2 halfSize, float radius) {
    vec2 cornerCoord = abs(coord) - (halfSize - vec2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * vec2(gradX, 1.0 - gradX);
    }
}
// Native rounded-superellipse parameters are computed by the current engine.
// The contour comprises a superellipse segment joined tangentially to a circle.
// Parameter convention: Flutter RoundSuperellipseParam (BSD-3-Clause).
uniform vec4 nativeClipInfo; // kind, all-corners-same, physical scale, reserved
uniform vec4 nativeClipParameters[28];

vec3 nativeOctantDistance(vec2 p, int base) {
    vec4 shape = nativeClipParameters[base];
    vec4 circle = nativeClipParameters[base + 1];
    float radius = nativeClipParameters[base + 2].x;
    float a = max(shape.z, 0.0001);
    float exponent = shape.w;
    if (exponent < 2.0) return vec3(0.0, 1.0, p.y - a);
    if (p.x > circle.x) {
        vec2 delta = p - circle.zw;
        float lengthDelta = length(delta);
        return vec3(delta / max(lengthDelta, 0.0001), lengthDelta - radius);
    }
    vec2 q = max(p / a, vec2(0.000001));
    vec2 powers = pow(q, vec2(exponent));
    float sum = max(powers.x + powers.y, 0.000000000001);
    float norm = pow(sum, 1.0 / exponent);
    vec2 gradient = pow(q, vec2(exponent - 1.0)) *
        pow(sum, 1.0 / exponent - 1.0) / a;
    float gradientLength = length(gradient);
    if (gradientLength < 0.000001) return vec3(0.0, 1.0, -a);
    return vec3(gradient / gradientLength, (norm - 1.0) / gradientLength);
}

vec3 nativeQuadrantDistance(vec2 p, int quadrant, bool mirror) {
    int base = quadrant * 7;
    vec4 frame = nativeClipParameters[base];
    vec2 scale = frame.zw;
    if (min(abs(scale.x), abs(scale.y)) < 0.00001)
        return vec3(0.0, 1.0, -1000000.0);
    vec2 normalized = (p - frame.xy) / scale;
    vec2 signs = vec2(1.0);
    if (mirror) {
        signs = sign(normalized);
        normalized = abs(normalized);
    } else if (min(normalized.x, normalized.y) < 0.0) {
        return vec3(0.0, 1.0, -1000000.0);
    }
    vec2 top = normalized - nativeClipParameters[base + 1].xy;
    bool useTop = top.y >= top.x;
    vec2 octant = useTop ? top :
        (normalized - nativeClipParameters[base + 4].xy).yx;
    vec3 value = nativeOctantDistance(octant, base + (useTop ? 1 : 4));
    vec2 gradient = (useTop ? value.xy : value.yx) * signs / scale;
    float gradientLength = max(length(gradient), 0.00001);
    return vec3(gradient / gradientLength, value.z / gradientLength);
}

vec3 materialContour(vec2 localPosition) {
    if (nativeClipInfo.x < 0.5) {
        vec2 centered = localPosition - lensSize * 0.5;
        float radius = radiusAt(centered, cornerRadii);
        vec2 normal = gradSdRoundedRect(centered, lensSize * 0.5, radius);
        return vec3(normal / max(length(normal), 0.00001),
            sdRoundedRect(centered, lensSize * 0.5, radius));
    }
    float physicalScale = max(nativeClipInfo.z, 0.00001);
    vec2 local = localPosition / physicalScale;
    vec3 result;
    if (nativeClipInfo.y > 0.5) {
        result = nativeQuadrantDistance(local, 0, true);
    } else {
        result = vec3(0.0, 1.0, -1000000.0);
        for (int quadrant = 0; quadrant < 4; ++quadrant) {
            vec3 candidate = nativeQuadrantDistance(local, quadrant, false);
            if (candidate.z > result.z) result = candidate;
        }
    }
    result.z *= physicalScale;
    return result;
}

float circleMap(float x) { return 1.0 - sqrt(1.0 - x * x); }
vec2 kyantRefractCoord(vec2 coord) {
    vec2 halfSize = size * 0.5;
    vec2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadii);
    vec3 nativeContour = materialContour(coord + offset);
    float sd = nativeClipInfo.x > 0.5 ? nativeContour.z : sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) return coord;
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    vec2 grad = normalize((nativeClipInfo.x > 0.5 ? nativeContour.xy : gradSdRoundedRect(centeredCoord, halfSize, gradRadius))
        + depthEffect * normalize(centeredCoord));
    return coord + d * grad;
}

uniform float tintStrength;
// Native scene buffers are premultiplied and may leave the Android wallpaper
// transparent. Preserve alpha, then resolve it over the actual live wallpaper.
uniform vec4 sceneToDesktop;
uniform vec2 desktopSize;
uniform vec2 sceneFlags;
uniform vec4 widgetPassToInput;
uniform vec4 widgetRaster;
vec4 readBackdropLinear(vec2 p) {
    if(sceneFlags.x==4.0) p=p*sceneToDesktop.xy+sceneToDesktop.zw;
    vec2 uv = clamp(p, vec2(0.5), max(canvasSize-vec2(0.5), vec2(0.5))) / max(canvasSize, vec2(1.0));
#ifdef IMPELLER_TARGET_OPENGLES
    if(sampledYScale<0.0) uv.y = 1.0-uv.y;
#endif
    // Explicit interpolation also handles external textures whose sampler
    // is supplied by the vendor engine. Never rely on its nearest defaults.
    vec2 texel = uv * inputSize - vec2(0.5);
    vec2 cell = floor(texel);
    vec2 f = fract(texel);
    vec2 lo = clamp(cell + vec2(0.5),vec2(0.5),inputSize-vec2(0.5))/inputSize;
    vec2 hi = clamp(cell + vec2(1.5),vec2(0.5),inputSize-vec2(0.5))/inputSize;
    vec4 top = mix(texture(content,lo),texture(content,vec2(hi.x,lo.y)),f.x);
    vec4 bottom = mix(texture(content,vec2(lo.x,hi.y)),texture(content,hi),f.x);
    return mix(top,bottom,f.y);
}
vec4 sampleBackdrop(vec2 p) {
    // Evaluate the footprint after the lens branch has reconverged.
    vec2 dx=dFdx(p),dy=dFdy(p);
    if(sceneFlags.x==4.0){dx*=sceneToDesktop.xy;dy*=sceneToDesktop.xy;}
    vec2 tx=dx*inputSize/canvasSize,ty=dy*inputSize/canvasSize;
    float footprint=max(length(tx),length(ty));
    vec4 base=readBackdropLinear(p);
    if(footprint<0.85) return base;
    vec2 ax=clamp(dx*0.5,vec2(-12.0),vec2(12.0));
    vec2 ay=clamp(dy*0.5,vec2(-12.0),vec2(12.0));
    return base*0.4+(readBackdropLinear(p+ax)+readBackdropLinear(p-ax)
      +readBackdropLinear(p+ay)+readBackdropLinear(p-ay))*0.15;
}

out vec4 fragColor;
void main() {
    sampledYScale=nativeClipInfo.w;
    vec2 coord = FlutterFragCoord().xy * canvasSize / max(inputSize,vec2(1.0));
    if(sceneFlags.x==5.0 && widgetRaster.z>0.5) {
        coord=FlutterFragCoord().xy * widgetRaster.xy / max(inputSize,vec2(1.0));
        coord=coord*widgetPassToInput.xy+widgetPassToInput.zw;
    }
    vec2 refracted=kyantRefractCoord(coord);
    vec4 c = sampleBackdrop(refracted);
    if(sceneFlags.x==1.0 || sceneFlags.x==3.0 || sceneFlags.x==5.0){
        vec2 uv=clamp((refracted*sceneToDesktop.xy+sceneToDesktop.zw)/desktopSize,vec2(0.0),vec2(1.0));
#ifdef IMPELLER_TARGET_OPENGLES
        if(sceneFlags.y<0.0)uv.y=1.0-uv.y;
#endif
        vec4 wallpaper=texture(desktopWallpaper,uv);
        c=vec4(c.rgb+wallpaper.rgb*(1.0-clamp(c.a,0.0,1.0)),1.0);
    }else c.a=1.0;
    vec2 centered = coord + offset - lensSize*0.5;
    float radius = radiusAt(centered, cornerRadii);
    vec3 actualContour = materialContour(coord + offset);
    float sd = actualContour.z;
    float lineWidth = max(0.75, lensSize.y*0.004);
    float rim = 1.0-smoothstep(0.0,lineWidth*1.8,abs(sd));
    vec2 n=actualContour.xy;
    n/=max(length(n),0.0001);
    float illumination=0.15+0.35*max(dot(n,normalize(vec2(-0.65,-1.0))),0.0);
    bool menuTint = tintStrength >= 2.0 || tintStrength <= -1.0;
    float opacity = clamp(tintStrength >= 2.0 ? tintStrength-2.0 : -tintStrength-1.0,0.0,1.0);
    float white=clamp((menuTint ? 0.0 : tintStrength)+rim*illumination,0.0,0.75);
    vec3 color=mix(c.rgb,vec3(c.a),white);
    if(menuTint) color=mix(color,vec3(tintStrength >= 2.0 ? c.a : 0.0),opacity);
    fragColor=vec4(color,c.a);
    // Material coverage must not depend on a vendor backdrop-window clip.
    // Modes: 0 Dock wallpaper (native clip preserved), 2 masked wallpaper,
    // 3 masked full desktop. Pixels outside the lens remain transparent.
    if(sceneFlags.x>=2.0){
        float aa=max(fwidth(sd),0.75);
        float coverage=1.0-smoothstep(-aa,aa,sd);
        fragColor*=coverage;
    }
}
