#version 330
#extension GL_ARB_separate_shader_objects : require
// Procedural animated nebula: domain-warped fbm clouds, a diagonal galactic band
// with glowing filaments and dark dust lanes, plus a dense field of micro stars.
// scenePos is centred on the screen, in units of the screen height (y down).
layout(std140) uniform DynamicTransforms { mat4 ModelViewMat; mat4 TextureMat; vec4 ColorModulator; vec3 ModelOffset; };
layout(location=0) in vec2 scenePos;
layout(location=1) flat in vec3 colorB;   // neon cyan
layout(location=2) flat in vec3 colorC;   // deep indigo
layout(location=3) flat in float sceneTime;
layout(location=4) in vec4 vertexColor;   // rgb = cosmic purple, a = star density
layout(location=0) out vec4 fragColor;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec2 hash22(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

const mat2 OCTAVE = mat2(1.62, 1.18, -1.18, 1.62);

float fbm4(vec2 p) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 4; i++) { s += a * noise(p); p = OCTAVE * p + vec2(1.7, 9.2); a *= 0.5; }
    return s / 0.9375;
}

float fbm6(vec2 p) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 6; i++) { s += a * noise(p); p = OCTAVE * p + vec2(3.1, 4.7); a *= 0.5; }
    return s / 0.984375;
}

float ridged(vec2 p) {
    float s = 0.0, a = 0.55;
    for (int i = 0; i < 5; i++) {
        float n = 1.0 - abs(noise(p) * 2.0 - 1.0);
        s += a * n * n;
        p = OCTAVE * p + vec2(5.3, 1.9);
        a *= 0.5;
    }
    return s;
}

// One layer of point stars on a jittered grid; returns rgb light.
vec3 starLayer(vec2 p, float cells, float threshold, float size, float t, float seed) {
    vec2 g = p * cells + seed;
    // Derivative first: it must not sit behind the per-cell early return.
    float pixel = max(fwidth(g.x), 1e-4);
    vec2 id = floor(g);
    vec2 f = fract(g);
    float h = hash12(id + seed * 7.0);
    if (h < threshold) return vec3(0.0);
    vec2 pos = 0.15 + 0.7 * hash22(id + seed);
    float sigma = max(size, pixel * 0.55);
    float d = length(f - pos);
    float energy = (size / sigma) * (size / sigma);
    float glow = exp(-d * d / (2.0 * sigma * sigma)) * energy;
    float rnd = fract(h * 91.7);
    float twinkle = 0.55 + 0.45 * sin(t * (0.8 + rnd * 2.6) + rnd * 60.0);
    vec3 tint = mix(vec3(1.0), rnd < 0.33 ? vec3(0.70, 0.86, 1.0) : rnd < 0.5 ? vec3(1.0, 0.86, 0.70) : vec3(0.92, 0.85, 1.0), 0.8);
    float bright = (h - threshold) / (1.0 - threshold);
    return tint * glow * twinkle * (0.35 + 0.65 * bright);
}

void main() {
    float t = sceneTime;
    vec2 p = scenePos;
    vec3 colorA = vertexColor.rgb;
    float starDensity = vertexColor.a;
    vec3 colorD = mix(colorB, vec3(1.0), 0.35);   // accent glow

    // Galactic band: rotate so the band runs from lower-left to upper-right.
    float ang = 0.36;
    mat2 rot = mat2(cos(ang), -sin(ang), sin(ang), cos(ang));
    vec2 q = rot * p;
    float bandWarp = 0.07 * sin(q.x * 2.3 + 0.6) + 0.04 * sin(q.x * 5.1 - 1.2);
    float bandCoord = (q.y - 0.02 + bandWarp) / 0.25;
    float band = exp(-bandCoord * bandCoord);

    // Domain warping, slowly flowing.
    float slow = t * 0.012;
    vec2 w1 = vec2(fbm4(q * 1.55 + vec2(0.0, slow)), fbm4(q * 1.55 + vec2(5.2, 1.3) - vec2(slow, 0.0)));
    vec2 w2 = vec2(fbm4(q * 2.1 + 2.6 * w1 + vec2(1.7, 9.2) + slow * 0.7),
                   fbm4(q * 2.1 + 2.6 * w1 + vec2(8.3, 2.8) - slow * 0.5));
    vec2 r = q * 2.4 + 2.2 * w2 + vec2(slow * 1.4, -slow * 0.6);

    float base = fbm6(r);
    float clouds = smoothstep(0.32, 0.92, base);
    float wide = smoothstep(0.25, 0.85, fbm4(q * 0.9 + w1 * 0.6 - slow * 0.3));
    float density = clouds * (0.22 + 1.05 * band) + wide * 0.22;

    float filaments = ridged(r * 1.45 + w1 * 1.2);
    filaments = pow(clamp(filaments, 0.0, 1.0), 3.2) * (0.25 + 0.95 * band);

    float lanes = smoothstep(0.50, 0.80, fbm4(r * 1.9 + vec2(7.1, 3.3))) * band;
    lanes *= smoothstep(0.15, 0.6, density) * 0.35;

    // Breathing glow pockets.
    float pulse = 0.85 + 0.15 * sin(t * 0.35 + base * 9.0);

    vec3 hue = mix(colorC, colorA, smoothstep(0.30, 0.85, w2.x));
    hue = mix(hue, colorB, smoothstep(0.52, 0.92, w2.y) * 0.9);
    vec3 emission = hue * density * 1.15 * pulse;
    emission += mix(colorA, colorB, smoothstep(0.35, 0.75, w1.y)) * filaments * 1.05;
    // Hot, nearly white core where the band is densest.
    float core = pow(clamp(density, 0.0, 1.2), 3.0) * band;
    emission += mix(colorD, vec3(1.0, 0.96, 1.0), 0.55) * core * 0.55;
    emission *= 1.0 - lanes * 0.82;
    // Filmic shoulder: bright cores keep their hue instead of clipping to white.
    emission = vec3(1.0) - exp(-emission * 1.15);

    // Micro stars, denser inside the band, dimmed by dust lanes.
    float starBoost = (0.55 + 1.3 * band) * (1.0 - lanes * 0.7);
    vec3 stars = vec3(0.0);
    stars += starLayer(p, 26.0, 1.0 - 0.10 * starDensity, 0.040, t, 1.0) * 1.1;
    stars += starLayer(p, 70.0, 1.0 - 0.16 * starDensity * starBoost, 0.050, t * 1.3, 17.0) * 0.9;
    stars += starLayer(p, 160.0, 1.0 - 0.22 * starDensity * starBoost, 0.070, t * 0.7, 41.0) * 0.75 * starBoost;
    emission += stars;

    // Lanes also absorb the sky behind them.
    float absorb = lanes * 0.45;
    float glow = max(max(emission.r, emission.g), emission.b);
    float alpha = clamp(max(glow, absorb), 0.0, 1.0);
    if (alpha < 0.002) discard;
    vec3 color = emission / max(alpha, 1e-3);
    fragColor = vec4(min(color, vec3(1.0)), alpha) * ColorModulator;
}
