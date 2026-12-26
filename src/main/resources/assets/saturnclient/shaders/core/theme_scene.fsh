#version 330
#extension GL_ARB_separate_shader_objects : require
// Full-screen backdrops for the themed GUI looks, one scene per sceneFlag:
// 1 Edgerunners, 2 Waifu, 3 Evangelion, 4 Jujutsu, 5 Chainsaw, 6 Black Hole,
// 7 Last Train, 8 High Tide, 9 Lantern River, 10 Summer Roof, 11 Stormfront,
// 12 Stargazer, 13 Spirit Grove, 14 Ember Peak, 15 Sky Isles, 16 Aurora Gate.
// scenePos is centred on the screen, in units of the screen height (y down).
// Focal points sit right of the centre: the planet covers the middle.
layout(std140) uniform DynamicTransforms { mat4 ModelViewMat; mat4 TextureMat; vec4 ColorModulator; vec3 ModelOffset; };
layout(location=0) in vec2 scenePos;
layout(location=1) flat in vec3 colorB;       // theme secondary
layout(location=2) flat in vec3 colorC;       // theme tertiary
layout(location=3) flat in float sceneTime;
layout(location=4) in vec4 vertexColor;       // rgb = theme primary, a = opacity
layout(location=5) flat in float sceneFlag;
layout(location=0) out vec4 fragColor;

const float TAU = 6.2831853;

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
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(hash12(i), hash12(i + vec2(1, 0)), u.x), mix(hash12(i + vec2(0, 1)), hash12(i + vec2(1, 1)), u.x), u.y);
}

const mat2 OCTAVE = mat2(1.62, 1.18, -1.18, 1.62);

float fbm(vec2 p) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 5; i++) { s += a * noise(p); p = OCTAVE * p + vec2(3.1, 4.7); a *= 0.5; }
    return s / 0.96875;
}

mat2 rot(float a) { float c = cos(a), s = sin(a); return mat2(c, s, -s, c); }

// Size-independent star field: small stars keep their light when they shrink below a pixel.
vec3 stars(vec2 p, float cells, float amount, float size, float px, float t) {
    vec2 g = p * cells, id = floor(g), f = fract(g);
    float h = hash12(id + cells);
    if (h > amount) return vec3(0.0);
    float sigma = max(size, px * cells * 0.6);
    vec2 d = f - (0.2 + 0.6 * hash22(id + cells * 3.0));
    float k = fract(h * 917.0);
    float light = exp(-dot(d, d) / (2.0 * sigma * sigma)) * (size * size) / (sigma * sigma);
    return mix(vec3(0.70, 0.82, 1.0), vec3(1.0, 0.88, 0.74), k) * light * (0.65 + 0.35 * sin(t * (0.6 + 2.0 * k) + k * 50.0)) * (0.3 + 0.7 * k * k);
}

// Soft drifting specks (embers, dust); vel in screen heights per second.
float specks(vec2 p, float cells, vec2 vel, float amount, float size, float px, float t) {
    vec2 g = (p - vel * t) * cells;
    g.x += 0.35 * sin(g.y * 1.3 + t * 0.5);
    vec2 id = floor(g), f = fract(g);
    float h = hash12(id + cells * 1.7);
    if (h > amount) return 0.0;
    float r = max(size * (0.4 + 0.6 * fract(h * 71.0)), px * cells * 0.7);
    float d = length(f - (0.25 + 0.5 * hash22(id)));
    return exp(-d * d / (r * r)) * (0.6 + 0.4 * sin(t * 3.0 + h * 300.0));
}

// ------------------------------------------------------------------ Edgerunners
void buildings(inout vec3 col, vec2 p, float px, float t, float depth, float seed, vec3 haze, float lit) {
    float w = mix(0.045, 0.125, depth);
    float x = p.x + 3.0 + seed + t * 0.0012 * (0.3 + depth * 2.0);
    float id = floor(x / w), fx = fract(x / w) * w;
    float h = hash12(vec2(id, seed)), k = hash12(vec2(id + 40.0, seed));
    float margin = w * 0.10 * hash12(vec2(id, seed + 9.0));
    // The upper part steps in, and some roofs carry a mast.
    float top = mix(0.16, 0.44, depth) - mix(0.30, 0.42, depth) * (0.15 + 0.85 * h * h);
    float inset = w * (0.12 + 0.16 * k), step1 = top + 0.035 + 0.05 * k;
    float side = min(fx - margin, w - margin * 0.4 - fx);
    float body = smoothstep(-px, px, side) * smoothstep(-px, px, p.y - step1);
    float crown = smoothstep(-px, px, side - inset) * smoothstep(-px, px, p.y - top);
    float mast = k > 0.55 ? smoothstep(px + 0.0012, 0.0012, abs(fx - w * 0.5)) * smoothstep(-px, px, p.y - top + 0.06) : 0.0;
    float mask = max(max(body, crown), mast);
    if (mask <= 0.0) return;

    float fog = clamp((p.y - top) * 1.9, 0.0, 1.0);
    vec3 wall = mix(haze * 0.55, vec3(0.012, 0.012, 0.030), 0.35 + 0.60 * depth);
    wall = mix(wall, haze * 0.75, fog * (0.75 - 0.55 * depth));
    // Edge light from the glowing street side.
    wall += haze * 0.22 * smoothstep(w * 0.25, 0.0, fx - margin) * (1.0 - 0.6 * depth);

    float cell = mix(0.0075, 0.0135, depth);
    vec2 q = vec2(fx, p.y - top) / vec2(cell, cell * 1.25);
    vec2 wid = floor(q), wf = fract(q);
    float on = hash12(wid + vec2(id * 13.0, seed * 7.0));
    float floorOn = hash12(vec2(wid.y + id * 31.0, seed + 3.0));
    float aa = px / cell;
    float pane = smoothstep(0.18 - aa, 0.18 + aa, wf.x) * smoothstep(0.82 + aa, 0.82 - aa, wf.x)
            * smoothstep(0.25 - aa, 0.25 + aa, wf.y) * smoothstep(0.75 + aa, 0.75 - aa, wf.y);
    float glow = step(0.80 - 0.25 * step(0.85, floorOn), on) * (0.35 + 0.65 * fract(on * 57.0));
    vec3 lamp = k < 0.45 ? vec3(1.0, 0.72, 0.38) : k < 0.75 ? colorB : mix(colorC, vec3(1.0, 0.6, 0.8), 0.3);
    wall += lamp * glow * mix(pane, 0.32, clamp(aa * 1.2, 0.0, 1.0)) * lit * step(margin + cell, fx) * step(fx, w - margin - cell) * max(body, crown);

    // Vertical neon sign.
    if (h > 0.62 && depth > 0.2) {
        float sx = fx - (margin + w * 0.24), sy = p.y - step1 - 0.075;
        float d = max(abs(sx) - w * 0.022, abs(sy) - 0.055);
        vec3 neon = k > 0.6 ? colorC : k > 0.3 ? colorB : vertexColor.rgb;
        float flick = 0.88 + 0.12 * sin(t * 2.3 + id * 5.0);
        wall += neon * (0.75 * smoothstep(px, -px, d) * (0.55 + 0.45 * step(0.35, fract(sy * 55.0))) + 0.30 * exp(-max(d, 0.0) * 75.0)) * flick;
    }
    // Aircraft warning light.
    if (k > 0.55) wall += vec3(1.0, 0.12, 0.10) * mast * smoothstep(0.012, 0.0, p.y - top + 0.055) * (0.5 + 0.5 * sin(t * 1.6 + id));
    col = mix(col, wall, mask);
}

vec3 edgerunners(vec2 p, float px, float t) {
    vec3 haze = mix(colorC, vec3(0.45, 0.16, 0.85), 0.45);
    float smog = fbm(p * vec2(1.6, 3.6) + vec2(t * 0.010, 0.0));
    vec3 col = mix(vec3(0.010, 0.012, 0.045), vec3(0.17, 0.045, 0.25), smoothstep(-0.55, 0.20, p.y + (smog - 0.5) * 0.25));
    col += stars(p, 60.0, 0.10, 0.05, px, t) * smoothstep(0.0, -0.4, p.y);

    vec2 m = p - vec2(0.44, -0.20);
    float d = length(m);
    float craters = fbm(m * 13.0 + 4.0);
    vec3 moon = mix(vec3(0.60, 0.66, 0.95), vec3(1.0, 0.95, 1.0), smoothstep(0.30, 0.62, craters)) * (0.80 - m.y * 1.3);
    col = mix(col, moon, smoothstep(0.150 + px, 0.150 - px, d));
    col += vec3(0.45, 0.40, 1.0) * 0.30 * exp(-max(d - 0.15, 0.0) * 7.0) * step(0.15, d + px);
    float strip = smoothstep(0.50, 0.75, fbm(p * vec2(1.3, 8.0) + vec2(t * 0.014, 7.0)));
    col = mix(col, vec3(0.20, 0.07, 0.33), strip * 0.62 * smoothstep(-0.5, 0.0, p.y + 0.25));
    col += haze * 0.62 * exp(-abs(p.y - 0.24) * 6.5) * (0.55 + 0.75 * smog);

    // Searchlights behind the skyline.
    for (int i = 0; i < 2; i++) {
        vec2 b = p - vec2(i == 0 ? -0.62 : 0.18, 0.25);
        b = rot((i == 0 ? 0.35 : -0.42) + 0.14 * sin(t * 0.16 + float(i) * 2.0)) * b;
        col += mix(colorB, vec3(0.6, 0.7, 1.0), 0.5) * 0.11 * smoothstep(0.012 - b.y * 0.09, 0.0, abs(b.x)) * smoothstep(0.0, -0.05, b.y) * exp(b.y * 2.6);
    }
    buildings(col, p, px, t, 0.0, 1.3, haze, 0.55);
    buildings(col, p, px, t, 0.28, 5.1, haze, 0.75);
    // Traffic in the sky lanes.
    for (int i = 0; i < 3; i++) {
        float fi = float(i), dir = i == 1 ? -1.0 : 1.0, y = p.y - 0.035 - fi * 0.055 - 0.02 * p.x * dir;
        float x = p.x * dir * 3.2 - t * (0.10 + 0.03 * fi) + fi * 0.37;
        float car = fract(x), on = step(0.45, hash12(vec2(floor(x), fi)));
        float tail = smoothstep(0.55, 0.97, car) * smoothstep(1.0, 0.985, car);
        col += (i == 1 ? colorC : colorB) * on * tail * tail * exp(-y * y / 0.0000022) * 0.9;
    }
    buildings(col, p, px, t, 0.60, 8.7, haze, 0.85);
    col += haze * 0.16 * exp(-abs(p.y - 0.36) * 8.0) * smog;
    buildings(col, p, px, t, 1.0, 12.9, haze, 0.55);

    // Thin slanted rain.
    vec2 r = rot(0.10) * p;
    for (int i = 0; i < 2; i++) {
        float cols = i == 0 ? 85.0 : 150.0;
        float c = floor(r.x * cols), h = hash12(vec2(c, float(i)));
        float fall = fract(r.y * (1.1 + h) - t * (1.3 + h) + h * 9.0);
        float w = exp(-pow((fract(r.x * cols) - 0.5) / max(0.10, px * cols * 0.7), 2.0));
        col += vec3(0.55, 0.68, 1.0) * w * step(0.55, h) * smoothstep(0.88, 1.0, fall) * 0.12;
    }
    return col;
}

