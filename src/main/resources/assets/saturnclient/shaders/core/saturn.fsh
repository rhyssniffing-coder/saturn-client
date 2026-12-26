#version 330
#extension GL_ARB_separate_shader_objects : require
// The title screen's Saturn (sceneFlag 0) and the moon surface in front of it (sceneFlag 1).
// Saturn: scenePos in planet radii, in the planet's tilted frame (x right, y down).
// Surface: scenePos centred on the screen, in units of the screen height (y down).
layout(std140) uniform DynamicTransforms { mat4 ModelViewMat; mat4 TextureMat; vec4 ColorModulator; vec3 ModelOffset; };
layout(location=0) in vec2 scenePos;
layout(location=1) flat in vec3 lightColor;   // lit tint of the palette
layout(location=2) flat in vec3 darkColor;    // shadow tint of the palette
layout(location=3) flat in float sceneTime;
layout(location=4) in vec4 vertexColor;       // rgb = accent, a = opacity
layout(location=5) flat in float sceneFlag;
layout(location=0) out vec4 fragColor;

const float OPEN = 0.30;       // how far the rings tip toward the viewer
const float SQUASH = 0.92;     // a gas giant is flatter at the poles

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

float fbm(vec2 p) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 5; i++) { s += a * noise(p); p = mat2(1.62, 1.18, -1.18, 1.62) * p + vec2(3.1, 4.7); a *= 0.5; }
    return s / 0.96875;
}

float span(float x, float a, float b, float aa) { return smoothstep(a - aa, a + aa, x) * (1.0 - smoothstep(b - aa, b + aa, x)); }

// One groove frequency, faded to its average before it would shimmer.
float groove(float rr, float freq, float seed, float aa) { return mix(noise(vec2(rr * freq, seed)), 0.5, clamp(aa * freq * 1.3, 0.0, 1.0)); }

// Opacity of the rings at a distance from the planet: C, B, Cassini division, A with its thin gap, F.
float ringOpacity(float rr, float aa) {
    float fine = 0.40 * groove(rr, 26.0, 1.5, aa) + 0.35 * groove(rr, 75.0, 4.5, aa) + 0.25 * groove(rr, 210.0, 8.5, aa);
    float c = span(rr, 1.24, 1.52, aa) * mix(0.10, 0.34, smoothstep(1.24, 1.52, rr)) * (0.45 + 1.1 * fine);
    float b = span(rr, 1.53, 1.95, aa) * (0.70 + 0.30 * smoothstep(1.53, 1.70, rr)) * (0.55 + 0.80 * fine);
    float gap = span(rr, 1.95, 2.03, aa) * 0.09;
    float a = span(rr, 2.03, 2.27, aa) * (0.52 + 0.42 * fine) * (1.0 - 0.90 * span(rr, 2.205, 2.216, aa));
    float f = span(rr, 2.325, 2.337, aa) * 0.28;
    return clamp(c + b + gap + a + f, 0.0, 0.97);
}

void over(inout vec4 dst, vec3 c, float a) { dst = vec4(c * a, a) + dst * (1.0 - a); }

vec4 moonBody(vec2 p, vec2 at, float size, float px, vec3 L, float seed) {
    vec2 d = (p - at) / size;
    float r = length(d), cover = smoothstep(px / size, -px / size, r - 1.0);
    if (cover <= 0.0) return vec4(0.0);
    vec3 n = vec3(d.x, -d.y, sqrt(max(0.0, 1.0 - r * r)));
    vec3 c = mix(vec3(0.46, 0.45, 0.47), vec3(0.88, 0.86, 0.84), fbm(d * 2.6 + seed));
    return vec4(c * (0.03 + 1.05 * smoothstep(-0.05, 0.75, dot(n, L))), cover);
}

