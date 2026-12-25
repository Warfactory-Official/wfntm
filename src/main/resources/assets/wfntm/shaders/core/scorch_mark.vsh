#version 150

in vec3 Position;
in vec2 UV0;  // x: radius (under 16) + 16 * percent burnt, y: heat
in vec4 Color;  // which corner of the ball's box; a: cracks

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

flat out vec4 ball;
flat out vec3 amount;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    float burnt = floor(UV0.x / 16.0), radius = UV0.x - 16.0 * burnt;
    ball = vec4(Position - (Color.rgb * 2.0 - 1.0) * radius, radius);
    amount = vec3(burnt / 100.0, UV0.y, Color.a);
}