// ------------------------------------------------------------------ Waifu
void cloudBank(inout vec3 col, vec2 p, float base, float scale, float seed, float t, vec3 lit, vec3 shade) {
    vec2 q = vec2(p.x + t * 0.004 * scale, p.y * 1.25) * scale + seed;
    float rise = (p.y - base) * 3.4;
    float d = fbm(q) + rise;
    float a = smoothstep(0.44, 0.60, d);
    if (a <= 0.0) return;
    // Light comes from the sun, up and to the right.
    float toward = fbm(q + vec2(0.20, -0.26)) + rise - 0.26 * 3.4 / (1.25 * scale);
    float light = clamp(0.52 + (d - toward) * 1.9, 0.0, 1.0) * smoothstep(1.7, 0.5, d);
    vec3 c = mix(shade, lit, light);
    c += lit * 0.18 * smoothstep(0.62, 0.46, d);
    col = mix(col, c, a);
}

vec4 petal(vec2 p, float cells, float seed, float t, float px) {
    vec2 g = (p - vec2(0.045, 0.060) * t * (6.0 / cells + 0.5)) * cells + seed;
    vec2 id = floor(g);
    float h = hash12(id + seed);
    if (h > 0.30) return vec4(0.0);
    float k = fract(h * 53.0), ph = k * TAU;
    vec2 f = fract(g) - 0.5 - 0.20 * vec2(sin(t * 0.7 + ph), cos(t * 0.5 + ph)) * 0.8;
    f = rot(t * (0.3 + 0.5 * k) + ph) * f;
    f.y /= 0.42 + 0.50 * abs(sin(t * 0.9 + ph));         // tumbling
    float size = 0.10 + 0.06 * k;
    f /= size;
    // Rounded tip with a small notch, narrowing to the stem.
    float width = 0.62 * sqrt(max(0.0, 1.0 - f.x * f.x)) * (0.72 + 0.42 * f.x);
    float notch = max(0.0, 0.20 - abs(f.y) * 1.1) * step(0.0, f.x);
    float d = max(max(abs(f.y) - width, f.x - 1.0 + notch), -0.96 - f.x);
    float aa = max(px * cells / size * 1.6, 0.06);
    vec3 c = mix(vec3(1.0, 0.66, 0.82), vec3(1.0, 0.93, 0.96), smoothstep(-1.0, 0.9, f.x) * 0.8);
    c *= 0.90 + 0.10 * smoothstep(0.0, 0.12, abs(f.y));
    return vec4(c, smoothstep(aa, -aa, d));
}

vec3 waifu(vec2 p, float px, float t) {
    vec3 col = mix(vec3(0.20, 0.23, 0.60), vec3(0.58, 0.40, 0.78), smoothstep(-0.55, -0.10, p.y));
    col = mix(col, vec3(0.98, 0.56, 0.70), smoothstep(-0.20, 0.20, p.y));
    col = mix(col, vec3(1.0, 0.76, 0.62), smoothstep(0.10, 0.45, p.y));
    col += stars(p, 45.0, 0.16, 0.05, px, t) * 1.2 * smoothstep(-0.02, -0.40, p.y);
    vec2 sun = vec2(0.42, -0.13);
    float d = length(p - sun);
    col += vec3(1.0, 0.62, 0.56) * 0.50 * exp(-d * 4.2);
    // Faint rays turning around the sun.
    vec2 dir = normalize(p - sun + 1e-4);
    col += vec3(1.0, 0.80, 0.72) * 0.20 * smoothstep(0.42, 0.85, noise(rot(t * 0.02) * dir * 5.0)) * exp(-d * 2.6);
    col = mix(col, vec3(1.45, 1.30, 1.12) - 0.5 * vec3(0.0, 0.45, 0.35) * smoothstep(-0.05, 0.11, p.y - sun.y), smoothstep(0.110 + px, 0.110 - px, d));
    col += vec3(1.0, 0.75, 0.62) * 0.45 * exp(-max(d - 0.11, 0.0) * 22.0) * step(0.11, d);

    // High, wispy streaks, then three banks of clouds.
    float wisp = smoothstep(0.52, 0.85, fbm(p * vec2(1.4, 6.0) + vec2(t * 0.006, 2.0)));
    col = mix(col, vec3(1.0, 0.78, 0.86), wisp * 0.42);
    cloudBank(col, p, 0.17, 2.6, 3.0, t, vec3(1.0, 0.84, 0.84), vec3(0.72, 0.50, 0.80));
    cloudBank(col, p, 0.31, 2.0, 11.0, t * 1.6, vec3(1.0, 0.86, 0.84), vec3(0.62, 0.42, 0.76));
    cloudBank(col, p, 0.46, 1.6, 23.0, t * 2.4, vec3(1.0, 0.78, 0.82), vec3(0.46, 0.32, 0.66));
    // Calmer toward the bottom, where the theme dots and the search hint sit.
    col *= mix(vec3(0.90), vec3(0.66, 0.50, 0.72), smoothstep(0.08, 0.46, p.y));

    for (int i = 0; i < 3; i++) {
        vec4 leaf = petal(p, i == 0 ? 7.0 : i == 1 ? 5.0 : 3.2, float(i) * 17.0 + 3.0, t, px);
        col = mix(col, leaf.rgb, leaf.a * (i == 2 ? 0.80 : 0.92));
    }
    col += vec3(1.0, 0.90, 0.95) * specks(p, 11.0, vec2(0.006, -0.010), 0.30, 0.030, px, t) * 0.7;
    return col;
}

// ------------------------------------------------------------------ Evangelion
vec3 evangelion(vec2 p, float px, float t) {
    vec3 green = vertexColor.rgb, orange = colorB, violet = colorC;
    float cloud = fbm(p * vec2(1.7, 3.4) + vec2(t * 0.008, 1.0));
    vec3 col = mix(vec3(0.022, 0.010, 0.055), vec3(0.17, 0.040, 0.21), smoothstep(-0.5, 0.12, p.y + (cloud - 0.5) * 0.35));
    col = mix(col, vec3(0.62, 0.13, 0.07), smoothstep(0.02, 0.36, p.y + (cloud - 0.5) * 0.30) * 0.85);
    col += stars(p, 55.0, 0.10, 0.05, px, t) * smoothstep(0.05, -0.35, p.y);
    col = mix(col, vec3(0.05, 0.015, 0.09), smoothstep(0.50, 0.82, fbm(p * vec2(1.3, 6.5) + vec2(-t * 0.010, 5.0))) * 0.55);

    // Cross of light standing on the horizon.
    vec2 c = p - vec2(0.45, 0.0);
    float breathe = 0.92 + 0.08 * sin(t * 0.8);
    float up = abs(c.x), across = abs(c.y + 0.13);
    float fadeUp = smoothstep(-0.50, -0.25, c.y), fadeAcross = smoothstep(0.17, 0.05, up);
    float beam = exp(-up * up / 0.00016) * fadeUp + exp(-across * across / 0.00012) * fadeAcross;
    float halo = 0.010 / (up + 0.020) * fadeUp + 0.007 / (across + 0.020) * fadeAcross;
    col += (mix(orange, vec3(1.0, 0.80, 0.62), 0.35) * halo * 0.95 + vec3(1.0, 0.95, 0.88) * beam) * breathe;
    col += orange * 0.42 * exp(-length(c - vec2(0.0, 0.29)) * 5.5);

    // Hexagonal field, lit by rings travelling out from the cross.
    vec2 g = p / 0.052, s = vec2(1.0, 1.7320508);
    vec2 a = mod(g, s) - s * 0.5, b = mod(g + s * 0.5, s) - s * 0.5;
    vec2 cell = dot(a, a) < dot(b, b) ? a : b;
    vec2 id = floor((g - cell) * 2.0 + 0.5);
    float edge = 0.5 - max(abs(cell.x), dot(abs(cell), vec2(0.5, 0.8660254)));
    float aa = px / 0.052;
    float far = length((g - cell) * 0.052 - vec2(0.45, -0.13));
    float wave = pow(0.5 + 0.5 * sin(far * 11.0 - t * 0.75), 5.0) * exp(-far * 1.1);
    float h = hash12(id);
    float idle = 0.10 + 0.22 * step(0.86, h) * (0.5 + 0.5 * sin(t * 0.6 + h * 90.0));
    float mask = smoothstep(0.42, 0.10, p.y);
    vec3 tint = mix(violet, orange, smoothstep(0.55, 0.05, far));
    tint = mix(tint, green, step(0.955, h));
    float line = smoothstep(0.030 + aa, 0.030 - aa, edge) + 0.30 * exp(-edge * 16.0);
    col += tint * line * (idle + wave * 0.95) * mask * 0.62;
    col += tint * (0.05 * wave + 0.16 * step(0.955, h) * (0.6 + 0.4 * sin(t + h * 70.0))) * mask;

    // Hills and the city in front of the glow.
    float hill = 0.285 + 0.075 * (noise(vec2(p.x * 2.3 + 4.0, 0.5)) - 0.5) + 0.018 * noise(vec2(p.x * 11.0, 2.5));
    col = mix(col, mix(vec3(0.115, 0.025, 0.075), vec3(0.030, 0.010, 0.040), smoothstep(0.0, 0.13, p.y - hill)), smoothstep(-px, px, p.y - hill));
    float w = 0.030, bx = p.x + 5.0, bid = floor(bx / w), fx = fract(bx / w) * w;
    float tall = 0.42 - 0.17 * pow(hash12(vec2(bid, 3.0)), 3.0) * smoothstep(1.0, 0.2, abs(p.x + 0.1)) - 0.02 * hash12(vec2(bid, 8.0));
    float bm = smoothstep(-px, px, p.y - tall) * smoothstep(-px, px, min(fx, w * 0.94 - fx));
    vec3 wall = vec3(0.020, 0.008, 0.030) + orange * 0.05 * smoothstep(0.05, 0.0, p.y - tall);
    vec2 wq = vec2(fx, p.y) / vec2(0.0058, 0.0088);
    float lamp = step(0.84, hash12(floor(wq) + bid * 7.0)) * smoothstep(0.5, 0.22, abs(fract(wq.x) - 0.5)) * smoothstep(0.5, 0.25, abs(fract(wq.y) - 0.5));
    wall += mix(vec3(1.0, 0.62, 0.28), green, step(0.8, hash12(vec2(bid, 5.0)))) * lamp * 0.42;
    col = mix(col, wall, bm);
    col += orange * specks(p, 9.0, vec2(0.008, -0.020), 0.35, 0.028, px, t) * 0.6;
    return col;
}