vec4 saturn(vec2 p, float t) {
    vec3 L = normalize(vec3(-0.72, 0.42, 0.55));             // x right, y up, z to the viewer
    float K = sqrt(1.0 - OPEN * OPEN);
    vec3 N = vec3(0.0, K, OPEN), V = vec3(0.0, -OPEN, K);    // ring plane: normal, and the axis across x
    vec2 q = vec2(p.x, p.y / SQUASH);
    float r = length(q), px = max(fwidth(r), 1e-4);
    vec4 acc = vec4(0.0);

    // Warm natural colours, leaning a little toward the menu's palette.
    vec3 cream = mix(vec3(1.00, 0.89, 0.68), lightColor, 0.22);
    vec3 ochre = mix(vec3(0.76, 0.54, 0.31), mix(darkColor, lightColor, 0.45), 0.20);
    vec3 umber = mix(vec3(0.47, 0.30, 0.18), darkColor, 0.25);

    // Thin glow of the upper atmosphere on the sunlit side.
    vec2 dir = q / max(r, 1e-4);
    float sun = clamp(dot(vec2(dir.x, -dir.y), normalize(L.xy)) * 0.6 + 0.4, 0.0, 1.0);
    float halo = exp(-max(r - 1.0, 0.0) * 13.0) * 0.42 * sun + exp(-max(r - 1.0, 0.0) * 3.2) * 0.10 * sun;
    over(acc, mix(cream, vertexColor.rgb, 0.55), halo * smoothstep(3.0, 1.6, r));

    // Two small moons on wide, slow orbits.
    vec4 moons[2];
    float side[2];
    for (int i = 0; i < 2; i++) {
        float a = t * (i == 0 ? 0.050 : 0.032) + (i == 0 ? 3.6 : 0.7), reach = i == 0 ? 2.62 : 2.95;
        moons[i] = moonBody(p, vec2(cos(a) * reach, sin(a) * reach * OPEN), i == 0 ? 0.055 : 0.034, px, L, float(i) * 9.0);
        side[i] = sin(a);
        if (side[i] < 0.0) over(acc, moons[i].rgb, moons[i].a);
    }

    // Rings.
    float rr = length(vec2(p.x, p.y / OPEN)), raa = max(fwidth(rr), 1e-4);
    float ringA = ringOpacity(rr, raa);
    vec3 ringC = vec3(0.0);
    if (ringA > 0.002) {
        vec3 P = vec3(p.x, -p.y, p.y * K / OPEN);
        float along = dot(P, L);
        vec3 off = P - along * L;
        off.y /= SQUASH;
        float shadow = along < 0.0 ? 1.0 - smoothstep(0.965, 1.035, length(off)) : 0.0;
        float tone = groove(rr, 34.0, 12.5, raa) * 0.5 + groove(rr, 9.0, 3.5, raa) * 0.5;
        ringC = mix(mix(umber, ochre, 0.75), cream, clamp(0.25 + 0.95 * tone, 0.0, 1.0));
        ringC = mix(ringC, vec3(0.80, 0.80, 0.84), 0.45 * smoothstep(2.00, 2.10, rr));
        ringC = mix(ringC, umber, 0.55 * smoothstep(1.52, 1.24, rr));
        // Ice catches the light: broad sheen on the sun side and small glints riding round.
        vec2 around = vec2(p.x, p.y / OPEN) / rr;
        float spin = t * 0.020, cs = cos(spin), sn = sin(spin);
        vec2 turned = mat2(cs, -sn, sn, cs) * around;
        float sheen = pow(max(dot(around, normalize(vec2(-0.80, 0.60))), 0.0), 3.0);
        float ice = pow(noise(vec2(rr * 120.0, 0.0) + turned * 85.0), 14.0) * clamp(1.0 - raa * 60.0, 0.0, 1.0);
        ringC = ringC * (0.70 + 0.38 * sheen) + vec3(1.0, 0.97, 0.92) * ice * 0.55;
        ringC *= 1.0 - 0.955 * shadow;
    }
    if (p.y < 0.0) over(acc, ringC, ringA);

    // Globe.
    float cover = smoothstep(px, -px, r - 1.0);
    if (cover > 0.0) {
        float rc = min(r, 0.9999);
        vec3 n = vec3(q.x, -q.y, sqrt(1.0 - rc * rc));
        // Latitude follows the tipped pole, so the bands curve with the rings.
        float up = dot(n, N), lat = asin(clamp(up, -1.0, 1.0));
        float lon = atan(n.x, dot(n, V)) + t * 0.012;
        vec2 flow = vec2(lon * 3.0, lat * 16.0);
        float curl = fbm(flow + vec2(2.0 * fbm(flow * 0.7 + 5.0), 0.0)) - 0.5;
        float l = lat + curl * 0.022;
        float broad = noise(vec2(l * 7.0 + 3.0, 2.5)), mid = noise(vec2(l * 19.0, 7.5)), thin = noise(vec2(l * 52.0, 13.5));
        float tone = clamp(0.10 + 0.55 * broad + 0.30 * mid + 0.17 * thin + curl * 0.16, 0.0, 1.0);
        vec3 surface = mix(ochre, cream, smoothstep(0.18, 0.78, tone));
        surface = mix(surface, umber, 0.45 * smoothstep(0.42, 0.18, tone));
        surface = mix(surface, vec3(1.0, 0.95, 0.83), 0.45 * exp(-lat * lat * 34.0));                // pale equator
        surface = mix(surface, mix(vec3(0.55, 0.60, 0.56), ochre, 0.45), 0.60 * smoothstep(0.85, 1.35, abs(lat)));   // cool poles
        // A white storm trailing along one band.
        float sl = mod(lon - 1.0, 6.2831853) - 3.1415927;
        float storm = exp(-pow((lat - 0.52 - 0.012 * sin(sl * 14.0)) * 24.0, 2.0)) * smoothstep(-0.10, 0.05, sl) * smoothstep(1.5, 0.0, sl);
        surface = mix(surface, vec3(1.0, 0.98, 0.93), storm * (0.35 + 0.65 * fbm(flow * vec2(2.0, 1.5))) * 0.75);

        float diffuse = dot(n, L);
        float light = smoothstep(-0.10, 0.90, diffuse) * (0.55 + 0.45 * pow(n.z, 0.45));
        // The rings throw their shadow across the globe, softened by the sun's width.
        float reach = -dot(n, N) / dot(L, N);
        if (reach > 0.0) {
            vec3 Q = n + reach * L;
            light *= 1.0 - 0.86 * ringOpacity(length(vec2(Q.x, dot(Q, V))), 0.012);
        }
        // Sunlight bounced off the rings keeps the night side from going flat black.
        vec3 night = surface * (0.020 + 0.050 * smoothstep(0.0, 0.8, up)) + darkColor * 0.030;
        vec3 color = night + surface * light * 1.12;
        color = mix(color, color * vec3(1.10, 0.80, 0.62), 0.55 * smoothstep(0.42, 0.05, diffuse));
        color += mix(cream, vertexColor.rgb, 0.6) * pow(1.0 - n.z, 4.0) * 0.40 * smoothstep(0.0, 0.7, diffuse);
        over(acc, color, cover);
    }
    if (p.y >= 0.0) over(acc, ringC, ringA);
    for (int i = 0; i < 2; i++) if (side[i] >= 0.0) over(acc, moons[i].rgb, moons[i].a);
    return acc;
}

