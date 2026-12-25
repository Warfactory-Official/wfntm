#version 150

#moj_import <wfntm:room.glsl>

// The world seen through the air a beam tears: drawn in to its line and rippling along it, colours split.
// across: -1..1 over a strip, 0..1 out from the middle of a disc (along < 0); nothing moves at the edges
uniform sampler2D Scene;
uniform float Seconds;

in float along;
in float off;
in float reach;
in float strength;

out vec4 fragColor;

void main() {
    vec2 size = vec2(textureSize(Scene, 0));  // a scope's picture is not the window's size
    float across = off / reach;
    vec2 slope = vec2(dFdx(across), dFdy(across));
    vec2 toEdge = slope / max(dot(slope, slope), 1.0e-9);  // pixels from the line to the edge
    float fall = max(1.0 - across * across, 0.0);
    fall *= fall * fall;
    // gone before it meets the ground or a wall, which would cut it off in a line
    fall *= smoothstep(0.0, along < 0.0 ? 0.35 : 0.6, room());
    float ripple = along < 0.0 ? sin(across * 16.0 - Seconds * 34.0) * min(across * 4.0, 1.0)
            : sin(along * 4.0 - Seconds * 36.0 + 2.5 * sin(along * 1.3 + Seconds * 11.0));
    ripple *= 1.0 - smoothstep(0.15, 0.7, along < 0.0 ? fwidth(across) * 16.0 : fwidth(along) * 5.0);  // far off it would only be stripes
    vec2 shift = toEdge * fall * strength * (0.6 * across + 0.24 * ripple);
    float most = 0.10 * size.y;
    shift *= most / (most + length(shift));
    vec2 at = gl_FragCoord.xy;
    fragColor = vec4(texture(Scene, (at + shift * 1.3) / size).r, texture(Scene, (at + shift) / size).g,
            texture(Scene, (at + shift * 0.7) / size).b, smoothstep(0.0, 0.2, fall));  // lets one behind show at its edge
}