// ------------------------------------------------------------------ Jujutsu
vec3 jujutsu(vec2 p, float px, float t) {
    vec3 blue = vertexColor.rgb, purple = colorB, red = colorC;
    vec2 q = p - vec2(0.40, -0.14);
    float r = length(q);
    vec2 dir = q / max(r, 1e-4);
    float hole = 0.088;

    // Clouds of energy winding into the void.
    vec2 swirl = rot(1.15 * log(r + 0.05) - t * 0.045) * q;
    vec2 warp = vec2(fbm(swirl * 3.0 + 1.0), fbm(swirl * 3.0 + 8.0)) - 0.5;
    float cloud = fbm(swirl * vec2(4.2, 4.2) + warp * 2.4);
    float veil = smoothstep(0.38, 0.86, cloud);
    float side = smoothstep(-0.55, 0.55, dot(dir, vec2(0.80, 0.60)) + (warp.x) * 1.4);
    vec3 hue = mix(blue, purple, smoothstep(0.0, 0.55, side));
    hue = mix(hue, red, smoothstep(0.62, 1.0, side) * 0.8);
    vec3 col = vec3(0.008, 0.008, 0.026) + purple * 0.05 * exp(-r * 1.5);
    col += hue * veil * (0.10 + 0.85 * exp(-r * 2.7));
    float thread = 1.0 - abs(noise(swirl * 9.0 + warp * 7.0) * 2.0 - 1.0);
    col += mix(hue, vec3(1.0), 0.35) * pow(thread, 9.0) * 0.55 * exp(-r * 3.0);

    col += (stars(p, 34.0, 0.18, 0.045, px, t) * 1.5 + stars(p, 90.0, 0.16, 0.06, px, t)) * smoothstep(hole, hole + 0.25, r);
    // Lines of light rushing outward.
    float ray = noise(dir * 58.0 + 5.0) * noise(dir * 17.0 + 1.0);
    float run = fract(log(r + 0.02) * 0.9 - t * 0.10 + noise(dir * 21.0) * 4.0);
    col += mix(blue, vec3(1.0), 0.5) * smoothstep(0.42, 0.75, ray) * smoothstep(0.0, 0.85, run) * smoothstep(1.0, 0.92, run) * smoothstep(0.12, 0.55, r) * 0.55;

    // The void itself, with a white-hot rim.
    float ring = r - hole;
    float flare = 0.75 + 0.25 * noise(dir * 3.0 + t * 0.35);
    col += (mix(hue, vec3(1.0), 0.30) * 0.60 * exp(-abs(ring) * 17.0) + vec3(1.0, 0.97, 1.0) * exp(-ring * ring / 0.000016)) * flare;
    col += mix(purple, vec3(1.0), 0.4) * 0.30 * exp(-abs(q.y + q.x * 0.10) * 95.0) * exp(-r * 3.4);
    col *= 1.0 - 0.985 * smoothstep(px + 0.002, -0.006, ring + 0.003);

    // A blue and a red orb circle it, trailing light.
    for (int i = 0; i < 2; i++) {
        float ang = t * 0.22 + float(i) * TAU * 0.5 + 0.6;
        vec2 o = q - vec2(cos(ang) * 0.265, sin(ang) * 0.115 - cos(ang) * 0.05);
        float d = length(o);
        vec3 c = i == 0 ? mix(blue, vec3(0.1, 0.35, 1.0), 0.4) : red;
        col += c * (0.0035 / (d * d * 6.0 + 0.0035)) * 0.85 + vec3(1.0) * exp(-d * d / 0.00013) * 0.9;
    }
    return col;
}

// ------------------------------------------------------------------ Chainsaw
float chain(vec2 p, float y, float dir, float shift, float px, out float metal) {
    // Raked cutter teeth on a dark bar; dir points into the screen.
    float d = (p.y - y) * dir, w = 0.064;
    float x = p.x * dir + shift, id = floor(x / w), f = fract(x / w);
    float tooth = f < 0.70 ? 0.040 * pow(f / 0.70, 0.75) : 0.040 * smoothstep(0.86, 0.70, f);
    float h = 0.016 + tooth;
    metal = clamp((d - 0.014) / 0.030, 0.0, 1.0) * (0.55 + 0.45 * f);
    return smoothstep(px * 1.2, -px * 1.2, d - h);
}

vec3 chainsaw(vec2 p, float px, float t) {
    vec3 redC = vertexColor.rgb, cream = colorB, gold = colorC;
    vec3 ink = vec3(0.022, 0.006, 0.008);
    float grain = fbm(p * 3.0 + 2.0);
    vec3 col = mix(vec3(0.070, 0.010, 0.012), vec3(0.44, 0.030, 0.022), smoothstep(-0.55, 0.45, p.y + (grain - 0.5) * 0.35));

    // Low sun with a printed dot falloff.
    vec2 q = p - vec2(0.42, -0.08);
    float d = length(q);
    vec2 g = rot(0.42) * p / 0.0165;
    vec2 f = fract(g) - 0.5;
    vec2 centre = rot(-0.42) * ((floor(g) + 0.5) * 0.0165) - vec2(0.42, -0.08);
    float tone = smoothstep(0.62, 0.20, length(centre));
    float aa = px / 0.0165 * 1.2;
    col = mix(col, redC * 0.80, smoothstep(aa, -aa, length(f) - 0.62 * tone) * 0.80 * step(0.02, tone));
    vec3 disc = mix(mix(redC, gold, 0.35), redC * 0.92, smoothstep(-0.20, 0.18, q.y));
    float shade = smoothstep(-0.02, 0.24, q.y - q.x * 0.35);
    disc = mix(disc, redC * 0.50, smoothstep(aa, -aa, length(f) - 0.60 * shade) * step(0.02, shade));
    col = mix(col, disc, smoothstep(px, -px, d - 0.215));

    // Dry-brush ink strokes across the sky.
    vec2 b = rot(-0.30) * p;
    float bristle = fbm(vec2(b.x * 1.5 + 3.0, b.y * 34.0));
    float stroke = fbm(vec2(b.x * 0.9 + 7.0, b.y * 4.2 + 1.5));
    float brush = smoothstep(0.52, 0.60, stroke + (bristle - 0.5) * 0.34);
    col = mix(col, ink, brush * 0.90);
    float light = smoothstep(0.71, 0.76, fbm(vec2(b.x * 1.2 + 20.0, b.y * 5.5)) + (bristle - 0.5) * 0.30);
    col = mix(col, cream * 0.85, light * 0.55);

    // Splatter, dense near the lower left.
    for (int i = 0; i < 3; i++) {
        float cells = i == 0 ? 5.0 : i == 1 ? 13.0 : 30.0;
        vec2 sg = p * cells + float(i) * 7.3, sid = floor(sg);
        float h = hash12(sid + 2.0);
        vec2 sf = fract(sg) - (0.3 + 0.4 * hash22(sid));
        float blob = length(sf) * (1.0 + 0.35 * noise(normalize(sf + 1e-4) * 2.6 + h * 30.0)) - 0.24 * fract(h * 37.0);
        float where = smoothstep(0.55, -0.55, p.x - p.y * 1.4);
        if (h < 0.34 * where + 0.03) col = mix(col, ink, smoothstep(px * cells, -px * cells, blob) * 0.92);
    }
    col += gold * specks(p, 8.0, vec2(0.030, -0.060), 0.40, 0.026, px, t) * 1.1;
    col += redC * specks(p, 15.0, vec2(0.045, -0.090), 0.30, 0.040, px, t) * 0.9;

    for (int i = 0; i < 2; i++) {
        float m, dir = i == 0 ? 1.0 : -1.0;
        float shadow = chain(p - vec2(0.0, dir * 0.006), i == 0 ? -0.5 : 0.5, dir, t * 0.05, px * 5.0, m);
        col *= 1.0 - 0.45 * shadow;
        float a = chain(p, i == 0 ? -0.5 : 0.5, dir, t * 0.05, px, m);
        vec3 steel = mix(vec3(0.075, 0.060, 0.062), mix(cream, vec3(0.75, 0.74, 0.76), 0.6), m * m * 0.92);
        col = mix(col, steel, a);
    }
    return col;
}

// ------------------------------------------------------------------ Black Hole
vec3 blackHole(vec2 p, float px, float t) {
    vec3 amber = vertexColor.rgb, ice = colorB, ember = colorC;
    vec2 q = rot(0.24) * (p - vec2(0.38, -0.16));
    float r = length(q), R = 0.104;
    // Gravity bends the sky around the hole.
    vec2 sky = q * (1.0 - 2.1 * R * R / max(r * r, R * R * 0.6)) * 1.0;
    float dust = fbm(sky * 2.0 + vec2(t * 0.004, 3.0)), dust2 = fbm(sky * 3.4 + dust * 1.6 + 9.0);
    vec3 col = vec3(0.006, 0.006, 0.013);
    col += mix(vec3(0.26, 0.085, 0.045), ice * vec3(0.12, 0.17, 0.28), smoothstep(0.35, 0.65, dust2)) * smoothstep(0.42, 0.90, dust) * 0.85;
    col += stars(sky, 30.0, 0.18, 0.040, px, t) * 1.8 + stars(sky + 5.0, 80.0, 0.20, 0.06, px, t) * 1.1;
    col += amber * 0.20 * exp(-r * 4.2);

    // Light from the far side of the disc, lifted over and under the shadow.
    float a = atan(q.y, q.x);
    float over = r - R * 1.36, w = R * 0.17;
    vec2 spin = rot(-t * 0.25) * (q / max(r, 1e-4));
    float swirl = 0.70 + 0.60 * noise(spin * 5.0 + r * 60.0);
    float lobe = exp(-over * over / (w * w)) * (q.y < 0.0 ? 1.0 : 0.42) * (0.35 + 0.65 * smoothstep(0.0, 0.7, abs(sin(a))));
    float doppler = 1.0 - 0.52 * q.x / max(r, 1e-4);
    vec3 heat = mix(amber, vec3(1.0, 0.93, 0.78), 0.45);
    col += heat * lobe * swirl * doppler * 1.15;
    float shadow = smoothstep(px, -px, r - R);
    col *= 1.0 - shadow;
    float photon = r - R * 1.045;
    col += vec3(1.0, 0.90, 0.72) * exp(-photon * photon / (0.0000045 + px * px * 0.5)) * doppler * 0.95;

    // The disc itself, seen almost edge-on; its near half passes in front.
    vec2 plane = vec2(q.x, q.y / 0.135);
    float rr = length(plane) / R;
    if (rr > 1.30 && rr < 6.2) {
        // All radii turn together: a real shear would wind the streaks up without end.
        vec2 n = rot(-t * 0.16) * (plane / (rr * R));
        float fine = px * (1.0 + abs(plane.y) / (rr * R) / 0.135) / R;   // ring widths per pixel
        float streak = 0.55 * mix(noise(vec2(rr * 9.0, 1.0) + n * 1.3), 0.5, clamp(fine * 7.0, 0.0, 1.0))
                + 0.45 * mix(noise(vec2(rr * 23.0, 7.0) + n * 2.2), 0.5, clamp(fine * 18.0, 0.0, 1.0));
        float body = smoothstep(1.35, 1.75, rr) * smoothstep(6.0, 2.0, rr);
        float dens = body * (0.30 + 1.25 * streak * streak * 1.6);
        vec3 c = mix(vec3(1.0, 0.95, 0.84), amber, smoothstep(1.4, 2.6, rr));
        c = mix(c, ember * 0.75, smoothstep(2.4, 5.2, rr));
        float beam = 1.0 - 0.55 * plane.x / (rr * R);
        float front = max(step(0.0, q.y), 1.0 - shadow);
        float soft = smoothstep(0.0, 0.10, rr - 1.30);
        col = mix(col, c * dens * beam * 1.55, clamp(dens * 0.95, 0.0, 0.92) * front * soft);
    }
    // Bloom along the disc.
    col += amber * 0.30 * exp(-abs(q.y) * 34.0) * exp(-abs(q.x) * 4.6) * (1.0 - 0.8 * shadow) * doppler;
    return col;
}