// ------------------------------------------------------------------ Moon surface
float craters(vec2 g, float seed) {
    vec2 id = floor(g);
    float h = 0.0;
    for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
        vec2 c = id + vec2(i, j);
        float k = hash12(c + seed);
        if (k > 0.55) continue;
        float size = 0.16 + 0.34 * fract(k * 23.0);
        float d = length(g - c - 0.25 - 0.5 * hash22(c + seed * 2.0)) / size;
        h += size * (d < 1.0 ? (d * d - 1.0) * 0.30 + 0.16 * smoothstep(0.70, 1.0, d) : 0.16 * exp(-(d - 1.0) * 5.0));
    }
    return h;
}

float relief(vec2 g, float fade) {
    return craters(g * 0.55, 3.0) * 1.7 + craters(g * 1.5, 11.0) * 0.60 * fade + craters(g * 4.2, 27.0) * 0.12 * fade * fade
            + fbm(g * 0.45) * 0.80 + (fbm(g * 3.0) - 0.5) * 0.10 * fade * fade;
}

float skyline(float x, float seed, float rough) {
    return noise(vec2(x * 1.7, seed)) * 0.6 + noise(vec2(x * 4.6, seed + 3.0)) * 0.28 + (noise(vec2(x * 15.0, seed + 6.0)) - 0.5) * 0.12 * rough;
}

