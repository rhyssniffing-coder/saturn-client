#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D CharacterSampler;

layout(std140) uniform SaturnAnimeSkyInverse { mat4 InverseViewProjection; };
layout(std140) uniform SaturnAnimeSkyConfig { vec4 Config; vec4 Extra; };
layout(std140) uniform SaturnAnimeSkyTint { vec4 Top; vec4 Bottom; vec4 Accent; vec4 Camera; };
// The theme's character mural: where it sits on screen (framebuffer UV), which
// atlas cell holds it, and how strongly it shows.
layout(std140) uniform SaturnAnimeSkyCharacter { vec4 ScreenRect; vec4 AtlasRect; vec4 Params; };

layout(location=0) in vec2 texCoord;
layout(location=0) out vec4 fragColor;

float hash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

vec3 animeSky(vec3 direction, vec2 uv) {
    float height = clamp(direction.y * 0.5 + 0.5, 0.0, 1.0);
    float horizon = clamp(Config.x, 0.0, 1.0);
    float blend = smoothstep(0.48 + (horizon - 0.5) * 0.45, 0.98, height);
    vec3 color = mix(Bottom.rgb, Top.rgb, blend);

    float band = exp(-abs(direction.y) * 9.0);
    color = mix(color, Accent.rgb, band * 0.32);

    float drift = Extra.x * 0.012;
    float clouds = noise(uv * vec2(4.0, 2.2) + vec2(drift, drift * 0.35));
    clouds += 0.5 * noise(uv * vec2(9.0, 4.4) - vec2(drift * 1.7, 0.0));
    clouds = smoothstep(0.82, 1.25, clouds) * Extra.z * smoothstep(-0.05, 0.35, direction.y);
    color = mix(color, mix(color, vec3(1.0), 0.45), clouds);

    vec2 cell = floor(uv * vec2(320.0, 180.0));
    float star = step(0.9975, hash(cell + floor(Extra.x * 0.35)));
    star *= smoothstep(0.08, 0.55, direction.y) * Extra.w;
    color += star * 0.65;

    float sun = pow(max(dot(direction, normalize(vec3(0.35, 0.82, -0.45))), 0.0), 96.0);
    color += Accent.rgb * sun * 0.35;
    return color;
}

void main() {
    vec4 scene = texture(InSampler, texCoord);
    float depth = texture(DepthSampler, texCoord).r;
    bool sky = depth <= 0.00001 || depth >= 0.99999;
    if (!sky || Config.y <= 0.001) {
        fragColor = scene;
        return;
    }

    vec2 clip = texCoord * 2.0 - 1.0;
    float clipZ = Config.z > 0.5 ? depth : depth * 2.0 - 1.0;
    vec4 world = InverseViewProjection * vec4(clip, clipZ, 1.0);
    vec3 direction = abs(world.w) < 0.000001
        ? vec3(0.0, 1.0, 0.0)
        : normalize(world.xyz / world.w - Camera.xyz);

    vec3 themed = animeSky(direction, texCoord);

    // Character mural, only on sky pixels: the terrain silhouette cuts it out,
    // so the art reads as part of the sky rather than a HUD sticker. The frame
    // is vertically centred, so screen-UV orientation never moves it.
    if (Params.x > 0.001) {
        vec2 cell = (texCoord - ScreenRect.xy) / (ScreenRect.zw - ScreenRect.xy);
        if (all(greaterThanEqual(cell, vec2(0.0))) && all(lessThanEqual(cell, vec2(1.0)))) {
            // Atlas cells are stored top-down; framebuffer UV runs bottom-up.
            vec4 art = texture(CharacterSampler, mix(AtlasRect.xy, AtlasRect.zw, vec2(cell.x, 1.0 - cell.y)));
            vec2 edge = min(cell, 1.0 - cell);
            float feather = smoothstep(0.0, 0.14, min(edge.x, edge.y));
            themed = mix(themed, art.rgb, clamp(Params.x * feather * art.a, 0.0, 1.0));
        }
    }
    fragColor = vec4(mix(scene.rgb, themed, clamp(Config.y, 0.0, 1.0)), scene.a);
}
