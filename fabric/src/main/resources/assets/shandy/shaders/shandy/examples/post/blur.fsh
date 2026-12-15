#version 450

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

layout(set = 0, binding = 0) uniform sampler2D InSampler;
layout(set = 0, binding = 1, std140) uniform EffectParameters {
    vec4 effectParameter0; // x: radius in pixels
    vec4 effectParameter1; // x: 0 = horizontal, 1 = vertical
};

void main() {
    float radius = clamp(effectParameter0.x, 0.0, 16.0);
    vec2 axis = effectParameter1.x < 0.5 ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
    vec2 texel = 1.0 / vec2(textureSize(InSampler, 0));
    vec2 stepVector = axis * texel * (radius / 4.0);

    vec4 color = texture(InSampler, texCoord) * 0.2270270270;
    color += texture(InSampler, texCoord + stepVector) * 0.1945945946;
    color += texture(InSampler, texCoord - stepVector) * 0.1945945946;
    color += texture(InSampler, texCoord + stepVector * 2.0) * 0.1216216216;
    color += texture(InSampler, texCoord - stepVector * 2.0) * 0.1216216216;
    color += texture(InSampler, texCoord + stepVector * 3.0) * 0.0540540541;
    color += texture(InSampler, texCoord - stepVector * 3.0) * 0.0540540541;
    color += texture(InSampler, texCoord + stepVector * 4.0) * 0.0162162162;
    color += texture(InSampler, texCoord - stepVector * 4.0) * 0.0162162162;

    fragColor = color;
}
