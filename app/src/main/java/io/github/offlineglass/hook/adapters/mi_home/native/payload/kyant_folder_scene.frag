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
uniform float refractionAmount; // signed displacement in filter pixels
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
uniform vec2 folderAxisScale; // zero preserves existing Dock/menu/widget contours
uniform float dockCurve; // 0 for unrelated surfaces. Desktop G2 encodes 1 + strength / 100.

float nativeArcWeight(vec2 p, int base) {
    vec4 circle = nativeClipParameters[base + 1];
    float radius = nativeClipParameters[base + 2].x;
    if (radius <= 0.0001) return float(p.x > circle.x);
    vec2 normalAtJoin = (circle.xy - circle.zw) / radius;
    float along = dot(p - circle.xy, vec2(normalAtJoin.y, -normalAtJoin.x));
    float width = max(0.75, radius * 0.35);
    return smoothstep(-width, width, along);
}

// For the symmetric native shape, most fragments take exactly the same
// segment in both contours. Only recompute where the optical join differs.
bool needsOpticalContour(vec2 localPosition) {
    if (nativeClipInfo.y < 0.5) return true;
    vec2 scale = min(folderAxisScale.x,folderAxisScale.y)>0.0
        ? folderAxisScale : vec2(max(nativeClipInfo.z,0.00001));
    vec4 frame = nativeClipParameters[0];
    if (min(abs(frame.z),abs(frame.w)) < 0.00001) return false;
    vec2 normalized = abs((localPosition/scale-frame.xy)/frame.zw);
    vec2 top = normalized-nativeClipParameters[1].xy;
    bool upper = top.y>=top.x;
    int base = upper ? 1 : 4;
    vec2 octant = upper ? top : (normalized-nativeClipParameters[4].xy).yx;
    if (nativeClipParameters[base].w < 2.0) return false;
    return nativeArcWeight(octant,base)!=float(octant.x>nativeClipParameters[base+1].x);
}

vec3 nativeOctantDistance(vec2 p, int base, bool smoothJoin) {
    vec4 shape = nativeClipParameters[base];
    vec4 circle = nativeClipParameters[base + 1];
    float radius = nativeClipParameters[base + 2].x;
    float a = max(shape.z, 0.0001);
    float exponent = shape.w;
    if (exponent < 2.0) return vec3(0.0, 1.0, p.y - a);
    float arcWeight = p.x > circle.x ? 1.0 : 0.0;
    if (smoothJoin) arcWeight = nativeArcWeight(p,base);
    vec3 arc = vec3(0.0);
    if (arcWeight > 0.0) {
        vec2 delta = p - circle.zw;
        float lengthDelta = length(delta);
        arc = vec3(delta / max(lengthDelta, 0.0001), lengthDelta - radius);
        if (arcWeight >= 1.0) return arc;
    }
    vec2 q = max(p / a, vec2(0.000001));
    vec2 powers = pow(q, vec2(exponent));
    float sum = max(powers.x + powers.y, 0.000000000001);
    float norm = pow(sum, 1.0 / exponent);
    // All q components are strictly positive. Reuse the powers already
    // evaluated for the distance when computing the analytic gradient.
    vec2 gradient = (powers / q) * (norm / (sum * a));
    float gradientLength = length(gradient);
    vec3 power = gradientLength < 0.000001 ? vec3(0.0, 1.0, -a)
        : vec3(gradient / gradientLength, (norm - 1.0) / gradientLength);
    return mix(power, arc, arcWeight);
}

vec3 nativeQuadrantDistance(vec2 p, int quadrant, bool mirror, bool smoothJoin) {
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
    vec3 value = nativeOctantDistance(octant, base + (useTop ? 1 : 4), smoothJoin);
    vec2 gradient = (useTop ? value.xy : value.yx) * signs / scale;
    float gradientLength = max(length(gradient), 0.00001);
    return vec3(gradient / gradientLength, value.z / gradientLength);
}

vec3 roundedContour(vec2 centered, vec2 halfSize, float radius) {
    vec2 normal = gradSdRoundedRect(centered, halfSize, radius);
    return vec3(normal / max(length(normal), 0.00001),
        sdRoundedRect(centered, halfSize, radius));
}