// ------------------------------------------------------------------ Shared by the anime-style scenes
float box(vec2 p, vec2 half_, float r) { vec2 d = abs(p) - half_ + r; return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r; }

float fill(float d, float px) { return smoothstep(px, -px, d); }

// Jagged height line for mountains; higher octaves are sharper.
float ridge(float x, float seed) {
    float s = 0.0, a = 0.55;
    for (int i = 0; i < 5; i++) { s += a * (1.0 - abs(noise(vec2(x, seed)) * 2.0 - 1.0)); x = x * 2.03 + 3.7; seed += 5.3; a *= 0.47; }
    return s;
}

// A meteor that crosses once per period, somewhere new every time.
vec3 meteor(vec2 p, float t, float period, float seed, vec3 tint) {
    float n = floor(t / period + seed), f = fract(t / period + seed) * period;
    vec2 r = hash22(vec2(n, seed * 31.0 + 2.0));
    vec2 dir = normalize(vec2(-1.0, 0.36 + 0.22 * r.y));
    vec2 q = p - (vec2(0.95 - 1.1 * r.x, -0.52 + 0.22 * r.y) + dir * f * 0.75);
    float along = -dot(q, dir), off = abs(dot(q, vec2(-dir.y, dir.x)));
    float life = smoothstep(0.0, 0.15, f) * smoothstep(1.3, 0.7, f);
    float tail = step(0.0, along) * exp(-along * 7.0) * exp(-off * off / (0.0000035 * (1.0 + 2.0 * exp(-along * 20.0))));
    return (tint * tail * 1.1 + vec3(1.0) * exp(-dot(q, q) / 0.000022)) * life;
}

float pine(vec2 p, float x, float base, float h, float px) {
    vec2 q = vec2(abs(p.x - x), (p.y - base + h) / h);
    if (q.y < 0.0 || q.y > 1.0) return 0.0;
    float tier = fract(q.y * 6.0), w = h * 0.25 * q.y * (0.55 + 0.45 * tier) + 0.0012;
    return smoothstep(px, -px, q.x - w);
}

float pines(vec2 p, float cells, float base, float h, float seed, float px) {
    float a = 0.0, g = floor(p.x * cells);
    for (int i = -1; i <= 1; i++) {
        float id = g + float(i), k = hash12(vec2(id, seed));
        a = max(a, pine(p, (id + 0.25 + 0.5 * k) / cells, base + 0.02 * k, h * (0.55 + 0.45 * fract(k * 17.0)), px));
    }
    return a;
}

// ------------------------------------------------------------------ Last Train
vec3 cityPass(vec2 p, float px, float t) {
    vec3 col = mix(vec3(0.020, 0.030, 0.085), mix(colorB, vec3(0.16, 0.07, 0.22), 0.72), smoothstep(-0.34, 0.06, p.y));
    for (int i = 0; i < 3; i++) {
        float fi = float(i), w = 0.07 + 0.055 * fi, x = p.x + t * (0.045 + 0.10 * fi) + fi * 7.0;
        float id = floor(x / w), fx = fract(x / w) * w, h = hash12(vec2(id, fi + 2.0));
        float top = 0.02 - (0.16 - 0.02 * fi) * h + 0.035 * fi;
        float m = fill(top - p.y, px) * fill(abs(fx - w * 0.5) - w * 0.46, px);
        vec3 wall = mix(vec3(0.075, 0.055, 0.150), vec3(0.012, 0.012, 0.035), fi * 0.5);
        vec2 q = vec2(fx, p.y - top) / vec2(0.0095, 0.0125);
        vec2 wf = abs(fract(q) - 0.5);
        float on = step(0.66, hash12(floor(q) + id * 9.0));
        wall += mix(vec3(1.0, 0.70, 0.36), colorB, step(0.6, fract(h * 13.0))) * on * smoothstep(0.38, 0.24, max(wf.x, wf.y)) * 0.75;
        col = mix(col, wall, m);
    }
    // Lamps and poles right beside the track.
    float lx = fract(p.x * 0.8 + t * 0.55) - 0.5;
    col += vec3(1.0, 0.78, 0.48) * exp(-lx * lx * 900.0) * exp(-pow((p.y + 0.10) * 46.0, 2.0)) * 1.2;
    return col;
}

vec3 lastTrain(vec2 p, float px, float t) {
    vec3 lampC = vertexColor.rgb;
    p.y += 0.0014 * sin(t * 7.0) * smoothstep(0.2, 0.8, noise(vec2(t * 0.9, 3.0)));
    float light = 0.90 + 0.10 * noise(vec2(t * 0.7, 9.0));
    // Carriage wall, seat, floor.
    vec3 col = mix(vec3(0.20, 0.155, 0.185), vec3(0.105, 0.080, 0.125), smoothstep(-0.40, 0.25, p.y));
    float sx = mod(p.x + 0.36, 0.72) - 0.36, sid = floor((p.x + 0.36) / 0.72);
    float win = box(vec2(sx, p.y + 0.115), vec2(0.285, 0.155), 0.035);
    col = mix(col, vec3(0.38, 0.32, 0.34) * (0.75 - p.y), fill(win - 0.014, px));
    vec3 outside = cityPass(p, px, t);
    // Reflection of the ceiling lamps on the glass.
    outside += lampC * 0.13 * smoothstep(0.03, 0.0, abs(p.y + 0.20 + 0.10 * sx));
    outside += vec3(0.10) * smoothstep(0.010, 0.0, abs(fract((sx + p.y * 0.5) * 3.0) - 0.5) - 0.12);
    col = mix(col, outside, fill(win, px));
    col = mix(col, vec3(0.05, 0.04, 0.06), fill(abs(win) - 0.0025, px));
    // Warm strip lights along the ceiling.
    float roof = fill(p.y + 0.385, px);
    col = mix(col, vec3(0.115, 0.090, 0.120), roof);
    float strip = box(vec2(sx, p.y + 0.425), vec2(0.25, 0.012), 0.010);
    col += lampC * (fill(strip, px) * 1.3 + 0.36 * exp(-max(strip, 0.0) * 15.0)) * light;
    // Bench: padded back, seat cushion, heater grille.
    float seatGap = abs(p.x - 0.0);
    float back = box(vec2(sx, p.y - 0.155), vec2(0.335, 0.085), 0.028);
    float rib = abs(fract(sx / 0.112 + 0.5) - 0.5) * 0.112;
    vec3 cloth = mix(colorC * 0.62, colorC * 0.24, smoothstep(0.07, 0.24, p.y)) * (0.78 + 0.22 * smoothstep(0.0, 0.022, rib));
    cloth *= 0.88 + 0.24 * noise(p * 160.0);
    col *= 1.0 - 0.5 * smoothstep(0.03, 0.0, back) * (1.0 - fill(back, px));
    col = mix(col, cloth, fill(back, px));
    float seat = box(vec2(sx, p.y - 0.262), vec2(0.345, 0.034), 0.022);
    col *= 1.0 - 0.45 * smoothstep(0.02, 0.0, seat) * (1.0 - fill(seat, px));
    col = mix(col, mix(colorC * 0.78, colorC * 0.32, smoothstep(0.23, 0.295, p.y)) * (0.80 + 0.20 * smoothstep(0.0, 0.018, rib)), fill(seat, px));
    float heat = box(vec2(sx, p.y - 0.335), vec2(0.335, 0.038), 0.004);
    col = mix(col, vec3(0.060, 0.050, 0.070) * (0.7 + 0.6 * step(0.5, fract(p.x * 62.0))), fill(heat, px));
    if (p.y > 0.373) {
        float z = 0.12 / (p.y - 0.25);
        col = vec3(0.090, 0.072, 0.092) * (0.85 + 0.15 * noise(vec2(p.x * z * 30.0, z * 60.0)));
        col += lampC * 0.20 * exp(-pow(sx * 4.6, 2.0)) * smoothstep(0.36, 0.50, p.y) * light;
        // City light sliding over the floor.
        col += colorB * 0.10 * smoothstep(0.55, 0.9, noise(vec2(p.x * 2.2 + t * 1.6, 1.0)));
    }
    // Hand straps, swinging together.
    col = mix(col, vec3(0.62, 0.56, 0.55), fill(abs(p.y + 0.352) - 0.0035, px));
    float gx = floor(p.x / 0.12 + 0.5) * 0.12;
    float sway = 0.07 * sin(t * 1.3 + gx * 0.8) + 0.02 * sin(t * 2.9 + gx * 5.0);
    vec2 s = rot(sway) * (p - vec2(gx, -0.352));
    float strap = max(abs(s.x) - 0.0035, max(-s.y, s.y - 0.062));
    float ring = abs(length(s - vec2(0.0, 0.078)) - 0.0165) - 0.0030;
    col = mix(col, vec3(0.80, 0.74, 0.68) * (0.75 + 0.25 * light), fill(min(strap, ring), px));
    // Chrome poles between the windows.
    float pole = abs(abs(sx) - 0.36);
    col = mix(col, mix(vec3(0.30, 0.27, 0.32), vec3(0.95, 0.88, 0.82), exp(-pow((pole - 0.001) * 420.0, 2.0))), fill(pole - 0.0055, px));
    col *= 0.80 + 0.42 * light * exp(-abs(p.y + 0.30) * 1.9);
    return col + lampC * specks(p, 9.0, vec2(0.006, 0.004), 0.25, 0.022, px, t) * 0.22;
}

