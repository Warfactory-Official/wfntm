#version 150

// Spheres, premultiplied output. data: r = seed 0..0.49, + 0.5 for the shock front (else the plasma ball),
// gb = age 0..1 in 16 bits, a = strength.
// The ball is marched through as a volume. It rolls over itself like a vortex ring (up the middle, down the outside),
// goes white, neon, then black smoke with glowing creases as it cools, and thins out in holes while still growing.

in vec3 at;
in vec3 dir;
flat in vec3 centre;
flat in float radius;
flat in vec4 data;

uniform float GameTime;

out vec4 fragColor;

uniform sampler2D Sampler0; // NtmBalefireClient.noise(): r = a layer of random values, g = the layer above it

float noise(vec3 v) {
    vec3 i = floor(v), f = v - i;
    f = f * f * (3.0 - 2.0 * f);
    vec2 layers = textureLod(Sampler0, (i.xy + vec2(37.0, 239.0) * i.z + f.xy + 0.5) / 256.0, 0.0).rg;
    return mix(layers.r, layers.g, f.z);
}

float fbm(vec3 v) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * noise(v);
        v = v.yzx * 2.03 + 11.7;
        a *= 0.5;
    }
    return s;
}

// round lumps with sharp creases between them (0 in a crease)
float billow(vec3 v) {
    float s = 0.0, a = 0.55;
    for (int i = 0; i < 4; i++) {
        s += a * abs(2.0 * noise(v) - 1.0);
        v = v.yzx * 2.07 + 11.7;
        a *= 0.5;
    }
    return s;
}

// where the gas now at p was, the ring having turned by `turn` since
vec3 before(vec3 p, float turn) {
    float rho = length(p.xz);
    vec2 q = vec2(rho - 0.52, p.y - 0.05);
    float w = turn * exp(-dot(q, q) * 4.0) * smoothstep(0.0, 0.3, rho);
    float c = cos(w), s = sin(w);
    q = vec2(c * q.x - s * q.y, s * q.x + c * q.y);
    float axis = exp(-rho * rho * 9.0);
    return vec3(p.xz * max(q.x + 0.52, 0.0) / max(rho, 0.001), mix(q.y + 0.05, p.y - 0.35 * turn, axis)).xzy;
}

