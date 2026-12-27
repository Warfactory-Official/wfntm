#version 150

// One puff of a balefire mushroom cloud, coloured like the fireball (balefire.fsh): smoke lit from above, glowing creases.
// tint: r = heat, g = brightness, b = 0 smoke, 0.5 dust on the ground, 1 white mist. Premultiplied output.

in vec2 at;
flat in float seed;
in vec4 tint;

uniform float GameTime;

out vec4 fragColor;

uniform sampler2D Sampler0; // NtmBalefireClient.noise(): r = a layer of random values, g = the layer above it

float noise(vec3 v) {
    vec3 i = floor(v), f = v - i;
    f = f * f * (3.0 - 2.0 * f);
    vec2 layers = textureLod(Sampler0, (i.xy + vec2(37.0, 239.0) * i.z + f.xy + 0.5) / 256.0, 0.0).rg;
    return mix(layers.r, layers.g, f.z);
}

void main() {
    float inside = 1.0 - length(at);
    if (inside <= 0.0) {
        discard;
    }
    vec3 p = vec3(at * 0.9 + seed * vec2(3.7, 9.1), seed * 1.3 + GameTime * 240.0);
    float lump = 0.55 * abs(2.0 * noise(p) - 1.0) + 0.28 * abs(2.0 * noise(p.yzx * 2.1 + 5.0) - 1.0) + 0.17 * noise(p * 4.3 + 9.0);
    float a = tint.a * smoothstep(0.0, 0.75, inside) * smoothstep(0.05, 0.55, inside + 0.9 * (lump - 0.35));
    bool dust = tint.b > 0.25 && tint.b < 0.75, mist = tint.b >= 0.75;
    if (dust) {
        a *= 0.5 * smoothstep(-0.55, 0.0, at.y); // the ground is at -0.5
    } else if (mist) {
        a *= 0.5;
    }
    if (a < 0.004) {
        discard;
    }
    float lit = clamp(0.45 + 0.5 * at.y + 0.9 * (lump - 0.35), 0.0, 1.0);
    vec3 c = mix(vec3(0.015, 0.032, 0.016), vec3(0.090, 0.140, 0.082), lit) * (dust ? 2.2 : 1.0);
    // some puffs burn, others are already soot
    float share = fract(sin(seed * 12.9898) * 43758.5453);
    float heat = tint.r * (0.50 + 0.40 * share + 0.45 * (1.0 - smoothstep(0.05, 0.50, lump)));
    c = mix(c, vec3(0.03, 0.42, 0.06), smoothstep(0.04, 0.30, heat));
    c = mix(c, vec3(0.30, 1.15, 0.10), smoothstep(0.25, 0.65, heat));
    c = mix(c, vec3(1.15, 1.35, 0.75), smoothstep(0.75, 1.20, heat));
    if (mist) {
        c = vec3(0.80, 0.90, 0.88) * (0.8 + 0.3 * lit);
    }
    fragColor = vec4(c * tint.g * a, a);
}