// ------------------------------------------------------------------ High Tide
vec3 highTide(vec2 p, float px, float t) {
    vec3 gold = vertexColor.rgb, coral = colorB, teal = colorC;
    float hz = 0.12;
    vec2 sun = vec2(0.40, 0.02);
    float d = length(p - sun);
    vec3 col = mix(vec3(0.12, 0.16, 0.42), coral * 0.85, smoothstep(-0.55, 0.02, p.y));
    col = mix(col, gold, smoothstep(-0.12, 0.14, p.y) * 0.75);
    col += gold * 0.45 * exp(-d * 4.0);
    col = mix(col, vec3(1.25, 1.12, 0.86), fill(d - 0.115, px));
    cloudBank(col, p, -0.02, 3.0, 5.0, t, vec3(1.0, 0.80, 0.62), vec3(0.52, 0.28, 0.50));
    cloudBank(col, p, 0.10, 2.2, 31.0, t * 1.5, vec3(1.0, 0.72, 0.55), vec3(0.40, 0.20, 0.44));
    if (p.y > hz) {
        float z = 0.055 / (p.y - hz + 0.004), near = p.y - hz;
        vec3 sea = mix(mix(coral, gold, 0.4) * 0.62, mix(teal, vec3(0.02, 0.07, 0.17), 0.55), smoothstep(0.0, 0.17, near));
        float w1 = noise(vec2(p.x * z * 9.0 + t * 0.35, z * 26.0 + t * 0.9)), w2 = noise(vec2(p.x * z * 21.0 - t * 0.5, z * 55.0 + t * 1.5));
        float wave = mix(w1 * 0.6 + w2 * 0.4, 0.5, smoothstep(5.0, 14.0, z));
        sea *= 0.62 + 0.75 * wave;
        float path = exp(-pow((p.x - sun.x) / (0.07 + near * 0.9), 2.0));
        sea += gold * path * smoothstep(0.50, 0.72, wave + 0.10 * exp(-near * 20.0)) * 1.15;
        col = sea;
    }
    // A lone two-masted ship, rocking.
    vec2 s = rot(0.030 * sin(t * 0.7)) * (p - vec2(0.52, hz + 0.014 + 0.004 * sin(t * 0.9))) / 0.72;
    float e = px / 0.72;
    float hull = max(max(s.y - 0.034 + 1.2 * s.x * s.x, -s.y - 0.002 - 0.018 * smoothstep(0.06, 0.12, abs(s.x))), abs(s.x + s.y * 0.35) - 0.125);
    float ship = fill(hull, e);
    for (int i = 0; i < 2; i++) {
        vec2 m = s - vec2(i == 0 ? -0.045 : 0.050, 0.0);
        float tall = i == 0 ? 0.235 : 0.205;
        ship = max(ship, fill(max(abs(m.x) - 0.0018, max(m.y, -m.y - tall)), e));
        for (int j = 0; j < 3; j++) {
            float y0 = -0.040 - float(j) * 0.062, half_ = 0.047 - 0.009 * float(j);
            vec2 q = m - vec2(0.010, y0 - 0.026);
            float belly = 0.010 * (1.0 - pow(q.y / 0.027, 2.0));
            ship = max(ship, fill(max(abs(q.x - belly) - half_ + q.y * -0.10, abs(q.y) - 0.026), e) * 0.93);
        }
    }
    vec2 fl = s - vec2(-0.045, -0.235);
    ship = max(ship, fill(max(abs(fl.y + 0.008 - 0.004 * sin(fl.x * 90.0 - t * 5.0)) - 0.008, abs(fl.x - 0.024) - 0.024), e));
    col = mix(col, mix(vec3(0.16, 0.055, 0.12), vec3(0.055, 0.025, 0.075), smoothstep(-0.2, 0.03, s.y)), ship);
    // Gulls.
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        vec2 b = p - vec2(mod(fi * 0.37 + t * (0.012 + 0.003 * fi), 2.4) - 1.2, -0.23 + 0.05 * sin(fi * 2.4) + 0.012 * sin(t * 0.8 + fi));
        float flap = 0.35 + 0.45 * sin(t * 4.0 + fi * 1.9), wx = abs(b.x) / 0.018;
        float wing = b.y + 0.018 * (flap * wx * (1.6 - wx));
        col = mix(col, vec3(0.10, 0.06, 0.14), smoothstep(0.0016 + px, 0.0006, abs(wing)) * step(wx, 1.0) * 0.85);
    }
    return col * mix(1.0, 0.72, smoothstep(0.25, 0.5, p.y));
}

// ------------------------------------------------------------------ Lantern River
vec3 lantern(vec2 p, float cells, float seed, float t, float px, vec3 warm) {
    vec2 g = (p + vec2(0.010 * sin(t * 0.25 + seed), 0.018 * t)) * cells + seed;
    vec2 id = floor(g);
    vec3 sum = vec3(0.0);
    for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
        vec2 c = id + vec2(i, j);
        float h = hash12(c + seed);
        if (h > 0.42) continue;
        vec2 q = g - c - 0.5 - 0.28 * (hash22(c + seed) - 0.5) - vec2(0.06 * sin(t * 0.5 + h * 60.0), 0.0);
        q /= 0.62;
        if (dot(q, q) > 0.7225) continue;   // past the edge of the glow
        q = rot(0.10 * sin(t * 0.6 + h * 90.0)) * q;
        float w = 0.105 + 0.030 * smoothstep(0.14, -0.14, q.y);
        float d = box(q, vec2(w, 0.145), 0.045);
        float a = fill(d, max(px * cells * 1.6, 0.010));
        float flick = 0.85 + 0.15 * sin(t * 3.0 + h * 200.0);
        vec3 paper = mix(warm * 0.75, vec3(1.0, 0.92, 0.66), smoothstep(-0.12, 0.15, q.y)) * (0.82 + 0.18 * cos(q.x * 26.0));
        sum += (paper * a * 0.95 + warm * 0.20 * exp(-max(d, 0.0) * 9.0) * smoothstep(0.85, 0.3, length(q))) * flick * (0.55 + 0.45 * fract(h * 19.0));
    }
    return sum;
}

vec3 lanternRiver(vec2 p, float px, float t) {
    vec3 warm = vertexColor.rgb;
    float hz = 0.20;
    bool water = p.y > hz;
    vec2 q = p;
    if (water) { q.y = 2.0 * hz - p.y; float n = p.y - hz; q.x += (noise(vec2(p.x * 9.0, n * 120.0 - t * 1.1)) - 0.5) * 0.10 * n / 0.2; q.y += (noise(vec2(p.x * 6.0 + 9.0, n * 90.0 - t)) - 0.5) * 0.05; }
    vec3 col = mix(vec3(0.018, 0.022, 0.075), mix(colorC, vec3(0.20, 0.09, 0.30), 0.65), smoothstep(-0.55, 0.22, q.y));
    col += stars(q, 48.0, 0.18, 0.05, px, t) * smoothstep(0.15, -0.3, q.y);
    float r1 = 0.17 - 0.22 * ridge(q.x * 0.9 + 2.0, 4.0) + 0.06, r2 = 0.22 - 0.10 * ridge(q.x * 1.7 + 8.0, 9.0) + 0.03;
    col = mix(col, vec3(0.095, 0.060, 0.170), fill(r1 - q.y, px));
    // The near bank hides everything behind it.
    if (r2 - q.y > -px) col += lantern(q, 6.5, 3.0, t, px, warm) * 0.55;
    col = mix(col, vec3(0.030, 0.020, 0.065), fill(r2 - q.y, px));
    // Village lights on the far bank.
    float vx = floor(q.x * 34.0), vh = hash12(vec2(vx, 6.0));
    vec2 v = vec2(fract(q.x * 34.0) - 0.5, (q.y - 0.188 + 0.018 * fract(vh * 9.0)) * 34.0);
    col += warm * step(0.55, vh) * exp(-dot(v, v) * 14.0) * (0.8 + 0.2 * sin(t * 2.0 + vh * 40.0));
    col += lantern(q, 3.6, 11.0, t * 1.2, px, warm) * 0.85 + lantern(q, 2.1, 23.0, t * 1.5, px, mix(warm, colorB, 0.25));
    if (water) {
        float n = p.y - hz;
        col = col * mix(0.62, 0.34, smoothstep(0.0, 0.3, n)) + vec3(0.006, 0.010, 0.030);
        col += warm * 0.05 * smoothstep(0.62, 0.85, noise(vec2(p.x * 14.0, n * 150.0 - t * 1.3)));
    }
    return col;
}

// ------------------------------------------------------------------ Summer Roof
vec3 summerRoof(vec2 p, float px, float t) {
    vec3 col = mix(vec3(0.05, 0.25, 0.68), vec3(0.32, 0.66, 0.92), smoothstep(-0.55, 0.25, p.y));
    vec2 sun = vec2(0.62, -0.40);
    float d = length(p - sun);
    col += vec3(1.0, 0.95, 0.80) * (0.55 * exp(-d * 6.0) + exp(-d * d / 0.0012));
    // Vapour trail growing across the sky.
    vec2 v = rot(0.30) * (p - vec2(-0.1, -0.30));
    float head = mod(t * 0.030, 2.6) - 1.2;
    float trail = exp(-pow(v.y / (0.003 + 0.010 * clamp(head - v.x, 0.0, 1.0)), 2.0)) * step(v.x, head) * exp(-(head - v.x) * 1.5);
    col = mix(col, vec3(1.0), trail * 0.75);
    cloudBank(col, p, 0.05, 2.5, 41.0, t * 1.4, vec3(1.0), vec3(0.50, 0.68, 0.90));
    cloudBank(col, p, 0.20, 1.9, 13.0, t * 2.2, vec3(1.0, 0.99, 0.96), vec3(0.42, 0.60, 0.86));
    // Town far below, then the rooftop and its fence.
    float w = 0.035, id = floor(p.x / w), h = hash12(vec2(id, 4.0));
    float town = 0.265 - 0.050 * h;
    col = mix(col, mix(vec3(0.36, 0.55, 0.78), vec3(0.24, 0.40, 0.62), h), fill(town - p.y, px));
    float deck = 0.345;
    if (p.y > deck) {
        float z = 0.10 / (p.y - deck + 0.03);
        vec2 tile = vec2((p.x - 0.1) * z * 2.6, z * 2.6);
        vec2 e = abs(fract(tile) - 0.5);
        col = mix(vec3(0.50, 0.56, 0.62), vec3(0.34, 0.41, 0.50), smoothstep(deck, 0.5, p.y));
        col *= 1.0 - 0.16 * smoothstep(0.46, 0.49, max(e.x, e.y)) - 0.10 * noise(tile * 6.0);
        // Fence shadow falling toward the viewer.
        float sh = abs(fract((p.x + (p.y - deck) * 0.8) / 0.16) - 0.5) * 0.16;
        col *= 1.0 - 0.22 * fill(sh - 0.004, px * 3.0);
    }
    float top = 0.075;
    if (p.y > top && p.y < deck) {
        vec2 m = rot(0.785398) * p / 0.024;
        vec2 e = (0.5 - abs(fract(m) - 0.5)) * 0.024;
        float wire = min(e.x, e.y);
        col = mix(col, vec3(0.10, 0.27, 0.30), fill(wire - 0.0008, px) * 0.80);
    }
    float post = abs(fract(p.x / 0.32 + 0.35) - 0.5) * 0.32;
    float rail = min(abs(p.y - top), abs(p.y - deck + 0.012)) - 0.0045;
    float frame = min(rail, max(post - 0.0055, max(top - 0.012 - p.y, p.y - deck)));
    col = mix(col, mix(vec3(0.09, 0.30, 0.32), vec3(0.24, 0.52, 0.50), smoothstep(0.004, -0.004, p.y - top)), fill(frame, px));
    // Leaves and a paper plane on the wind.
    vec2 pl = p - vec2(mod(t * 0.055, 2.6) - 1.3, -0.10 + 0.05 * sin(t * 0.5));
    pl = rot(-0.12 - 0.12 * cos(t * 0.5)) * pl / 0.042;
    float wingD = max(max(pl.x - 1.0, -pl.y * 1.0 - (1.0 - pl.x) * 0.26), pl.y - (1.0 - pl.x) * 0.05);
    float keel = max(max(pl.x - 1.0, -pl.y), max(pl.y - (1.0 - pl.x) * 0.20, -pl.x - 0.55));
    wingD = max(wingD, -pl.x - 1.0);
    col = mix(col, vec3(0.70, 0.80, 0.92), fill(keel, px / 0.042));
    col = mix(col, vec3(1.0), fill(wingD, px / 0.042));
    vec4 leaf = petal(p + vec2(0.05 * t, 0.0) * -1.0, 6.0, 71.0, t, px);
    col = mix(col, mix(vertexColor.rgb, vec3(0.35, 0.80, 0.45), 0.75) * (0.6 + 0.4 * leaf.g), leaf.a * 0.9);
    // Taken down a little so the menu text stays readable.
    return col * vec3(0.72, 0.76, 0.84);
}

