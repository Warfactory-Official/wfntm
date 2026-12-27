#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec3 at;
out vec3 dir;
flat out vec3 centre;
flat out float radius;
flat out vec4 data;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // uv = longitude 0..1 + 2 * (radius in 1/16 blocks), latitude 0..1
    float size = floor(UV0.x * 0.5);
    float lon = (UV0.x - 2.0 * size) * 6.2831853, lat = UV0.y * 3.1415927;
    dir = vec3(sin(lat) * cos(lon), cos(lat), sin(lat) * sin(lon));
    radius = size / 16.0;
    at = Position; // relative to the camera, axes the world's
    // the ball's mesh is coarse, so it is drawn a little larger to contain the sphere
    bool ball = Color.r < 0.4951;
    centre = Position - dir * radius * (ball ? 1.03 : 1.0);
    data = Color;
    // from inside the ball only its far side is left, mostly behind ground: draw it in front, the smoke is all around
    if (ball && dot(centre, centre) < radius * radius * 1.07) {
        gl_Position.z = -0.9999 * gl_Position.w;
    }
}
