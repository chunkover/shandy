#version 450

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

layout(set = 0, binding = 0) uniform sampler2D InSampler;
layout(set = 0, binding = 1, std140) uniform EffectParameters {
    vec4 effectParameter0;
};

void main() {
    vec4 color = texture(InSampler, texCoord);
    float amount = clamp(effectParameter0.x, 0.0, 1.0);
    vec3 contrasted = (color.rgb - vec3(0.5)) * (1.0 + amount) + vec3(0.5);
    fragColor = vec4(clamp(contrasted, 0.0, 1.0), color.a);
}
