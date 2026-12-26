#version 330
#extension GL_ARB_separate_shader_objects : require
// Ringed planet, its rings, mutual shadows, atmosphere and a small moon, all in
// one pass so the front ring always crosses in front of the sphere.
// scenePos is in planet radii, in the planet's tilted frame (x right, y down).
layout(std140) uniform DynamicTransforms { mat4 ModelViewMat; mat4 TextureMat; vec4 ColorModulator; vec3 ModelOffset; };
layout(location=0) in vec2 scenePos;
layout(location=1) flat in vec3 lightColor;   // lit surface
layout(location=2) flat in vec3 darkColor;    // shadowed surface
layout(location=3) flat in float sceneTime;
layout(location=4) in vec4 vertexColor;       // rgb = accent glow, a = opacity
layout(location=5) flat in float sceneFlag;   // 1 = lone sphere, 2 = rings opened wider
layout(location=0) out vec4 fragColor;

const float PI = 3.14159265;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1, 0)), u.x), mix(hash12(i + vec2(0, 1)), hash12(i + vec2(1, 1)), u.x), u.y);
}

float fbm(vec2 p) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 5; i++) { s += a * noise(p); p = p * 2.03 + vec2(1.3, 7.1); a *= 0.5; }
    return s;
}

float band(float x, float a, float b, float aa) {
    return smoothstep(a - aa, a + aa, x) * (1.0 - smoothstep(b - aa, b + aa, x));
}

float ringDensity(float rr, float aa) {
    float d = 0.0;
    d += 0.30 * band(rr, 1.30, 1.43, aa);
    d += 0.82 * band(rr, 1.47, 1.86, aa);
    d += 0.10 * band(rr, 1.86, 1.92, aa);
    d += 0.62 * band(rr, 1.92, 2.22, aa);
    d += 0.34 * band(rr, 2.27, 2.31, aa);
    // Fine grooves, faded out before they would alias.
    float groove = noise(vec2(rr * 70.0, 0.5)) * 0.6 + noise(vec2(rr * 190.0, 3.5)) * 0.4;
    float detail = clamp(1.0 - aa * 90.0, 0.0, 1.0);
    return d * mix(1.0, 0.55 + 0.75 * groove, detail);
}

// Back-to-front "over" with premultiplied colour.
void over(inout vec4 dst, vec4 src) { dst = src + dst * (1.0 - src.a); }

