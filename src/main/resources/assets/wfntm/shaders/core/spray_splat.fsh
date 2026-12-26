#version 150

#moj_import <wfntm:spray.glsl>

// One bit of foam added to the frame's thickness, so neighbours run together into one body (spray_surface.fsh draws it).
// Thickness is in pixels: its slope is then the surface's own slope at any distance.
// paint.a: how much
in vec2 at;
flat in float seed;
in vec4 paint;
in vec3 lit;

out vec4 fragColor;  // thickness, light x thickness

void main() {
    float d = dot(at, at);
    if (d >= 1.0) {
        discard;
    }
    float room = behind();
    if (room < 0.0) {
        discard;
    }
    float pixels = 1.0 / max(length(vec2(dFdx(at.y), dFdy(at.y))), 1.0e-4);
    float lumps = noise(at * 2.3 + seed * 7.1) * 0.6 + noise(at * 6.0 + seed * 3.7) * 0.4;
    float body = max(0.0, 1.0 - d - 0.9 * lumps * lumps * (0.4 + d)) * (0.5 + 0.9 * lumps) * smoothstep(0.0, 0.05, room);
    float thick = min(pixels, 160.0) * body * paint.a;
    float light = dot(lit, vec3(0.3, 0.59, 0.11));
    fragColor = vec4(thick, thick * light, 0.0, 0.0);
}
