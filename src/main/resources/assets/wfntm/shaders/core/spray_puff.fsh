#version 150

#moj_import <wfntm:spray.glsl>

// Mist and dust (seed even), thinning out where they meet something, or a pinch of sand (seed odd):
// paint.a how many grains, seed / 200 how many of their widths across, so a wide pinch has no bigger grains
in vec2 at;
flat in float seed;
in vec4 paint;
in vec3 lit;

out vec4 fragColor;

void main() {
    float d = dot(at, at);
    if (d >= 1.0) {
        discard;
    }
    float room = behind();
    if (room < 0.0) {
        discard;
    }
    if (mod(seed, 2.0) > 0.5) {
        vec2 g = at * (2.0 + 2.2 * floor(seed / 200.0)) + 0.6 * vec2(noise(at * 2.0 + seed), noise(at * 2.0 - seed));
        vec2 cell = floor(g) + seed * 3.17;
        vec2 off = fract(g) - 0.5 - 0.5 * (vec2(hash(cell), hash(cell + 7.7)) - 0.5);
        float wide = 0.10 + 0.16 * hash(cell + 3.3), soft = max(fwidth(g.x), fwidth(g.y));
        float there = step(hash(cell + 1.1), paint.a * (1.0 - d));
        float dot_ = there * (1.0 - smoothstep(wide - 0.5 * soft, wide + 0.5 * soft, length(off)));
        // too small to tell apart: what they cover on the whole
        float grains = mix(dot_, 0.26 * paint.a * (1.0 - d), smoothstep(0.5, 1.4, soft));
        fragColor = vec4(paint.rgb * lit * (0.62 + 0.62 * hash(cell + 5.5)), grains);
        return;
    }
    float swirl = 0.6 * noise(at * 1.7 + seed * 1.37) + 0.3 * noise(at * 3.9 + seed * 2.11) + 0.1 * noise(at * 9.0 + seed * 0.71);
    float body = (1.0 - d) * smoothstep(0.42, 0.85, swirl + 0.22 * (1.0 - d));
    fragColor = vec4(paint.rgb * lit * (0.82 + 0.3 * swirl), paint.a * body * smoothstep(0.0, 0.35, room));
}