void main() {
    vec2 p = scenePos;
    float t = sceneTime;
    vec3 accent = vertexColor.rgb;
    vec3 ringColor = mix(lightColor, accent, 0.22) * 0.92;
    bool bodyOnly = sceneFlag > 0.5 && sceneFlag < 1.5;
    float FLAT = sceneFlag > 1.5 ? 0.46 : 0.27;
    float moonRadius = 4.2 / 46.0;
    vec3 L = normalize(vec3(-0.55, 0.48, 0.68));     // x right, y up, z to viewer
    float K = sqrt(1.0 - FLAT * FLAT);
    vec3 N = vec3(0.0, -K, -FLAT);                     // ring plane normal
    vec3 V = vec3(0.0, -FLAT, K);                      // in-plane axis that is not x

    float r = length(p);
    float px = max(fwidth(r), 1e-4);
    vec4 acc = vec4(0.0);

    // Atmospheric halo behind everything, brighter on the lit limb.
    vec2 dir = p / max(r, 1e-4);
    float litSide = clamp(dot(vec2(dir.x, -dir.y), normalize(L.xy)) * 0.5 + 0.6, 0.0, 1.0);
    float halo = exp(-max(r - 1.0, 0.0) * 7.0) * smoothstep(0.92, 1.0, r) * (0.18 + 0.55 * litSide);
    over(acc, vec4(accent * halo, halo));

    // Moon on an inclined orbit; behind the planet half of the time.
    float ma = t * 0.22 + 1.2;
    vec2 mc = vec2(cos(ma) * 2.9, sin(ma) * 2.9 * 0.3);
    bool moonFront = sin(ma) > 0.0;
    vec4 moon = vec4(0.0);
    {
        vec2 d = (p - mc) / moonRadius;
        float md = length(d);
        float cover = 1.0 - smoothstep(1.0 - px / moonRadius, 1.0 + px / moonRadius, md);
        if (cover > 0.0) {
            vec3 n = vec3(d.x, -d.y, sqrt(max(0.0, 1.0 - md * md)));
            float lit = smoothstep(-0.1, 0.6, dot(n, L));
            float craters = fbm(d * 2.2 + 11.0);
            vec3 base = mix(darkColor, lightColor, 0.45 + 0.25 * craters);
            vec3 c = mix(base * 0.12, base, lit) + accent * pow(1.0 - n.z, 3.0) * 0.4;
            moon = vec4(c * cover, cover);
        }
    }
    if (bodyOnly) moon = vec4(0.0);
    if (!moonFront) over(acc, moon);

    // Ring sample shared by back and front halves.
    float rr = length(vec2(p.x, p.y / FLAT));
    float raa = max(fwidth(rr), 1e-4);
    float density = bodyOnly ? 0.0 : ringDensity(rr, raa);
    vec4 ring = vec4(0.0);
    if (density > 0.001) {
        float sa = clamp(p.y / max(rr * FLAT, 1e-4), -1.0, 1.0);
        float ca = clamp(p.x / max(rr, 1e-4), -1.0, 1.0);
        float angle = atan(sa, ca);
        vec3 P = vec3(p.x, -p.y, p.y * K / FLAT);
        // Planet shadow on the ring.
        float along = dot(P, L);
        float perp = length(P - along * L);
        float shadow = along < 0.0 ? 1.0 - smoothstep(0.94, 1.06, perp) : 0.0;
        float lit = 0.62 + 0.38 * cos(angle - 2.5);
        float shimmer = mod(t * 0.35, 2.0 * PI);
        float diff = abs(atan(sin(angle - shimmer), cos(angle - shimmer)));
        float glint = exp(-diff * diff * 6.0) * 0.35;
        vec3 tone = mix(ringColor, accent, smoothstep(1.9, 2.3, rr) * 0.35);
        tone = mix(tone * lit, vec3(1.0), glint) * (1.0 - 0.82 * shadow);
        float a = clamp(density * (0.8 + 0.2 * lit), 0.0, 1.0);
        ring = vec4(tone * a, a);
    }
    bool ringBack = p.y < 0.0;
    if (ringBack) over(acc, ring);

    // Sphere.
    float cover = 1.0 - smoothstep(1.0 - px, 1.0 + px * 0.5, r);
    if (cover > 0.0) {
        float rc = min(r, 0.9999);
        vec3 n = vec3(p.x, -p.y, sqrt(max(0.0, 1.0 - rc * rc)));
        float lat = asin(clamp(n.y, -1.0, 1.0));
        float lon = atan(n.x, n.z) + t * 0.05;
        float turb = fbm(vec2(lon * 2.2, lat * 9.0) + vec2(t * 0.02, 0.0)) - 0.5;
        float bands = 0.5 + 0.5 * sin(lat * 9.5 + sin(lat * 23.0 + t * 0.05) * 0.55 + 1.3 + turb * 1.6);
        bands = bands * 0.78 + 0.22 * (0.5 + 0.5 * sin(lat * 37.0 + 0.7 + turb * 2.5));
        vec3 surface = mix(darkColor, lightColor, 0.28 + 0.60 * bands);
        surface = mix(surface, mix(ringColor, accent, 0.5), smoothstep(0.72, 1.0, bands) * 0.45);

        // Great storm, drifting with the rotation.
        float stormLon = atan(sin(lon - t * 0.06 - 0.8), cos(lon - t * 0.06 - 0.8));
        vec2 sd = vec2(stormLon * cos(lat) / 0.22, (lat + 0.34) / 0.09);
        float storm = exp(-dot(sd, sd));
        float swirl = 0.5 + 0.5 * sin(atan(sd.y, sd.x) * 3.0 + length(sd) * 6.0 - t * 0.8);
        surface = mix(surface, mix(lightColor, accent, 0.35 + 0.3 * swirl), storm * 0.75);

        float diffuse = dot(n, L);
        float light = 0.04 + 0.96 * smoothstep(-0.12, 0.62, diffuse);
        light *= 0.62 + 0.38 * n.z;

        // Ring shadow on the sphere.
        float denom = dot(L, N);
        if (!bodyOnly && abs(denom) > 1e-3) {
            float tt = -dot(n, N) / denom;
            if (tt > 0.0) {
                vec3 Q = n + tt * L;
                float qr = length(vec2(Q.x, dot(Q, V)));
                light *= 1.0 - 0.75 * clamp(ringDensity(qr, 0.01), 0.0, 1.0);
            }
        }
        vec3 night = darkColor * 0.28 + accent * 0.02;
        vec3 color = mix(night, surface, light);
        // Soft specular sheen and a cold fresnel rim.
        vec3 H = normalize(L + vec3(0.0, 0.0, 1.0));
        color += lightColor * pow(max(dot(n, H), 0.0), 24.0) * 0.18;
        float fres = pow(1.0 - n.z, 2.6);
        color = mix(color, accent, fres * (0.25 + 0.55 * clamp(diffuse + 0.4, 0.0, 1.0)));
        over(acc, vec4(color * cover, cover));
    }

    if (!ringBack) over(acc, ring);
    if (moonFront) over(acc, moon);

    if (acc.a < 0.002) discard;
    fragColor = vec4(acc.rgb / acc.a, acc.a * vertexColor.a) * ColorModulator;
}