// DESKTOP_GLASMIO_OPTICS

vec3 materialContour(vec2 localPosition, bool smoothJoin) {
    bool scaled = min(folderAxisScale.x,folderAxisScale.y) > 0.0;
    vec2 axes = scaled ? folderAxisScale : vec2(1.0);
    float density = max(nativeClipInfo.z, 0.00001);
    vec2 local = localPosition / axes;
    vec2 halfSize = lensSize * 0.5 / axes;
    vec2 centered = local - halfSize;
    float radius = radiusAt(centered,cornerRadii) / (scaled ? density : 1.0);
    vec3 value;
    if (dockCurve > 0.0) {
        float aspect = radiusAt(centered,nativeClipParameters[0]);
        value = desktopG2(centered,halfSize,vec2(radius,radius*aspect),dockCurve-1.0);
    } else if (nativeClipInfo.x < 0.5) {
        value = roundedContour(centered,halfSize,radius);
    } else {
        // Preserve the separate shortcut menu / search path.
        vec2 logical = scaled ? local : local / density;
        if (nativeClipInfo.y > 0.5) value = nativeQuadrantDistance(logical,0,true,smoothJoin);
        else {
            value = vec3(0.0,1.0,-1000000.0);
            for (int quadrant=0;quadrant<4;++quadrant) {
                vec3 candidate = nativeQuadrantDistance(logical,quadrant,false,smoothJoin);
                if (candidate.z > value.z) value = candidate;
            }
        }
        if (!scaled) value.z *= density;
    }
    if (!scaled) return value;
    vec2 gradient = value.xy / axes;
    return vec3(gradient,value.z) / max(length(gradient),0.00001);
}

uniform float tintStrength;
// Native scene buffers are premultiplied and may leave the Android wallpaper
// transparent. Preserve alpha, then resolve it over the actual live wallpaper.
uniform vec4 sceneToDesktop;
uniform vec2 desktopSize;
uniform vec2 sceneFlags;
uniform float edgeAppearance;
uniform vec4 tiltedTextureToLocal;
uniform vec4 tiltedTextureToDesktop;
uniform vec4 baseColor;
uniform float desktopBlur;
uniform float linearBackdrop;
uniform float desktopGlassRole; // 0 other, 1 Dock, 2 folder, 3 desktop widget
uniform vec4 projectionSlope; // local XY, desktop XY
uniform vec2 projectionIntercept;
uniform float glasmio; // Reserved to keep the desktop uniform layout stable.
uniform float glasmioDarkWeight; // system theme, 0 light / 1 dark

float perspectiveWeight(vec2 coord, vec2 slope, float intercept) {
    float weight=dot(coord,slope)+intercept;
    return weight<0.0 ? min(weight,-0.00001) : max(weight,0.00001);
}

vec2 localPlane(vec2 coord, out mat2 basis) {
    basis=mat2(tiltedTextureToLocal.xy,tiltedTextureToLocal.zw);
    vec2 local=basis*coord+offset;
    if(sceneFlags.x==7.0) {
        float w=perspectiveWeight(coord,projectionSlope.xy,projectionIntercept.x);
        local/=w;
        basis=(basis-outerProduct(local,projectionSlope.xy))/w;
    }
    return local;
}

vec2 desktopPlane(vec2 coord, out mat2 basis) {
    basis=mat2(tiltedTextureToDesktop.xy,tiltedTextureToDesktop.zw);
    vec2 desktop=basis*coord+sceneToDesktop.zw;
    if(sceneFlags.x==7.0) {
        float w=perspectiveWeight(coord,projectionSlope.zw,projectionIntercept.y);
        desktop/=w;
        basis=(basis-outerProduct(desktop,projectionSlope.zw))/w;
    }
    return desktop;
}

vec3 tiltedContour(vec2 local, mat2 textureToLocal, bool smoothJoin) {
    vec3 value=materialContour(local,smoothJoin);
    vec2 gradient=transpose(textureToLocal)*value.xy;
    float norm=max(length(gradient),0.00001);
    return vec3(gradient/norm,value.z/norm);
}

