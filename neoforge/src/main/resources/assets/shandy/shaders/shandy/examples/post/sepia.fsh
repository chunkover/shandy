#version 450

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;
layout(set = 0, binding = 0) uniform sampler2D InSampler;

void main() {
    vec4 color = texture(InSampler, texCoord);
    vec3 tone = vec3(
        dot(color.rgb, vec3(0.393, 0.769, 0.189)),
        dot(color.rgb, vec3(0.349, 0.686, 0.168)),
        dot(color.rgb, vec3(0.272, 0.534, 0.131))
    );
    fragColor = vec4(clamp(tone, 0.0, 1.0), color.a);
}
