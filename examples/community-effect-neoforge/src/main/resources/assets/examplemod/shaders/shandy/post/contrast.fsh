#version 150

uniform sampler2D InSampler;
layout(std140) uniform EffectParameters {
    vec4 effectParameter0;
};

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec4 color = texture(InSampler, texCoord);
    float amount = clamp(effectParameter0.x, 0.0, 1.0);
    vec3 contrasted = (color.rgb - 0.5) * (1.0 + amount) + 0.5;
    fragColor = vec4(clamp(contrasted, 0.0, 1.0), color.a);
}