// ------------------------------------------------------------------ Stormfront
vec3 stormfront(vec2 p, float px, float t) {
    vec3 bolt = vertexColor.rgb;
    float n = floor(t / 4.5), f = fract(t / 4.5) * 4.5, h = hash12(vec2(n, 3.0));
    float flash = exp(-f * 5.0) + 0.55 * exp(-abs(f - 0.28) * 14.0);
    vec2 q = vec2(p.x + t * 0.012, p.y * 1.7);
    float a = fbm(q * 2.0 + vec2(0.0, t * 0.010)), b = fbm(q * 4.2 + a * 2.2 + vec2(t * 0.02, 7.0));
    float body = smoothstep(0.25, 0.80, a * 0.55 + b * 0.55);
    vec3 col = mix(vec3(0.020, 0.030, 0.062), mix(colorC, vec3(0.26, 0.33, 0.48), 0.6), body * (0.75 - p.y * 0.4));
    col = mix(col, colorB * 0.55, exp(-abs(p.y - 0.17) * 9.0) * 0.60);
    float bx = 0.42 + (h - 0.5) * 0.36;
    col += mix(bolt, vec3(0.75, 0.85, 1.0), 0.5) * flash * body * 0.80 * exp(-length(p - vec2(bx, -0.28)) * 2.0);
    // Two forks from the cloud to the ground.
    for (int i = 0; i < 3; i++) {
        float fi = float(i), y = p.y + 0.36, stop = i == 0 ? 0.24 : 0.02 + 0.06 * fi, go = i == 0 ? -0.36 : -0.18 + 0.09 * fi;
        if (p.y < go || p.y > stop) continue;
        float path = bx + (noise(vec2(y * 9.0, n + 1.0)) - 0.5) * 0.13 + (noise(vec2(y * 34.0, n + 5.0)) - 0.5) * 0.035;
        if (i > 0) path += (p.y - go) * (i == 1 ? 0.65 : -0.75) + (noise(vec2(p.y * 40.0, n + fi * 9.0)) - 0.5) * 0.035 * smoothstep(go, go + 0.04, p.y);
        float d = abs(p.x - path) * (i == 0 ? 1.0 : 1.7), taper = i == 0 ? 1.0 : smoothstep(stop, go, p.y);
        col += (vec3(1.0, 0.98, 1.0) * exp(-d * d / 0.0000045) * 1.4 + bolt * 0.0045 / (d + 0.008)) * flash * taper;
    }
    float r1 = 0.25 - 0.20 * ridge(p.x * 1.1 + 5.0, 2.0) + 0.05, r2 = 0.37 - 0.16 * ridge(p.x * 1.5 + 1.0, 14.0) + 0.05;
    col = mix(col, vec3(0.050, 0.070, 0.115) + bolt * 0.10 * flash, fill(r1 - p.y, px));
    col = mix(col, vec3(0.016, 0.022, 0.042) + bolt * 0.03 * flash, max(fill(r2 - p.y, px), pines(p, 26.0, r2 + 0.02, 0.075, 5.0, px)));
    vec2 r = rot(0.24) * p;
    for (int i = 0; i < 3; i++) {
        float cols = 60.0 + 55.0 * float(i), c = floor(r.x * cols), k = hash12(vec2(c, float(i) + 4.0));
        float fall = fract(r.y * (1.0 + k) - t * (1.7 + k) + k * 9.0);
        float w = exp(-pow((fract(r.x * cols) - 0.5) / max(0.09, px * cols * 0.7), 2.0));
        col += vec3(0.62, 0.75, 1.0) * w * step(0.35, k) * smoothstep(0.80, 1.0, fall) * (0.13 + 0.22 * flash);
    }
    return col;
}

// ------------------------------------------------------------------ Stargazer
vec3 stargazer(vec2 p, float px, float t) {
    float hz = 0.215;
    vec2 q = p;
    float n = p.y - hz;
    if (n > 0.0) { q.y = 2.0 * hz - p.y; q.x += (noise(vec2(p.x * 7.0, n * 110.0 - t * 0.6)) - 0.5) * 0.045 * n / 0.2; }
    vec3 col = mix(vec3(0.010, 0.016, 0.062), mix(colorC, vec3(0.08, 0.14, 0.36), 0.55), smoothstep(-0.55, 0.25, q.y));
    col += colorB * 0.30 * exp(-abs(q.y - 0.19) * 10.0);
    // Milky band leaning across the sky.
    vec2 m = rot(0.72) * (q - vec2(0.22, -0.18));
    float dust = fbm(m * vec2(2.4, 5.0) + 3.0), lane = fbm(m * vec2(4.0, 9.0) + dust * 2.0 + 11.0);
    float band = exp(-m.y * m.y * 26.0);
    vec3 milk = mix(vertexColor.rgb, colorB, smoothstep(0.30, 0.70, dust));
    col += milk * band * (0.10 + 0.62 * dust * dust) * smoothstep(0.75, 0.38, lane);
    col += (stars(q, 34.0, 0.20, 0.045, px, t) * 1.7 + stars(q + 3.0, 80.0, 0.24 + 0.30 * band, 0.07, px, t) * 1.2) * smoothstep(0.24, 0.02, q.y);
    col += stars(q + 9.0, 170.0, 0.45 * band, 0.12, px, t) * smoothstep(0.24, 0.02, q.y);
    col += meteor(q, t, 3.7, 0.13, vertexColor.rgb) + meteor(q, t, 5.3, 0.61, colorB) + meteor(q, t, 8.9, 0.37, vec3(1.0));
    float r1 = 0.215 - 0.24 * ridge(q.x * 0.9 + 11.0, 7.0) + 0.09, r2 = 0.215 - 0.10 * ridge(q.x * 1.6 + 3.0, 21.0) + 0.05;
    vec3 far = mix(vec3(0.055, 0.080, 0.190), vec3(0.120, 0.120, 0.270), smoothstep(0.0, 0.20, q.y - r1));
    col = mix(col, far, fill(r1 - q.y, px));
    col = mix(col, vec3(0.018, 0.026, 0.070), max(fill(r2 - q.y, px), pines(q, 30.0, 0.215, 0.060, 3.0, px)));
    if (n > 0.0) {
        col = col * mix(0.70, 0.36, smoothstep(0.0, 0.28, n)) + vec3(0.004, 0.008, 0.022);
        col += vertexColor.rgb * 0.10 * exp(-n * 60.0);
    }
    // Grass on the near shore.
    float gx = p.x * 95.0, gi = floor(gx), k = hash12(vec2(gi, 2.0));
    float blade = 0.500 - 0.055 * k * (0.6 + 0.8 * noise(vec2(p.x * 3.0, 4.0)));
    float bend = (0.500 - p.y) * 5.0 * sin(t * 0.8 + p.x * 4.0);
    col = mix(col, vec3(0.008, 0.012, 0.030), fill((abs(fract(gx + bend) - 0.5) - 0.5 * (p.y - blade) / 0.055) / 95.0, px));
    return col;
}

// ------------------------------------------------------------------ Spirit Grove
vec3 spiritGrove(vec2 p, float px, float t) {
    vec3 glow = vertexColor.rgb, aqua = colorB;
    vec2 c = vec2(0.40, -0.10);
    float mist = fbm(p * vec2(2.0, 4.0) + vec2(t * 0.020, 0.0));
    vec3 col = mix(vec3(0.010, 0.040, 0.050), mix(aqua, glow, 0.4) * 0.60, exp(-length((p - c) * vec2(1.0, 0.75)) * 2.9));
    col += mix(aqua, vec3(1.0), 0.3) * 0.35 * exp(-length(p - c) * 7.0);
    // Shafts of light through the canopy.
    vec2 l = rot(-0.38) * (p - vec2(0.46, -0.70));
    float shaft = smoothstep(0.42, 0.80, noise(vec2(l.x / (0.35 + l.y) * 7.0 + 0.10 * t, 2.0)));
    col += mix(glow, vec3(1.0, 1.0, 0.85), 0.4) * shaft * 0.24 * exp(-l.y * 1.4) * smoothstep(0.55, 0.0, abs(l.x));
    for (int i = 0; i < 4; i++) {
        float fi = float(i), w = 0.13 + 0.085 * fi, x = p.x + fi * 3.7 + 0.004 * fi * sin(t * 0.1);
        float id = floor(x / w), k = hash12(vec2(id, fi + 1.0)), hw = w * (0.055 + 0.085 * k);
        float cx = (0.3 + 0.4 * k) * w, lean = (fract(k * 7.0) - 0.5) * 0.10 * p.y;
        float base = 0.27 + 0.07 * fi;
        float flare = 0.45 * hw * exp(-max(base - p.y, 0.0) * 14.0) + 0.5 * hw * exp(-(p.y + 0.5) * 6.0);
        float d = abs(fract(x / w) * w - cx - lean + 0.004 * (noise(vec2(p.y * 14.0, id)) - 0.5)) - hw - flare;
        float ground = base + 0.035 * (noise(vec2(p.x * 3.0, fi)) - 0.5) - p.y;
        vec3 bark = mix(mix(aqua, vec3(0.03, 0.10, 0.12), 0.72) * 0.55, vec3(0.006, 0.020, 0.024), fi / 3.0);
        if (d < px) {
        float grain = noise(vec2(x * 130.0, p.y * 9.0));
        float side = smoothstep(-hw, 0.0, d) * step(p.x, 9.0);
        vec3 lit = bark * (0.75 + 0.5 * grain) + mix(aqua, glow, 0.5) * 0.30 * side * exp(-length(p - c) * 3.5);
        float moss = smoothstep(0.55, 0.75, noise(vec2(x * 24.0, p.y * 16.0)));
        lit += glow * 0.09 * moss * (1.0 - fi * 0.25);
        col = mix(col, lit, fill(d, px));
        }
        if (ground < px) col = mix(col, bark * 0.9 + glow * 0.09 * noise(vec2(p.x * 60.0, p.y * 90.0)) * exp(ground * 25.0), fill(ground, px));
        col = mix(col, mix(aqua, glow, 0.35) * 0.36, smoothstep(0.42, 0.85, mist) * (0.34 - 0.07 * fi) * smoothstep(-0.15, 0.25, p.y));
    }
    // Leaves overhead.
    if (p.y < -0.15) {
        float canopy = fbm(p * vec2(5.0, 7.0) + vec2(t * 0.015, 4.0)) * 0.36 - 0.52;
        col = mix(col, vec3(0.010, 0.040, 0.038) + glow * 0.07 * noise(p * 60.0), fill(p.y - canopy, 0.008));
    }
    // Glowing mushrooms along the ground.
    vec2 g = vec2(p.x * 7.0, 0.0);
    float id = floor(g.x), k = hash12(vec2(id, 8.0));
    vec2 s = vec2((fract(g.x) - 0.3 - 0.4 * k) / 7.0, p.y - 0.445 - 0.02 * fract(k * 5.0)) / (0.55 + 0.6 * fract(k * 11.0));
    if (k > 0.35) {
        float cap = max(length(s * vec2(1.0, 1.5)) - 0.026, s.y), stem = max(abs(s.x) - 0.0045, max(-s.y, s.y - 0.040));
        float pulse = 0.75 + 0.25 * sin(t * 1.2 + k * 30.0);
        col = mix(col, mix(aqua, vec3(1.0), 0.25) * 0.55, fill(stem, px * 1.3));
        col = mix(col, mix(aqua, vec3(1.0), 0.35 + 0.4 * smoothstep(-0.018, 0.0, s.y)) * pulse, fill(cap, px * 1.3));
        col += aqua * 0.28 * pulse * exp(-length(s) * 26.0);
    }
    col += mix(glow, vec3(1.0, 1.0, 0.7), 0.4) * (specks(p, 7.0, vec2(0.012, -0.010), 0.50, 0.045, px, t) * 1.3 + specks(p, 13.0, vec2(-0.010, -0.014), 0.40, 0.045, px, t) * 0.8);
    return col;
}