float circleMap(float x) { return 1.0 - sqrt(1.0 - x * x); }
float pixelRefraction(float inward, float join) {
    if(inward>=join) return circleMap(1.0-inward);
    // Join the optical profile tangentially over the first raster pixel.
    // This keeps its center ray at the rim and removes the infinite slope.
    float root = sqrt(join*(2.0-join));
    float slope = join*(1.0-join)/root;
    float x = inward/join;
    return 1.0-x*x*((3.0-2.0*x)*root+(x-1.0)*slope);
}
vec2 kyantRefractCoord(vec2 coord, vec3 nativeContour, float pixelJoin, bool stabilizeNormal) {
    float sd = nativeContour.z;
    if (-sd >= refractionHeight) return coord;
    vec2 halfSize = size * 0.5;
    vec2 centeredCoord = (coord + offset) - halfSize;
    bool useMaterialContour = nativeClipInfo.x > 0.5 || folderAxisScale.x > 0.0 || dockCurve > 0.0;
    sd = min(sd, 0.0);
    float d = pixelRefraction(-sd/refractionHeight,pixelJoin) * refractionAmount;
    vec2 normal = nativeContour.xy;
    if (!useMaterialContour) {
        float radius = radiusAt(centeredCoord, cornerRadii);
        normal = gradSdRoundedRect(centeredCoord, halfSize, min(radius * 1.5, min(halfSize.x, halfSize.y)));
    }
    vec2 direction = normal + depthEffect * centeredCoord / max(length(centeredCoord), 0.00001);
    float minimumLength = stabilizeNormal ? 0.25 : 0.00001;
    return coord + d * direction / max(length(direction), minimumLength);
}

vec2 backdropUv(vec2 p) {
    if(sceneFlags.x==4.0) p=p*sceneToDesktop.xy+sceneToDesktop.zw;
    vec2 uv = clamp(p, vec2(0.5), max(canvasSize-vec2(0.5), vec2(0.5))) / max(canvasSize, vec2(1.0));
#ifdef IMPELLER_TARGET_OPENGLES
    if(sampledYScale<0.0) uv.y = 1.0-uv.y;
#endif
    return uv;
}

