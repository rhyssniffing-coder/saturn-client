#version 330
#extension GL_ARB_separate_shader_objects : require
// "Liquid glass": a thick, clear glass slab. The blurred scene is bent through a
// convex bevel at the edges (with slight chromatic dispersion), brightened like
// light passing through glass, and lit by a specular rim on the upper-left edge
// and a softer caustic on the lower-right edge.
// solidPanel.rgb carries parameters: r = hover, g = tint strength, b = refraction.
layout(std140) uniform DynamicTransforms { mat4 ModelViewMat; mat4 TextureMat; vec4 ColorModulator; vec3 ModelOffset; };
uniform sampler2D Sampler0;
layout(location=0) in vec2 localPosition;
layout(location=1) flat in vec2 size;
layout(location=2) flat in float radius;
layout(location=3) in vec4 vertexColor;
layout(location=4) in vec2 sceneUv;
layout(location=5) flat in vec4 solidPanel;
layout(location=6) flat in float glassOpacity;
layout(location=7) flat in float edges;
layout(location=8) flat in vec4 cornerRadii;
layout(location=9) flat in vec4 filletRadii;
layout(location=0) out vec4 fragColor;

void main() {
    float hover = solidPanel.r;
    float tintStrength = solidPanel.g;
    float refraction = solidPanel.b;

    vec2 halfSize = size * 0.5;
    vec2 p = localPosition - halfSize;
    float corner = min(radius, min(halfSize.x, halfSize.y));
    vec2 w = abs(p) - (halfSize - corner);
    float distance = length(max(w, 0.0)) + min(max(w.x, w.y), 0.0) - corner;
    vec2 normal = (w.x > 0.0 && w.y > 0.0) ? normalize(w) : (w.x > w.y ? vec2(1.0, 0.0) : vec2(0.0, 1.0));
    normal *= sign(p + 1e-5);

    float aa = max(fwidth(distance), 1e-4);
    float coverage = 1.0 - smoothstep(-aa * 0.5, aa * 0.5, distance);
    if (coverage <= 0.0) discard;

    // Local units -> scene uv, for an axis-aligned quad.
    vec2 uvPerUnit = vec2(dFdx(sceneUv.x) / max(abs(dFdx(localPosition.x)), 1e-5) * sign(dFdx(localPosition.x) + 1e-9),
                          dFdy(sceneUv.y) / max(abs(dFdy(localPosition.y)), 1e-5) * sign(dFdy(localPosition.y) + 1e-9));

    // Convex bevel: the closer to the rim, the stronger the bend.
    float bevel = max(min(corner * 1.15, min(halfSize.x, halfSize.y)), 2.0);
    float depth = clamp(-distance / bevel, 0.0, 1.0);
    float bend = pow(1.0 - depth, 2.4);
    vec2 offset = -normal * bend * bevel * refraction * (0.9 + 0.5 * hover);
    // Gentle magnification of the middle of the slab.
    offset += -p * 0.06 * refraction;
    float disperse = bend * 0.22;
    vec3 scene;
    scene.r = texture(Sampler0, sceneUv + offset * (1.0 + disperse) * uvPerUnit).r;
    scene.g = texture(Sampler0, sceneUv + offset * uvPerUnit).g;
    scene.b = texture(Sampler0, sceneUv + offset * (1.0 - disperse) * uvPerUnit).b;

    // Light passing through clear glass: brighter, a little more saturated.
    float luminance = dot(scene, vec3(0.2126, 0.7152, 0.0722));
    scene = mix(vec3(luminance), scene, 1.12);
    vec3 glass = scene * (1.06 + 0.10 * hover) + vec3(0.035 + 0.035 * hover);
    glass = mix(glass, vertexColor.rgb, tintStrength);

    // Milky body: thicker glass scatters a bit more near the bottom.
    float vertical = clamp(localPosition.y / max(size.y, 1.0), 0.0, 1.0);
    glass += vec3(1.0) * (0.05 * (1.0 - vertical) + 0.02);

    // Rim lighting.
    vec2 lightDir = normalize(vec2(-0.55, -1.0));
    float facing = dot(normal, lightDir);
    float rimWidth = 1.1 * aa + 0.6;
    float rim = exp(-max(-distance, 0.0) / rimWidth);
    float inner = exp(-max(-distance, 0.0) / (bevel * 0.55));
    float specular = rim * (0.55 * max(facing, 0.0) + 0.35 * max(-facing, 0.0) + 0.12);
    float caustic = inner * (0.10 * max(-facing, 0.0) + 0.08 * max(facing, 0.0));
    glass += vec3(1.0) * (specular * (0.85 + 0.4 * hover) + caustic);
    glass += vertexColor.rgb * inner * 0.10 * (0.4 + hover);

    float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    glass += (grain - 0.5) / 255.0;

    fragColor = vec4(min(glass, vec3(1.0)), glassOpacity * coverage) * ColorModulator;
    if (fragColor.a < 0.001) discard;
}
