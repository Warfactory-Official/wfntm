#version 150

// Added onto the drawn gun. Look: 0 hot coil, 1 electric arcs, 2 breech rings, 3 muzzle burst, 4 soft halo, 5 light shaft
uniform float Seconds;
uniform int Look;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.3 + 7.1) * 0.3 + noise(p * 5.1 + 3.7) * 0.15;
}

// jagged bolts running along x, each jumping to a new path some 18 times a second
float arcs(vec2 uv, float bend) {
    float sum = 0.0;
    for (int i = 0; i < 3; i++) {
        float n = float(i), jump = floor(Seconds * (14.0 + 4.0 * n) + n * 0.37);
        float path = 0.5 + (fbm(vec2(uv.x * bend + n * 9.0, jump * 3.17 + n)) - 0.5) * 1.5;
        float lit = step(0.35, hash(vec2(jump, n * 5.3 + 1.0)));
        float d = abs(uv.y - path) / max(fwidth(uv.y), 0.004);
        sum += lit * (exp(-d * d * 0.5) + 0.35 * exp(-d * 0.35));
    }
    return sum;
}

void main() {
    vec2 uv = texCoord0, c = uv * 2.0 - 1.0;
    float r = length(c), glow;
    if (Look == 0) {
        float flicker = 0.75 + 0.25 * noise(vec2(uv.x * 9.0, Seconds * 40.0));
        glow = (0.55 + 0.45 * smoothstep(1.0, 0.0, abs(c.y))) * flicker + arcs(vec2(uv.x * 4.0, uv.y), 5.0) * 0.8;
    } else if (Look == 1) {
        glow = arcs(uv, 7.0) * smoothstep(1.0, 0.85, abs(c.x));
    } else if (Look == 2) {
        float ring = 0.5 + 0.5 * cos((r * 3.0 + Seconds * 1.6) * 6.2832);
        glow = smoothstep(0.45, 1.0, ring) * smoothstep(1.05, 0.6, r) + 0.5 * exp(-r * r * 9.0);
    } else if (Look == 3) {
        float a = atan(c.y, c.x), spikes = pow(noise(vec2(a * 4.0 + 20.0, floor(Seconds * 60.0))), 3.0);
        glow = exp(-r * r * 14.0) * 2.0 + spikes * smoothstep(1.0, 0.0, r) * 1.6;
    } else if (Look == 4) {
        glow = pow(max(1.0 - r, 0.0), 2.0);
    } else {
        glow = (1.0 - uv.y) * (1.0 - uv.y) * (0.65 + 0.35 * noise(vec2(uv.x * 12.0, uv.y * 3.0 - Seconds * 2.0)));
    }
    glow *= vertexColor.a;
    if (glow < 0.004) {
        discard;
    }
    // the hottest parts burn out to white
    fragColor = vec4(mix(vertexColor.rgb, vec3(1.0), clamp(glow - 0.75, 0.0, 0.85)), min(glow, 1.0));
}