vec4 readBackdropLinear(vec2 p) {
    vec2 uv=backdropUv(p);
    // The owned runtime sets this only after configuring its sampler.
    if(linearBackdrop>0.5) return texture(content,uv);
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
vec4 sampleBackdrop(vec2 p, vec2 dx, vec2 dy) {
    // Footprints are measured in texels. Tap offsets stay in filter space:
    // each lookup already applies the capture transform in backdropUv.
    vec2 texels = inputSize / canvasSize;
    if(sceneFlags.x==4.0) texels*=sceneToDesktop.xy;
    vec2 tx=dx*texels,ty=dy*texels;
    float footprint=max(length(tx),length(ty));
    vec4 base=readBackdropLinear(p);
    // At 1:1 the existing bilinear reconstruction is sufficient. Keep the
    // multi-tap kernel where the lens genuinely minifies the source.
    if(footprint<=1.03125) return base;
    vec2 ax=clamp(dx*0.5,vec2(-12.0),vec2(12.0));
    vec2 ay=clamp(dy*0.5,vec2(-12.0),vec2(12.0));
    return base*0.4+(readBackdropLinear(p+ax)+readBackdropLinear(p-ax)
      +readBackdropLinear(p+ay)+readBackdropLinear(p-ay))*0.15;
}

vec4 readWallpaper(vec2 p){
    vec2 desktop=p*sceneToDesktop.xy+sceneToDesktop.zw;
    if(sceneFlags.x==5.0||sceneFlags.x==7.0){
        mat2 basis;
        desktop=desktopPlane(p,basis);
    }
    vec2 uv=clamp(desktop/desktopSize,vec2(0.0),vec2(1.0));
#ifdef IMPELLER_TARGET_OPENGLES
    if(sceneFlags.y<0.0)uv.y=1.0-uv.y;
#endif
    return texture(desktopWallpaper,uv);
}
// Resolve the same point in both sources before weighting it. Blurring
// the scene alpha and wallpaper independently mixes different locations.
vec3 resolveDesktop(vec4 scene, vec2 p, bool hasWallpaper){
    if(!hasWallpaper || scene.a>=1.0) return scene.rgb;
    return scene.rgb + readWallpaper(p).rgb * (1.0-clamp(scene.a,0.0,1.0));
}

struct BackdropSampling {
    vec2 center;
    vec2 scale;
    vec2 inset;
    vec2 wallpaperCenter;
    mat2 wallpaperScale;
};

BackdropSampling backdropSampling(vec2 p, bool hasWallpaper) {
    vec2 extent=max(canvasSize,vec2(1.0));
    vec2 scale=1.0/extent;
    vec2 center=p*scale;
    if(sceneFlags.x==4.0){
        center=(p*sceneToDesktop.xy+sceneToDesktop.zw)*scale;
        scale*=sceneToDesktop.xy;
    }
#ifdef IMPELLER_TARGET_OPENGLES
    if(sampledYScale<0.0){center.y=1.0-center.y;scale.y=-scale.y;}
#endif
    mat2 wallpaperScale=mat2(1.0);
    vec2 wallpaperCenter=vec2(0.0);
    if(hasWallpaper){
        if(sceneFlags.x==5.0||sceneFlags.x==7.0) {
            wallpaperCenter=desktopPlane(p,wallpaperScale)/desktopSize;
        } else {
            wallpaperScale=mat2(vec2(sceneToDesktop.x,0.0),vec2(0.0,sceneToDesktop.y));
            wallpaperCenter=(wallpaperScale*p+sceneToDesktop.zw)/desktopSize;
        }
        wallpaperScale=mat2(wallpaperScale[0]/desktopSize,wallpaperScale[1]/desktopSize);
#ifdef IMPELLER_TARGET_OPENGLES
        if(sceneFlags.y<0.0){
            wallpaperCenter.y=1.0-wallpaperCenter.y;
            wallpaperScale[0].y=-wallpaperScale[0].y;
            wallpaperScale[1].y=-wallpaperScale[1].y;
        }
#endif
    }
    return BackdropSampling(center,scale,0.5/extent,wallpaperCenter,wallpaperScale);
}

vec4 sampleDesktopScene(BackdropSampling source, vec2 delta) {
    vec2 uv=clamp(source.center+delta,source.inset,1.0-source.inset);
    return texture(content,uv);
}
vec3 compositeDesktopTap(BackdropSampling source, vec4 scene, vec2 wallpaperDelta) {
    if(scene.a>=1.0) return scene.rgb;
    vec2 wall=clamp(source.wallpaperCenter+wallpaperDelta,vec2(0.0),vec2(1.0));
    return scene.rgb + texture(desktopWallpaper,wall).rgb*(1.0-clamp(scene.a,0.0,1.0));
}
vec3 sampleDesktop(BackdropSampling source, vec2 delta, bool hasWallpaper){
    vec4 scene=sampleDesktopScene(source,source.scale*delta);
    if(!hasWallpaper || scene.a>=1.0) return scene.rgb;
    return compositeDesktopTap(source,scene,source.wallpaperScale*delta);
}
vec3 sampleDesktopPair(BackdropSampling source, vec2 delta, mat2 wallpaperBasis, vec2 tap, bool hasWallpaper){
    vec4 positive=sampleDesktopScene(source,delta);
    vec4 negative=sampleDesktopScene(source,-delta);
    if(!hasWallpaper || min(positive.a,negative.a)>=1.0) return positive.rgb+negative.rgb;
    vec2 wallpaperDelta=wallpaperBasis*tap;
    return compositeDesktopTap(source,positive,wallpaperDelta)
        +compositeDesktopTap(source,negative,-wallpaperDelta);
}

vec3 sampleWarpedDesktop(vec2 p, bool hasWallpaper, vec2 dx, vec2 dy, float weight){
    if(weight<=0.0) return resolveDesktop(readBackdropLinear(p),p,hasWallpaper);
    vec2 offsets[4] = vec2[4](dx+3.0*dy,3.0*dx-dy,5.0*dx-7.0*dy,7.0*dx+5.0*dy);
    vec3 sum = vec3(0.0);
    if(linearBackdrop>0.5){
        BackdropSampling source=backdropSampling(p,hasWallpaper);
        for(int i=0;i<4;++i){
            vec2 d=offsets[i]*(1.0/16.0);
            sum+=sampleDesktopPair(source,source.scale*d,source.wallpaperScale,d,hasWallpaper);
        }
    } else {
        // Vendor-owned samplers still need explicit texel interpolation.
        for(int i=0;i<4;++i){
            vec2 d=offsets[i]*(1.0/16.0);
            vec2 a=p+d,b=p-d;
            sum+=resolveDesktop(readBackdropLinear(a),a,hasWallpaper)
                +resolveDesktop(readBackdropLinear(b),b,hasWallpaper);
        }
    }
    vec3 filtered=sum*0.125;
    if(weight>=1.0) return filtered;
    return mix(resolveDesktop(readBackdropLinear(p),p,hasWallpaper),filtered,weight);
}

// The narrow kernel uses the first three Gaussian quadrature points on each
// axis. It joins the wider kernel before its samples can leave texel gaps.
vec3 blurDesktopNarrow(BackdropSampling source, mat2 blurBasis, bool hasWallpaper){
    vec2 x=1.7320508*blurBasis[0],y=1.7320508*blurBasis[1];
    return sampleDesktop(source,vec2(0.0),hasWallpaper)*(4.0/9.0)
        +(sampleDesktop(source,-x,hasWallpaper)+sampleDesktop(source,+x,hasWallpaper)
        +sampleDesktop(source,-y,hasWallpaper)+sampleDesktop(source,+y,hasWallpaper))*(1.0/9.0)
        +(sampleDesktop(source,-x-y,hasWallpaper)+sampleDesktop(source,+x-y,hasWallpaper)
        +sampleDesktop(source,-x+y,hasWallpaper)+sampleDesktop(source,+x+y,hasWallpaper))*(1.0/36.0);
}

// The compact set covers moderate radii. The extra pairs refine wide
// radii, where sparse samples could leave visible repeated contours.
const vec2 gaussianOffsets[36]=vec2[36](
    vec2(0.312921,0.586803), vec2(-1.250899,1.457245), vec2(0.439019,-0.145846), vec2(0.467948,0.197405),
    vec2(1.631153,1.054383), vec2(0.499275,-0.536492), vec2(1.064306,1.574497), vec2(0.307750,-1.437454),
    vec2(0.144651,0.101116), vec2(0.960268,0.337412), vec2(0.991960,-0.533727), vec2(1.526991,-0.855814),
    vec2(0.141344,-0.533119), vec2(0.380438,1.239437), vec2(0.423827,1.848024), vec2(0.633963,-1.054704),
    vec2(1.822516,0.213202), vec2(0.871658,0.749085), vec2(1.070841,-0.094962), vec2(-0.051305,1.069577),
    vec2(-0.099931,1.906230), vec2(-0.781063,1.735782), vec2(0.608030,0.465288), vec2(0.108293,0.362632),
    vec2(2.124552,-0.451843), vec2(0.873184,1.119370), vec2(-0.175882,0.205519), vec2(0.357669,-0.818783),
    vec2(1.339508,0.654904), vec2(0.732519,0.023057), vec2(1.352441,0.184869), vec2(0.726095,-0.334526),
    vec2(0.467256,0.895516), vec2(0.074242,0.801124), vec2(0.957456,-0.899633), vec2(1.446202,-0.367320)
);
vec3 blurDesktopWide(BackdropSampling source, mat2 blurBasis, bool hasWallpaper, float extensionWeight){
    mat2 contentBasis=mat2(source.scale*blurBasis[0],source.scale*blurBasis[1]);
    mat2 wallpaperBasis=hasWallpaper ? source.wallpaperScale*blurBasis : mat2(0.0);
    vec3 sum=vec3(0.0);
    for(int i=0;i<20;++i){
        vec2 tap=gaussianOffsets[i];
        sum+=sampleDesktopPair(source,contentBasis*tap,wallpaperBasis,tap,hasWallpaper);
    }
    if(extensionWeight<=0.0) return sum*(1.0/40.0);
    vec3 extension=vec3(0.0);
    for(int i=20;i<36;++i){
        vec2 tap=gaussianOffsets[i];
        extension+=sampleDesktopPair(source,contentBasis*tap,wallpaperBasis,tap,hasWallpaper);
    }
    return (sum+extension*extensionWeight)/(40.0+32.0*extensionWeight);
}

vec3 desktopColor(vec2 p, float radius, bool hasWallpaper, vec2 dx, vec2 dy, bool warpedDesktop){
    if(radius<=0.0 && !warpedDesktop) return resolveDesktop(sampleBackdrop(p,dx,dy),p,hasWallpaper);
    // Switch based on input texels rather than logical dp. Baked widget
    // captures can map each filter unit to a different desktop texel scale.
    vec2 texelScale=inputSize/max(canvasSize,vec2(1.0));
    if(sceneFlags.x==4.0) texelScale*=abs(sceneToDesktop.xy);
    if(hasWallpaper){
        vec2 wallpaperScale=abs(sceneToDesktop.xy);
        if(sceneFlags.x==5.0||sceneFlags.x==7.0){
            mat2 basis;
            desktopPlane(p,basis);
            wallpaperScale=vec2(length(basis[0]),length(basis[1]));
        }
        texelScale=max(texelScale,wallpaperScale);
    }
    float footprint = warpedDesktop ? max(length(dx*texelScale),length(dy*texelScale)) : 0.0;
    float aaWeight = smoothstep(1.05,1.85,footprint);
    if(aaWeight>0.0){
        // Bound outliers at the optical silhouette without changing the center ray.
        float scale = min(1.0,24.0/footprint);
        dx *= scale;
        dy *= scale;
    }
    if(radius<=0.0) return sampleWarpedDesktop(p,hasWallpaper,dx,dy,aaWeight);
    float sigma=0.5773503*radius;
    float sigmaTexels=sigma*max(texelScale.x,texelScale.y);
    mat2 blurBasis=mat2(sigma);
    if(aaWeight>0.0){
        // Add the warped pixel's box covariance to the existing scene blur.
        // This reuses the Gaussian taps, including when the blur slider is nonzero.
        float w=aaWeight/12.0, variance=sigma*sigma;
        vec2 u=vec2(dx.x,dy.x),v=vec2(dx.y,dy.y);
        float xx=sqrt(variance+w*dot(u,u));
        float yx=w*dot(u,v)/xx;
        float yy=sqrt(max(variance,variance+w*dot(v,v)-yx*yx));
        blurBasis=mat2(vec2(xx,yx),vec2(0.0,yy));
    }
    BackdropSampling sampling=backdropSampling(p,hasWallpaper);
    float kernelRadius=max(sigmaTexels,min(footprint,24.0)*sqrt(aaWeight/12.0));
    float wide=smoothstep(0.60,1.15,kernelRadius);
    if(wide<=0.0) return blurDesktopNarrow(sampling,blurBasis,hasWallpaper);
    vec3 color=blurDesktopWide(sampling,blurBasis,hasWallpaper,smoothstep(8.0,15.0,kernelRadius));
    if(wide>=1.0) return color;
    return mix(blurDesktopNarrow(sampling,blurBasis,hasWallpaper),color,wide);
}

// Scene-only ROMs can provide a transparent pass over the system wallpaper.
// Keep filtered RGB and alpha together so missing pixels stay transparent.
vec4 sceneOnlyColor(vec2 p, float radius, vec2 dx, vec2 dy) {
    if(radius<=0.0) return sampleBackdrop(p,dx,dy);
    BackdropSampling source=backdropSampling(p,false);
    vec2 stepSize=radius*source.scale;
    vec2 x=vec2(stepSize.x,0.0),y=vec2(0.0,stepSize.y);
    return sampleDesktopScene(source,vec2(0.0))*0.5
        +(sampleDesktopScene(source,-x)+sampleDesktopScene(source,x)
        +sampleDesktopScene(source,-y)+sampleDesktopScene(source,y))*0.125;
}

/* Desktop fog disabled. Keep the former sampler for reference.
// DESKTOP_GLASMIO_FOG
vec4 desktopFog(vec4 ray, vec2 p, float dp, bool sceneOnly, bool wallpaper) {
    if (glasmio <= 0.0) return ray;
    BackdropSampling source = backdropSampling(p, wallpaper);
    vec2 spread = desktopFogSpread(dp * max(8.0, 1.6 * desktopBlur), 0.0);
    vec4 sum = vec4(0.0);
    for (int i = 0; i < 16; ++i) {
        vec2 d = fogPairs[i] * spread.x + vec2(i < 8 ? spread.y : -spread.y);
        vec2 delta = source.scale * d;
        if (sceneOnly) {
            sum += sampleDesktopScene(source, delta) + sampleDesktopScene(source, -delta);
        } else {
            sum += vec4(sampleDesktopPair(source, delta, source.wallpaperScale, d, wallpaper), 2.0);
        }
    }
    return desktopFogBlend(ray, sum * (1.0 / 32.0), glasmioDarkWeight, glasmio);
}

*/
vec2 tiltedRefractCoord(vec2 coord, vec2 local, mat2 basis, vec3 contour, float pixelJoin) {
    if(-contour.z>=refractionHeight) return coord;
    vec2 centered=local-lensSize*0.5;
    vec2 depth=transpose(basis)*centered;
    vec2 direction=contour.xy+depthEffect*depth/max(length(depth),0.00001);
    float amount=pixelRefraction(max(-contour.z,0.0)/refractionHeight,pixelJoin)*refractionAmount;
    float minimumLength=pixelJoin>0.0 ? 0.25 : 0.00001;
    return coord+amount*direction/max(length(direction),minimumLength);
}

// Finish on the visible contour, never the refracted ray.
// glasmioRim already shades the sides and the bright band in the same strip.
vec4 finishDesktopGlass(vec3 color, vec3 shape, float aa, float dp, float darkWeight, float opacity) {
    vec2 ink = desktopInk(shape.z, aa, 0.53333333 * dp);
    if (edgeAppearance < 8.0)
        color = glasmioRim(color, ink.y, shape.x, darkWeight);
    float alpha = opacity * (sceneFlags.x >= 2.0 ? ink.x : 1.0);
    return vec4(clamp(color, 0.0, 1.0) * alpha, alpha);
}

out vec4 fragColor;
void main() {
    // Snapshot coverage was unavailable or could not be mapped to this frame.
    if(sceneFlags.x==6.0) {
        fragColor=vec4(0.0);
        return;
    }
    sampledYScale=nativeClipInfo.w;
    vec2 coord = FlutterFragCoord().xy * canvasSize / max(inputSize,vec2(1.0));
    bool tilted=sceneFlags.x==5.0||sceneFlags.x==7.0;
    bool folder = desktopGlassRole == 2.0;
    bool widget = desktopGlassRole == 3.0;
    bool menu = desktopGlassRole == 0.0 && (tintStrength >= 2.0 || tintStrength <= -1.0);
    bool warpedDesktop = (folder || widget) && refractionAmount != 0.0 && refractionHeight > 0.0;
    float spaceScale=tilted ? refractionHeight/18.0 : nativeClipInfo.z;
    float pxPerDp=clamp(spaceScale,0.25,8.0);
    // Project once per fragment. Coverage, refraction and edge light all
    // operate on the same (unrefracted) plane and its Jacobian.
    mat2 localBasis = mat2(1.0);
    vec2 localPosition = coord + offset;
    if (tilted) localPosition = localPlane(coord,localBasis);
    float menuInterior = 0.0, menuDepth = 0.0;
    if (menu && !tilted) {
        // This rectangle lies completely inside all four rounded corners.
        // Deep inside it no refraction or rim is possible. Avoid evaluating
        // an octant's local distance past its valid edge neighbourhood.
        float radius = max(max(cornerRadii.x,cornerRadii.y),max(cornerRadii.z,cornerRadii.w));
        vec2 edgeDepth = min(localPosition,lensSize-localPosition);
        menuDepth = min(edgeDepth.x,edgeDepth.y);
        menuInterior = menuDepth - radius;
    }
    float edgeBand = max(refractionHeight,4.25*pxPerDp);
    bool flatMenuInterior = menu && menuInterior > edgeBand + 2.0;
    vec3 actualContour = flatMenuInterior ? vec3(0.0,0.0,-menuInterior)
        : tilted ? tiltedContour(localPosition,localBasis,false) : materialContour(localPosition,false);
    float sd = actualContour.z;
    // A distance branch must not widen the coverage ramp inside a folder.
    // Its actual contour normal gives the footprint of one raster pixel.
    vec2 pixelFootprint = abs(dFdx(coord)) + abs(dFdy(coord));
    float normalPixel = max(dot(abs(actualContour.xy),pixelFootprint),0.75);
    // Euclidean distance per screen pixel keeps the feather independent
    // of the edge angle. Bound non-distance gradients at interior joins.
    float nominal = max(length(actualContour.xy * pixelFootprint), 0.0001);
    float aa = clamp(length(vec2(dFdx(sd),dFdy(sd))), 0.8 * nominal, 1.6 * nominal);
    bool outside=sceneFlags.x>=2.0 && sd>=aa;
    // The antialiasing paths need derivatives from all lanes of each quad.
    bool needsFootprint = desktopBlur<=0.0 || warpedDesktop;
    if(!needsFootprint && outside){
        fragColor=vec4(0.0);
        return;
    }
    vec2 refracted=coord;
    if(refractionAmount!=0.0){
        float pixelJoin = warpedDesktop ? min(0.85*normalPixel/refractionHeight,0.08) : 0.0;
        vec3 opticalContour = actualContour;
        if(dockCurve == 0.0 && warpedDesktop && nativeClipInfo.x > 0.5 &&
            needsOpticalContour(localPosition))
            opticalContour = tilted ? tiltedContour(localPosition,localBasis,true) : materialContour(localPosition,true);
        refracted=tilted ? tiltedRefractCoord(coord,localPosition,localBasis,opticalContour,pixelJoin)
            : kyantRefractCoord(coord,opticalContour,pixelJoin,warpedDesktop);
    }
    vec2 dx=vec2(0.0),dy=vec2(0.0);
    if(needsFootprint){dx=dFdx(refracted);dy=dFdy(refracted);}
    if(outside){
        fragColor=vec4(0.0);
        return;
    }
    bool sceneOnly=sceneFlags.y==2.0;
    float surfaceAlpha=1.0;
    vec3 backdrop;
    if(baseColor.a==1.0){
        // Both compositing equations discard the entire background here.
        // Keep the same coverage, inset stroke, tint and specular pass.
        backdrop=baseColor.rgb;
    }else if(sceneOnly){
        vec4 scene=sceneOnlyColor(refracted,desktopBlur*pxPerDp,dx,dy);
        // scene=desktopFog(scene,coord,pxPerDp,true,false);
        float tint=clamp(baseColor.a,0.0,1.0);
        surfaceAlpha=tint+scene.a*(1.0-tint);
        backdrop=(baseColor.rgb*tint+scene.rgb*(1.0-tint))/max(surfaceAlpha,0.0001);
    }else{
        bool hasWallpaper=sceneFlags.x==1.0 || sceneFlags.x==3.0 || tilted;
        backdrop=desktopColor(refracted,desktopBlur*pxPerDp,hasWallpaper,dx,dy,warpedDesktop);
        // backdrop=desktopFog(vec4(backdrop,1.0),coord,pxPerDp,false,hasWallpaper).rgb;
        backdrop=mix(backdrop,baseColor.rgb,baseColor.a);
    }
    // Keep the shortcut menu and compact search wash independent of desktop fill.
    if (menu) {
        bool nightTint = tintStrength <= -1.0;
        float opacity = clamp(nightTint ? -tintStrength - 1.0 : tintStrength - 2.0, 0.0, 1.0);
        backdrop = mix(backdrop, vec3(nightTint ? 0.0 : 1.0), opacity);
    } else if (desktopGlassRole == 0.0) {
        backdrop = mix(backdrop, vec3(1.0), tintStrength);
    }
    fragColor = finishDesktopGlass(backdrop, actualContour, aa, pxPerDp, glasmioDarkWeight, surfaceAlpha);
}
