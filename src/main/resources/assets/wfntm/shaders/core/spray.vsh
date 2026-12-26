#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in ivec2 UV2;

uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 at;          // -1..1 over the quad
flat out float seed;  // whole number, rides in UV0.x
out vec4 paint;
out vec3 lit;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    seed = floor((UV0.x + 2.0) / 4.0);
    at = vec2(UV0.x - seed * 4.0, UV0.y);
    paint = Color;
    lit = texelFetch(Sampler2, UV2 / 16, 0).rgb;
}
