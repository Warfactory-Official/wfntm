#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 at;
flat out float seed;
out vec4 tint;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // uv = corner 0..1, x + 2 * the puff's number
    seed = floor(UV0.x * 0.5);
    at = vec2(UV0.x - 2.0 * seed, UV0.y) * 2.0 - 1.0;
    tint = Color;
}
