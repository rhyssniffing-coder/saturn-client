#version 330
#extension GL_ARB_separate_shader_objects : require
// Shared vertex stage for the procedural Observatory scene shaders.
// UV3 = scene-space position, Color = first colour, UV1 and UV2 = two more
// colours as 12+12 bits each (integer attributes survive exactly),
// UV0 = time as whole seconds + fraction.
layout(std140) uniform DynamicTransforms { mat4 ModelViewMat; mat4 TextureMat; vec4 ColorModulator; vec3 ModelOffset; };
layout(std140) uniform Projection { mat4 ProjMat; };
layout(location=0) in vec3 Position;
layout(location=1) in vec4 Color;
layout(location=2) in vec2 UV0;
layout(location=3) in vec2 UV3;
layout(location=4) in ivec2 UV1;
layout(location=5) in ivec2 UV2;
layout(location=0) out vec2 scenePos;
layout(location=1) flat out vec3 colorB;
layout(location=2) flat out vec3 colorC;
layout(location=3) flat out float sceneTime;
layout(location=4) out vec4 vertexColor;
layout(location=5) flat out float sceneFlag;

vec3 unpackRgb(ivec2 packed) {
    int hi = packed.x & 4095;
    int lo = packed.y & 4095;
    return vec3(float(hi >> 4), float(((hi & 15) << 4) | (lo >> 8)), float(lo & 255)) / 255.0;
}

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    scenePos = UV3;
    colorB = unpackRgb(UV1);
    colorC = unpackRgb(UV2);
    // UV0.y = fraction + 2 * flag.
    sceneTime = UV0.x + fract(UV0.y);
    sceneFlag = floor(UV0.y * 0.5);
    vertexColor = Color;
}
