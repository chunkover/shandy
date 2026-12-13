#version 450

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

uniform sampler2D InSampler;

void main() {
    fragColor = texture(InSampler, texCoord);
}
