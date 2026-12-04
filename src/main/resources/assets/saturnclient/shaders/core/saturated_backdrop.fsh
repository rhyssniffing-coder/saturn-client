#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D Sampler0;
layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;
layout(location = 0) out vec4 fragColor;
void main() {
    vec3 color = texture(Sampler0, texCoord0).rgb;
    float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
    vec3 boosted = mix(vec3(luma), color, 1.55);
    fragColor = vec4(clamp(boosted * 1.04, 0.0, 1.0), vertexColor.a);
}
