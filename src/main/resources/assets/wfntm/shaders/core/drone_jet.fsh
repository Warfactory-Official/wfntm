#version 150

// One quad per element. data: r = kind (0 plume, 1 nozzle glow), g = seed, b = thrust, a = strength.
// Plume: p.y -1 at the nozzle, 1 past the tail. Output is premultiplied, as in wick_fx.

in vec2 p;
in vec4 data;

uniform float GameTime;

out vec4 fragColor;

float hash(vec2 v) {
    return fract(sin(dot(v, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 v) {
    vec2 i = floor(v), f = fract(v);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + 1.0), f.x), f.y);
}

float fbm(vec2 v) {
    return 0.55 * noise(v) + 0.3 * noise(v * 2.1) + 0.15 * noise(v * 4.3);
}

void main() {
    // short wrap: the noise loses its detail at large coordinates
    float t = mod(GameTime * 1200.0, 60.0) + data.g * 37.0;
    float thrust = data.b;
    if (data.r > 0.5) {
        float r = length(p);
        float shimmer = 0.85 + 0.3 * noise(vec2(t * 22.0, data.g * 9.0));
        float core = smoothstep(0.42, 0.1, r);
        float halo = pow(max(0.0, 1.0 - r), 2.5) * shimmer;
        vec3 c = vec3(0.85, 0.93, 1.0) * core + mix(vec3(1.0, 0.42, 0.1), vec3(0.5, 0.65, 1.0), 0.35 + 0.35 * core) * halo * 0.7;
        fragColor = vec4(c, clamp(core * 0.9 + halo * 0.35, 0.0, 1.0)) * data.a;
    } else {
        float h = p.y * 0.5 + 0.5;
        // gas tears past: stretched along the flow, wider swings further out
        float n = fbm(vec2(p.x * 2.6 + data.g * 11.0, h * 2.4 - t * 8.0));
        float x = abs(p.x + (n - 0.5) * 0.75 * h);
        float reach = 0.8 + 0.4 * (fbm(vec2(data.g * 5.0, -t * 11.0)) - 0.5);
        float fall = clamp(1.0 - h / reach, 0.0, 1.0);
        float width = 0.42 * (1.0 + 0.35 * sin(3.14159 * min(1.0, h * 1.6))) * pow(fall, 0.55) + 0.001;
        float body = smoothstep(width, width * 0.25, x) * smoothstep(0.0, 0.03, h) * smoothstep(0.0, 0.25, fall);
        float inner = smoothstep(width * 0.62, 0.0, x) * smoothstep(0.62, 0.05, h);
        // shock diamonds stand still while the gas runs through them
        float beat = pow(0.5 + 0.5 * cos(h * 6.28318 * 6.5), 3.0);
        float diamond = beat * smoothstep(0.17, 0.0, abs(p.x) + 0.05 * (1.0 - beat)) * smoothstep(0.65, 0.1, h) * thrust;
        vec3 c = mix(vec3(0.38, 0.56, 1.0), vec3(1.0, 0.5, 0.12), smoothstep(0.02, 0.3, h));
        c = mix(c, vec3(0.95, 0.2, 0.05), smoothstep(0.4, 0.85, h));
        c = mix(c, vec3(0.9, 0.95, 1.0), inner);
        float heat = body * mix(0.7, 1.15, fall) * (0.8 + 0.5 * n);
        vec3 rgb = c * heat + vec3(1.0, 0.86, 0.62) * diamond * 0.8;
        // cover enough of the background that a bright sky does not wash the flame out
        fragColor = vec4(rgb, clamp(heat * 0.95 + diamond * 0.4, 0.0, 1.0)) * data.a;
    }
    // it writes depth (clouds are drawn after it): the faint fringe must not
    if (fragColor.a < 0.05) {
        discard;
    }
}
