#version 450

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

layout(set = 0, binding = 0) uniform sampler2D InSampler;
layout(set = 0, binding = 1, std140) uniform EffectParameters {
    vec4 effectParameter0;
};

void main() {
    vec4 color = texture(InSampler, texCoord);
    float saturation = clamp(effectParameter0.x, 0.0, 2.0);
    float luminance = dot(color.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 adjusted = mix(vec3(luminance), color.rgb, saturation);
    fragColor = vec4(adjusted, color.a);
}
