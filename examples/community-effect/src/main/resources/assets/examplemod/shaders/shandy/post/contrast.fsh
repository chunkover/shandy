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

    // Diagnostic mode: at amount 1.0, reduce every channel to pure black or
    // white. This intentionally exaggerated posterization makes it obvious
    // whether the fullscreen pass reaches the final image.
    vec3 posterized = step(vec3(0.5), color.rgb);
    vec3 result = mix(color.rgb, posterized, amount);
    fragColor = vec4(result, color.a);
}
