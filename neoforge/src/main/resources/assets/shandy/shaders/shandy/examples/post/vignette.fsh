#version 450

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

layout(set = 0, binding = 0) uniform sampler2D InSampler;
layout(set = 0, binding = 1, std140) uniform EffectParameters {
    vec4 effectParameter0;
};

void main() {
    vec4 color = texture(InSampler, texCoord);
    float strength = clamp(effectParameter0.x, 0.0, 1.0);
    vec2 centered = texCoord * 2.0 - 1.0;
    float edge = smoothstep(0.25, 1.15, length(centered));
    float factor = 1.0 - edge * strength;
    fragColor = vec4(color.rgb * factor, color.a);
}
