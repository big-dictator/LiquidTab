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