// ------------------------------------------------------------------ Ember Peak
vec3 emberPeak(vec2 p, float px, float t) {
    vec3 lava = vertexColor.rgb, gold = colorB;
    vec2 v = p - vec2(0.42, -0.13);
    float smoke = fbm(vec2(p.x * 1.8 - t * 0.02, p.y * 2.6) + 4.0);
    vec3 col = mix(vec3(0.040, 0.016, 0.050), mix(colorC, vec3(0.34, 0.06, 0.05), 0.6), smoothstep(-0.5, 0.25, p.y + (smoke - 0.5) * 0.4));
    col += stars(p, 50.0, 0.12, 0.05, px, t) * smoothstep(-0.05, -0.4, p.y) * smoothstep(0.6, 0.3, smoke);
    // Plume leaning with the wind, lit from below.
    vec2 pl = v; pl.x += 0.34 * pl.y * pl.y * 3.0 + 0.10 * pl.y;
    float width = 0.045 - pl.y * 0.42;
    if (v.y < 0.02 && abs(pl.x) < 2.0 * max(width, 0.01)) {   // outside this the smoke is fully clear
        vec2 uv = vec2(pl.x * 5.0, pl.y * 4.2 + t * 0.10);
        float puff = fbm(uv + fbm(uv * 1.3 + 5.0) * 1.2);
        float plume = smoothstep(1.15, 0.25, abs(pl.x) / max(width, 0.01) + (0.5 - puff) * 1.7) * smoothstep(0.02, -0.03, v.y);
        vec3 ash = mix(vec3(0.075, 0.045, 0.070), vec3(0.36, 0.20, 0.20), puff * puff * 1.5);
        ash += lava * 1.1 * exp(v.y * 7.5) * smoothstep(0.35, 0.75, puff);
        col = mix(col, ash, plume * 0.95);
    }
    col += lava * 0.60 * exp(-length(v) * 7.5);
    // The mountain and the lava running down it.
    float slope = 0.050 + abs(v.x) * (0.95 - 0.35 * smoothstep(0.0, 0.5, abs(v.x))) + 0.020 * (noise(vec2(p.x * 26.0, 3.0)) - 0.5) - 0.050 * smoothstep(0.055, 0.0, abs(v.x)) * 0.35;
    float md = max(slope, 0.052) - 0.052 - v.y;
    if (md < px) {
        vec2 rq = vec2(v.x / (0.25 + v.y), v.y);
        float rock = ridge(rq.x * 3.0 + noise(p * 11.0) * 0.5, 6.0 + v.y * 2.0);
        vec3 stone = mix(vec3(0.030, 0.016, 0.026), vec3(0.17, 0.065, 0.060), smoothstep(0.45, 1.0, rock)) * (1.1 - 0.9 * v.y);
        float flow = 0.0;
        for (int i = 0; i < 4; i++) {
            float fi = float(i), a = (fi - 1.4) * 0.40;
            float cx = a * v.y + 0.050 * (noise(vec2(v.y * 9.0, fi * 7.0)) - 0.5) * smoothstep(0.0, 0.1, v.y) + 0.010 * (fi - 1.5);
            float w = (0.0065 + 0.012 * v.y) * (0.5 + noise(vec2(v.y * 20.0, fi)));
            float d = abs(v.x - cx) - w, crust = noise(vec2((v.x - cx) * 160.0, v.y * 34.0 - t * 0.7 + fi * 5.0));
            float end = smoothstep(0.62 - 0.08 * fi, 0.30, v.y);
            flow = max(flow, fill(d, 0.0022) * end * (0.55 + 0.6 * crust));
            stone += lava * 0.30 * exp(-max(d, 0.0) * 42.0) * end;
        }
        stone = mix(stone, mix(lava, mix(gold, vec3(1.0), 0.35), smoothstep(0.55, 1.1, flow)) * 1.1, clamp(flow * 1.3, 0.0, 1.0));
        col = mix(col, stone, fill(md, px));
    }
    // Glowing fragments thrown from the crater.
    if (v.y < 0.06 + 0.9 * abs(v.x) && v.y > -0.40 && abs(v.x) < 0.42) for (int i = 0; i < 14; i++) {
        float fi = float(i), life = 1.7 + 0.9 * hash12(vec2(fi, 2.0)), k = t / life + fi * 0.37;
        vec2 r = hash22(vec2(fi, floor(k)));
        float f = fract(k) * life;
        vec2 e = v - vec2((r.x - 0.5) * 0.30 * f, 0.01 - (0.24 + 0.16 * r.y) * f + 0.17 * f * f);
        col += mix(lava, gold, 0.5) * exp(-dot(e, e) / 0.0000075) * smoothstep(life, life * 0.5, f) * 1.5 * step(v.y, 0.06 + 0.9 * abs(v.x));
    }
    float r2 = 0.44 - 0.16 * ridge(p.x * 1.4 + 6.0, 31.0) + 0.05;
    col = mix(col, vec3(0.020, 0.008, 0.016) + lava * 0.10 * exp(-(p.y - r2) * 45.0) * step(r2, p.y), fill(r2 - p.y, px));
    col += gold * specks(p, 9.0, vec2(-0.020, -0.050), 0.45, 0.030, px, t) + lava * specks(p, 17.0, vec2(-0.030, -0.080), 0.40, 0.045, px, t);
    return col;
}

// ------------------------------------------------------------------ Sky Isles
void isle(inout vec3 col, vec2 p, vec2 at, float size, float seed, float px, float t, vec3 haze, float fog) {
    vec2 q = (p - at - vec2(0.0, 0.006 * sin(t * 0.45 + seed))) / size;
    float e = px / size;
    if (abs(q.x) > 1.3 || q.y < -0.9 || q.y > 1.5) return;
    float ax = abs(q.x);
    float top = -0.05 * (1.0 - ax * ax) - 0.06 * noise(vec2(q.x * 4.0, seed)) + 0.03;
    float under = (1.0 - pow(ax, 1.5)) * (0.42 + 0.62 * ridge(q.x * 2.2 + seed, seed + 2.0) * (1.0 - ax));
    // Waterfall slipping off the edge.
    float fx = q.x - 0.52, fall = exp(-pow(fx / (0.035 + 0.05 * max(q.y, 0.0)), 2.0)) * smoothstep(-0.03, 0.02, q.y) * smoothstep(1.35, 0.1, q.y);
    vec3 water = mix(vec3(0.75, 0.92, 1.0), vec3(1.0), noise(vec2(fx * 60.0, q.y * 7.0 - t * 1.8)));
    float rock = fill(max(q.y - under, top - q.y), e) * step(ax, 1.0);
    float n = ridge(q.x * 5.0 + seed, q.y * 2.4 + seed);
    vec3 stone = mix(vec3(0.21, 0.17, 0.30), vec3(0.74, 0.56, 0.56), smoothstep(0.40, 1.0, n) * (0.45 + 0.55 * smoothstep(-0.7, 0.9, q.x))) * (1.0 - 0.45 * q.y);
    float turf = top + 0.050 + 0.055 * noise(vec2(q.x * 17.0, seed + 4.0));
    stone = mix(stone, mix(vec3(0.13, 0.42, 0.36), vec3(0.55, 0.80, 0.42), smoothstep(turf, top, q.y)), fill(q.y - turf, e));
    col = mix(col, mix(stone, haze, fog), rock);
    // Round-topped trees.
    for (int i = 0; i < 5; i++) {
        float fi = float(i), k = hash12(vec2(fi, seed)), x = -0.70 + 0.27 * fi + 0.10 * k, r = 0.085 + 0.075 * k;
        vec2 c = q - vec2(x, -0.05 - r * 1.25);
        float trunk = max(abs(c.x) - 0.012, max(-c.y, c.y - r * 1.4));
        float crown = length(c * vec2(1.0, 1.1)) - r * (0.86 + 0.28 * noise(normalize(c + 1e-4) * 3.0 + fi * 5.0));
        col = mix(col, mix(vec3(0.26, 0.17, 0.22), haze, fog), fill(trunk, e));
        vec3 leaf = mix(vec3(0.42, 0.16, 0.42), mix(vertexColor.rgb, vec3(1.0, 0.86, 0.86), 0.35), smoothstep(-1.0, 1.0, (c.x * 0.6 - c.y) / r + (noise(c * 40.0) - 0.5) * 0.9));
        col = mix(col, mix(leaf, haze, fog), fill(crown, e));
    }
    col = mix(col, mix(water, haze, fog * 0.6), fall * 0.80);
}