void main() {
    vec3 ray = normalize(at);
    float age = (floor(data.g * 255.0 + 0.5) * 256.0 + floor(data.b * 255.0 + 0.5)) / 65535.0;
    bool front = data.r > 0.4951;
    vec3 seed = vec3(40.0, 17.0, 29.0) * (front ? data.r - 0.5 : data.r);
    if (front) {
        float t = GameTime * 1200.0;
        vec3 d = normalize(dir);
        float rim = 1.0 - abs(dot(ray, d));
        // torn, not a bubble: streaks racing outward, thickest along the ground
        float torn = fbm(vec3(d.x * 7.0, d.y * 7.0 - t * 1.5, d.z * 7.0) + seed);
        float dust = fbm(vec3(d.x * 24.0, d.y * 9.0 - t * 3.0, d.z * 24.0) - seed);
        float low = exp(-abs(d.y) * (5.0 + 9.0 * age));
        float wall = low * smoothstep(0.30, 0.70, dust + 0.25 * low);
        float glare = pow(rim, 2.2) * smoothstep(0.30, 0.60, torn) * (0.06 + 0.94 * low);
        float a = data.a;
        vec3 c = mix(vec3(0.30, 0.95, 0.22), vec3(0.92, 1.0, 0.80), smoothstep(0.45, 0.75, dust));
        fragColor = vec4(c * (wall + glare) * a, (wall * 0.75 + glare * 0.2) * a);
    } else {
        // the near side carries the picture; from inside the ball only the far side is there
        if (gl_FrontFacing && dot(centre, centre) >= radius * radius * 1.07) {
            discard;
        }
        vec3 o = -centre / radius;
        float along = dot(o, ray), h = along * along - dot(o, o) + 1.0;
        if (h <= 0.0) {
            discard;
        }
        h = sqrt(h);
        float near = max(-along - h, 0.0), far = -along + h;
        const int STEPS = 28;
        float len = (far - near) / float(STEPS);
        float s = near + len * fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
        // the roll slows with the drag; two half-offset copies fade into each other, so neither winds up into streaks
        float turned = 3.0 * (1.0 - exp(-3.0 * age)) + 0.7 * age;
        float turnA = fract(turned), turnB = fract(turned + 0.5);
        float shareA = 1.0 - abs(2.0 * turnA - 1.0);
        vec3 seedA = seed + 7.3 * floor(turned), seedB = seed + 7.3 * floor(turned + 0.5) + 3.1;
        float temp = 1.7 * exp(-4.2 * age), cool = 1.0 - age;
        float ringed = 0.75 * smoothstep(0.12, 0.6, age);
        float wear = mix(-0.30, 0.62, smoothstep(0.35, 1.0, age)), thick = mix(12.0, 1.6, smoothstep(0.30, 1.0, age));
        vec3 light = vec3(0.0);
        float through = 1.0;
        for (int i = 0; i < STEPS && through > 0.02; i++, s += len) {
            vec3 p = o + ray * s;
            // flat underneath, a dome that opens into a rolling ring
            float dome = 0.60 - length(vec3(p.x, p.y < 0.0 ? p.y * 1.6 : p.y, p.z));
            float ring = 0.36 - length(vec2(length(p.xz) - 0.40, p.y - 0.10));
            float body = mix(dome, ring, ringed);
            if (body < -0.32) {
                continue;
            }
            vec3 a = before(p, (turnA - 0.5) * 1.5), b = before(p, (turnB - 0.5) * 1.5);
            float lump = mix(billow(b * 2.3 + seedB), billow(a * 2.3 + seedA), shareA);
            float edge = body + 0.75 * (lump - 0.30);
            float dense = smoothstep(0.0, 0.12, edge);
            if (dense <= 0.0) {
                continue;
            }
            float patch_ = mix(noise(b * 3.1 - seedB), noise(a * 3.1 - seedA), shareA);
            dense *= smoothstep(wear, wear + 0.30, 0.6 * patch_ + 0.4 * lump);
            float crease = 1.0 - smoothstep(0.12, 0.40, lump);
            float heat = clamp(temp * (0.18 + 1.0 * clamp(edge, 0.0, 0.5) + 0.75 * crease) + 0.85 * crease * cool + 0.9 * clamp(edge, 0.0, 0.4) * cool - 0.10, 0.0, 1.0);
            // smoke lit from above, deep green, neon, then white
            vec3 smoke = mix(vec3(0.012, 0.030, 0.014), vec3(0.075, 0.125, 0.070), clamp(0.45 + 0.7 * p.y + 0.9 * (lump - 0.35), 0.0, 1.0));
            vec3 c = mix(smoke, vec3(0.03, 0.42, 0.06), smoothstep(0.04, 0.24, heat));
            c = mix(c, vec3(0.30, 1.25, 0.10), smoothstep(0.20, 0.55, heat));
            c = mix(c, vec3(1.35, 1.45, 0.95), smoothstep(0.62, 1.0, heat));
            float stop = 1.0 - exp(-dense * len * thick);
            light += through * stop * c;
            through *= 1.0 - stop;
        }
        // the air around it glows while it is hot
        float past = length(o + ray * max(-along, 0.0));
        light += through * vec3(0.16, 0.85, 0.10) * exp(-4.5 * age) * smoothstep(1.0, 0.45, past) * 0.8;
        fragColor = vec4(light, 1.0 - through) * (1.0 - smoothstep(0.88, 1.0, age));
    }
    if (fragColor.a < 0.004 && max(fragColor.r, fragColor.g) < 0.004) {
        discard;
    }
}