vec4 surface(vec2 p) {
    float px = max(fwidth(p.y), 1e-5);
    vec4 acc = vec4(0.0);
    vec3 rock = mix(vec3(0.60, 0.58, 0.62), lightColor, 0.22), shade = mix(vec3(0.030, 0.028, 0.045), darkColor, 0.22);
    // Far ranges, lit along their sunward slopes.
    for (int i = 0; i < 2; i++) {
        float fi = float(i), seed = 4.0 + fi * 13.0, base = 0.345 + 0.028 * fi, tall = 0.115 - 0.035 * fi;
        float top = base - tall * skyline(p.x + fi * 5.0, seed, 1.0);
        if (p.y < top - px) continue;
        float slope = (skyline(p.x + 0.004 + fi * 5.0, seed, 1.0) - skyline(p.x - 0.004 + fi * 5.0, seed, 1.0)) / 0.008;
        float crag = fbm(vec2(p.x * 26.0 + (p.y - top) * 22.0, (p.y - top) * 34.0 + fi * 9.0));
        float light = clamp(0.20 + slope * 0.16 + (crag - 0.5) * 1.1, 0.0, 1.0) * smoothstep(0.10, 0.0, p.y - top);
        over(acc, mix(shade * (1.6 - 0.5 * fi), rock * (0.50 + 0.10 * fi), light), smoothstep(-px, px, p.y - top));
    }
    float edge = 0.372 + 0.010 * sin(p.x * 2.1 + 0.8) - 0.012 * noise(vec2(p.x * 5.0, 2.0));
    float cover = smoothstep(-px, px, p.y - edge);
    if (cover > 0.0) {
        float depth = 0.115 / (p.y - 0.318);
        vec2 g = vec2(p.x * depth * 3.1 + 7.0, depth * 3.1);
        float fade = clamp(1.7 - depth * 0.75, 0.0, 1.0), e = 0.020 * depth;
        float h = relief(g, fade), hx = relief(g + vec2(e, 0.0), fade), hy = relief(g + vec2(0.0, e), fade);
        vec3 n = normalize(vec3(-(hx - h) / e, -(hy - h) / e, 1.9));
        float light = max(dot(n, normalize(vec3(-0.80, -0.25, 0.42))), 0.0);
        vec3 c = shade + rock * (0.80 + 0.35 * fbm(g * 3.0)) * light * 0.50;
        c = mix(c, mix(shade, rock, 0.22), smoothstep(1.2, 2.2, depth) * 0.7);
        c *= mix(1.0, 0.50, smoothstep(0.42, 0.52, p.y));
        c += vertexColor.rgb * 0.035;
        over(acc, c, cover);
    }
    return acc;
}

void main() {
    vec4 c = sceneFlag < 0.5 ? saturn(scenePos, sceneTime) : surface(scenePos);
    if (c.a < 0.002) discard;
    vec3 rgb = c.rgb / c.a;
    rgb = mix(rgb, 0.80 + 0.20 * (1.0 - exp(-(rgb - 0.80) / 0.20)), step(0.80, rgb));
    rgb += (hash12(gl_FragCoord.xy) - 0.5) / 200.0;
    fragColor = vec4(clamp(rgb, 0.0, 1.0), c.a * vertexColor.a) * ColorModulator;
}
