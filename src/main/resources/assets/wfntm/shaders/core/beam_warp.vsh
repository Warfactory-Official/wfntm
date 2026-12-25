#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out float along;
out float off;    // from the middle line, and how far the edge is there:
out float reach;  // dividing per pixel hides the seams of a strip that widens
out float strength;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    along = UV0.x;
    off = UV0.y;
    reach = UV0.x < 0.0 ? 1.0 : abs(UV0.y);
    strength = Color.a;
}
