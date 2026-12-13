#version 450

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    gl_Position = vec4(texCoord * 2.0 - 1.0, 0.0, 1.0);
}
