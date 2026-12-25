#version 150

// The beam's light in the air; it thins out towards the ground and walls it runs into instead of ending in a line
#moj_import <wfntm:room.glsl>

in vec4 glow;

out vec4 fragColor;

void main() {
    fragColor = vec4(glow.rgb, glow.a * smoothstep(0.0, 0.3, room()));
}