vec3 skyIsles(vec2 p, float px, float t) {
    vec3 haze = vec3(0.74, 0.66, 0.88);
    vec3 col = mix(vec3(0.12, 0.26, 0.62), mix(colorB, vec3(0.60, 0.64, 0.92), 0.55), smoothstep(-0.55, 0.12, p.y));
    col = mix(col, vec3(1.0, 0.78, 0.78), smoothstep(0.0, 0.45, p.y) * 0.8);
    // A pale ringed moon in daylight.
    vec2 m = p - vec2(0.12, -0.33);
    float d = length(m), ringD = length((rot(0.45) * m) * vec2(1.0, 4.6));
    vec3 moon = mix(col, vec3(0.92, 0.95, 1.0), 0.42 * smoothstep(-0.10, 0.09, m.x - m.y) * (0.8 + 0.4 * fbm(m * 14.0)));
    float band = smoothstep(0.125, 0.130, ringD) * smoothstep(0.185, 0.180, ringD) * (0.6 + 0.4 * sin(ringD * 420.0));
    float before = step(0.0, (rot(0.45) * m).y);
    col = mix(col, vec3(0.95, 0.94, 1.0), band * 0.38 * (1.0 - before));
    col = mix(col, moon, fill(d - 0.095, px));
    col = mix(col, vec3(0.95, 0.94, 1.0), band * 0.42 * before);
    cloudBank(col, p, 0.13, 2.8, 51.0, t, vec3(1.0, 0.95, 0.96), vec3(0.62, 0.60, 0.88));
    isle(col, p, vec2(0.10, -0.02), 0.060, 3.0, px, t, haze, 0.55);
    isle(col, p, vec2(-0.62, -0.12), 0.110, 8.0, px, t, haze, 0.38);
    isle(col, p, vec2(0.74, 0.10), 0.085, 14.0, px, t, haze, 0.40);
    cloudBank(col, p, 0.29, 2.1, 7.0, t * 1.8, vec3(1.0, 0.92, 0.94), vec3(0.58, 0.50, 0.80));
    isle(col, p, vec2(0.47, -0.10), 0.205, 21.0, px, t, haze, 0.06);
    cloudBank(col, p, 0.45, 1.6, 29.0, t * 2.8, vec3(1.0, 0.86, 0.90), vec3(0.48, 0.38, 0.70));
    vec4 leaf = petal(p, 6.0, 9.0, t, px);
    col = mix(col, leaf.rgb, leaf.a * 0.9);
    return col * mix(vec3(0.84), vec3(0.62, 0.55, 0.72), smoothstep(0.10, 0.48, p.y));
}

// ------------------------------------------------------------------ Aurora Gate
vec3 auroraGate(vec2 p, float px, float t) {
    vec3 green = vertexColor.rgb, violet = colorB, red = colorC;
    vec3 col = mix(vec3(0.008, 0.018, 0.060), vec3(0.055, 0.100, 0.200), smoothstep(-0.5, 0.25, p.y));
    col += (stars(p, 42.0, 0.20, 0.045, px, t) * 1.4 + stars(p, 95.0, 0.20, 0.07, px, t)) * smoothstep(0.2, -0.2, p.y);
    float r1 = 0.23 - 0.24 * ridge(p.x * 1.0 + 17.0, 12.0) + 0.09;
    // Curtains: a sharp lower hem with rays reaching up.
    if (p.y < r1 + px) for (int i = 0; i < 3; i++) {   // the mountains hide the rest
        float fi = float(i), x = p.x * (1.0 + 0.25 * fi) + fi * 3.1;
        float hem = 0.02 - 0.085 * fi + 0.16 * (noise(vec2(x * 1.3 + t * 0.045, fi)) - 0.5) + 0.05 * sin(x * 4.0 + t * 0.16 + fi);
        float up = hem - p.y;
        float ray = 0.45 + 0.85 * noise(vec2(x * 24.0 + 3.0 * noise(vec2(x * 3.0, t * 0.15)), t * 0.35 + fi)) * noise(vec2(x * 7.0 - t * 0.08, fi + 4.0)) * 1.6;
        float a = smoothstep(-0.012, 0.012, up) * exp(-up * 6.0) * ray + 0.10 * exp(-abs(up) * 12.0);
        col += mix(green, violet, smoothstep(0.02, 0.30, up)) * a * (0.72 - 0.17 * fi);
    }
    float near = 0.27 + 0.030 * sin(p.x * 2.2 + 0.5);
    if (p.y > r1 - px && p.y <= near) {
        float snow = ridge(p.x * 5.0 + p.y * 3.0, 3.0 + p.y * 4.0);
        col = mix(col, mix(vec3(0.050, 0.085, 0.170), mix(vec3(0.34, 0.50, 0.66), green, 0.20), smoothstep(0.55, 1.0, snow) * smoothstep(0.16, 0.0, p.y - r1)), fill(r1 - p.y, px));
    }
    col = mix(col, vec3(0.018, 0.040, 0.075), pines(p, 21.0, near + 0.01, 0.115, 9.0, px));
    if (p.y > near) {
        float n = p.y - near;
        vec3 field = mix(vec3(0.24, 0.40, 0.54), vec3(0.075, 0.130, 0.240), smoothstep(0.0, 0.25, n));
        field = mix(field, field * 0.70 + green * 0.10, noise(vec2(p.x * 3.0, n * 22.0)));
        col = field + vec3(0.6, 0.8, 1.0) * 0.10 * step(0.985, hash12(floor(p * 420.0)));
    }
    // Stone steps climbing to a row of plain wooden gates, nearest last.
    for (int i = 4; i >= 0; i--) {
        float fi = float(i), s = 0.30 / (1.0 + 0.62 * fi);
        vec2 g = (p - vec2(0.44 - 0.022 * fi, 0.395 - 0.042 * fi + 0.004 * fi * fi)) / s;
        float e = px / s, ax = abs(g.x), shade = 0.95 / (1.0 + 0.35 * fi);
        vec2 l = g - vec2(0.012 * sin(t * 0.9 + fi), -0.66);
        float flick = 0.90 + 0.10 * sin(t * 4.0 + fi * 2.0);
        if (ax < 0.90 && g.y > -1.35 && g.y < 0.10) {
        float post = max(abs(ax - 0.50 - g.y * -0.03) - 0.040, max(-g.y - 1.02, g.y));
        float beam = max(ax - 0.66, abs(g.y + 0.80) - 0.034);
        float roofY = g.y + 1.05 + 0.10 * ax * ax;
        float roof = max(ax - 0.80, abs(roofY) - 0.050), snowCap = max(ax - 0.81, abs(roofY + 0.066) - 0.024);
        vec3 paint = red * shade * (0.45 + 0.40 * smoothstep(0.05, -0.04, ax - 0.50) + 0.10 * noise(g * vec2(60.0, 5.0)));
        col = mix(col, paint, fill(min(post, beam), e));
        col = mix(col, vec3(0.040, 0.035, 0.060), max(fill(roof, e), fill(max(post, -0.10 - g.y), e)));
        col = mix(col, mix(vec3(0.75, 0.88, 0.98), green, 0.15) * shade, fill(snowCap, e));
        // A lamp hanging in each gate.
        col = mix(col, vec3(1.0, 0.80, 0.46) * flick, fill(box(l, vec2(0.040, 0.058), 0.028), e));
        }
        col += vec3(1.0, 0.55, 0.22) * 0.34 * exp(-length(l) * 5.5) * flick * shade;
    }
    for (int i = 0; i < 3; i++) {
        float c = 16.0 - 4.5 * float(i);
        col += vec3(0.85, 0.93, 1.0) * specks(p, c, vec2(-0.016, 0.040 + 0.018 * float(i)), 0.60, 0.050, px, t) * (0.55 + 0.15 * float(i));
    }
    return col;
}

// ------------------------------------------------------------------ Plain colour themes
// Light only, laid over the blurred world: ribbons, rising specks and now and then a meteor in the theme's colours.
vec4 drift(vec2 p, float px, float t) {
    vec3 col = vec3(0.0);
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float mid = -0.26 + 0.27 * fi + 0.10 * sin(p.x * (1.7 + 0.5 * fi) + t * (0.26 + 0.07 * fi) + fi * 2.1)
                + 0.045 * sin(p.x * 4.3 - t * 0.42 + fi * 4.0);
        float width = 0.050 + 0.028 * sin(p.x * 2.3 + t * 0.21 + fi * 1.7), off = (p.y - mid) / width;
        float strands = 0.55 + 0.45 * noise(vec2(p.x * 5.0 + t * 0.30, off * 1.6 + fi * 7.0));
        col += mix(vertexColor.rgb, colorB, 0.5 + 0.5 * sin(p.x * 1.9 + t * 0.17 + fi * 2.0)) * exp(-off * off) * strands * (0.34 - 0.06 * fi);
    }
    col += mix(vertexColor.rgb, vec3(1.0), 0.45) * (specks(p, 8.0, vec2(0.010, -0.030), 0.45, 0.040, px, t)
            + specks(p, 15.0, vec2(-0.008, -0.045), 0.40, 0.045, px, t) * 0.8);
    col += meteor(p, t, 6.1, 0.29, mix(colorB, vec3(1.0), 0.3));
    float a = clamp(max(col.r, max(col.g, col.b)), 0.0, 1.0);
    return vec4(col / max(a, 1e-3), a);
}

void main() {
    vec2 p = scenePos;
    float px = max(fwidth(p.y), 1e-5);
    float t = sceneTime;
    if (sceneFlag > 16.5) {
        vec4 light = drift(p, px, t);
        fragColor = vec4(light.rgb, light.a * vertexColor.a) * ColorModulator;
        return;
    }
    // The calmest scenes run a little faster, so they read as moving at a glance.
    if (sceneFlag > 1.5 && sceneFlag < 2.5) t *= 1.5;
    else if (sceneFlag > 4.5 && sceneFlag < 5.5) t *= 1.6;
    else if (sceneFlag > 5.5 && sceneFlag < 6.5) t *= 2.0;
    else if (sceneFlag > 9.5 && sceneFlag < 10.5) t *= 1.7;
    else if (sceneFlag > 11.5 && sceneFlag < 13.5) t *= 1.6;
    else if (sceneFlag > 14.5 && sceneFlag < 15.5) t *= 2.0;
    vec3 col;
    if (sceneFlag < 1.5) col = edgerunners(p, px, t);
    else if (sceneFlag < 2.5) col = waifu(p, px, t);
    else if (sceneFlag < 3.5) col = evangelion(p, px, t);
    else if (sceneFlag < 4.5) col = jujutsu(p, px, t);
    else if (sceneFlag < 5.5) col = chainsaw(p, px, t);
    else if (sceneFlag < 6.5) col = blackHole(p, px, t);
    else if (sceneFlag < 7.5) col = lastTrain(p, px, t);
    else if (sceneFlag < 8.5) col = highTide(p, px, t);
    else if (sceneFlag < 9.5) col = lanternRiver(p, px, t);
    else if (sceneFlag < 10.5) col = summerRoof(p, px, t);
    else if (sceneFlag < 11.5) col = stormfront(p, px, t);
    else if (sceneFlag < 12.5) col = stargazer(p, px, t);
    else if (sceneFlag < 13.5) col = spiritGrove(p, px, t);
    else if (sceneFlag < 14.5) col = emberPeak(p, px, t);
    else if (sceneFlag < 15.5) col = skyIsles(p, px, t);
    else col = auroraGate(p, px, t);

    // Bright light rolls off instead of clipping, and the edges fall away gently.
    col = max(col, vec3(0.0));
    col = mix(col, 0.72 + 0.28 * (1.0 - exp(-(col - 0.72) / 0.28)), step(0.72, col));
    col *= 1.0 - 0.34 * smoothstep(0.35, 1.15, length(p * vec2(0.80, 1.15)));
    // A touch of noise hides colour steps in the dark gradients.
    col += (hash12(gl_FragCoord.xy + fract(t) * 61.0) - 0.5) / 160.0;
    fragColor = vec4(clamp(col, 0.0, 1.0), vertexColor.a) * ColorModulator;
}
