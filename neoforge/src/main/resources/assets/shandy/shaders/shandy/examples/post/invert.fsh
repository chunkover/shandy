#version 450

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;
uniform sampler2D InSampler;

void main() {
    vec4 color = texture(InSampler, texCoord);
    fragColor = vec4(vec3(1.0) - color.rgb, color.a);
}
