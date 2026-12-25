#version 150

// Energy beams, tracers, rocket motors and plasma. One look per draw (Look).
// texCoord0.x: along a beam in metres / tail 0 .. head 1 / sprite -1 .. 1.
// texCoord0.y: across, -1 .. 1, offset by 4 per 1/64 of age. Output premultiplied: colour beyond alpha adds light.

in vec2 texCoord0;
in vec4 vertexColor;

uniform float Seconds;
uniform int Look;

out vec4 fragColor;

float hash(vec2 v) {
    return fract(sin(dot(v, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 v) {
    vec2 i = floor(v), f = fract(v);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + 1.0), f.x), f.y);
}

// straight runs between kinks, not curves
float jag(float x, float seed) {
    return mix(hash(vec2(floor(x), seed)), hash(vec2(floor(x) + 1.0, seed)), fract(x)) - 0.5;
}

float fbm(vec2 v) {
    return 0.5 * noise(v) + 0.27 * noise(v * 2.1 + 7.0) + 0.15 * noise(v * 4.3 + 3.0) + 0.08 * noise(v * 8.7);
}

void main() {
    float step64 = floor((texCoord0.y + 2.0) / 4.0);
    float age = step64 / 64.0;
    vec2 p = vec2(texCoord0.x, texCoord0.y - 4.0 * step64);
    vec3 tint = vertexColor.rgb;
    float s = vertexColor.a;
    float t = Seconds;
    vec3 white = mix(tint, vec3(1.0), 0.85);
    vec3 c = vec3(0.0);
    float a = 0.0;

    if (Look == 0) {
        // tracer: hot head, dying tail, soft edges
        float edge = 1.0 - p.y * p.y;
        float along = p.x * p.x;
        a = edge * along * s;
        c = mix(tint, white, along * edge * edge) * a * 1.25;
    } else if (Look == 1) {
        // laser: white-hot thread that dies first, coloured sheath that lingers, light crawling along it
        float d = abs(p.y);
        float life = 1.0 - age;
        float core = smoothstep(0.17 * life + 0.03, 0.0, d) * smoothstep(0.65, 0.1, age);
        float sheath = exp(-d * d * 22.0) * life;
        float halo = exp(-d * d * 5.0) * 0.35 * life * life * smoothstep(1.0, 0.7, d);
        float flow = 0.8 + 0.35 * noise(vec2(p.x * 3.0 - t * 40.0, 1.0));
        s *= smoothstep(0.0, 0.1, p.x);
        c = (tint * (sheath * flow + halo) + white * core * 1.4) * s;
        a = clamp(core + sheath * 0.6, 0.0, 1.0) * s;
    } else if (Look == 2) {
        // lightning: strands re-thrown many times a second, pinned at the muzzle
        float frame = floor(t * 24.0);
        float life = 1.0 - age;
        float pin = 1.0 - exp(-p.x * 0.2); // seen from behind, a bend by the muzzle would cross the screen
        for (int i = 0; i < 4; i++) {
            float n = float(i);
            vec2 q = vec2(p.x * (1.5 + 0.6 * n) + n * 19.0, frame * 7.3 + n * 5.0);
            float y = jag(q.x * 0.5, q.y) * 1.0 + jag(q.x * 1.7, q.y + 1.0) * 0.5 + jag(q.x * 5.0, q.y + 2.0) * 0.2;
            float d = abs(p.y - y * pin * (i == 0 ? 0.55 : 1.0));
            float w = i == 0 ? 1.0 : 0.45 * smoothstep(0.3, 0.55, noise(vec2(p.x * 0.4 + n * 31.0, frame)));
            c += (white * smoothstep(0.04, 0.0, d) * 1.5 + tint * (exp(-d * 16.0) * 0.55 + exp(-d * 5.0) * 0.10)) * w;
        }
        c *= smoothstep(1.0, 0.45, abs(p.y)) * smoothstep(0.0, 0.1, p.x) * life * s;
        a = clamp(max(c.r, max(c.g, c.b)), 0.0, 1.0) * 0.7;
    } else if (Look == 3) {
        // flash: hot centre, halo, six uneven rays
        float r = length(p);
        float ang = atan(p.y, p.x);
        float fade = (1.0 - age) * (1.0 - age);
        float ray = pow(abs(cos(ang * 3.0 + s * 5.0)), 24.0) * exp(-r * 4.5) * 0.7;
        float core = exp(-r * r * 40.0);
        float halo = exp(-r * r * 5.0) * 0.4;
        float rim = smoothstep(1.0, 0.7, r);
        c = (white * core * 1.6 + tint * (halo + ray)) * fade * rim * s;
        a = core * fade * s;
    } else if (Look == 4) {
        // burn on a surface: molten centre cooling through its colour into char
        float n = fbm(p * 3.5 + tint.rg * 9.0);
        float r = length(p) + (n - 0.5) * 0.55;
        float heat = smoothstep(0.75, 0.0, r) * pow(1.0 - age, 2.2);
        float charred = smoothstep(0.95, 0.35, r) * (1.0 - smoothstep(0.75, 1.0, age));
        c = (tint * heat * 1.7 + white * smoothstep(0.55, 1.0, heat) * 1.2) * s;
        a = charred * 0.8 * s;
    } else if (Look == 5) {
        // rocket motor: x 0 at the nozzle .. 1 at the tail; shock diamonds, torn end
        float n = fbm(vec2(p.x * 5.0 - t * 22.0, p.y * 1.8 + tint.g * 7.0));
        float w = mix(0.55, 0.95, p.x) * (1.0 - smoothstep(0.35, 1.0, p.x + (n - 0.5) * 0.7));
        float body = smoothstep(w + 0.02, w * 0.25, abs(p.y)) * step(0.001, w);
        float dia = smoothstep(0.5, 1.0, abs(cos(p.x * 21.0))) * smoothstep(0.55, 0.0, p.x);
        float core = smoothstep(0.42 * w, 0.0, abs(p.y)) * smoothstep(0.7, 0.0, p.x);
        c = (mix(vec3(1.0, 0.33, 0.06), tint, 1.0 - p.x) * body + white * core * (0.6 + 0.9 * dia)) * s;
        a = body * 0.75 * s;
    } else if (Look == 6) {
        // smoke, lit by its source while young
        float n = fbm(p * 2.0 + vec2(tint.r * 37.0, -t * 0.35 + s * 11.0));
        float body = smoothstep(1.0, 0.15, length(p) + (n - 0.45) * 0.9) * smoothstep(0.2, 0.7, n + 0.2);
        a = body * s * smoothstep(1.0, 0.3, age) * smoothstep(0.0, 0.06, age);
        c = (mix(vec3(0.42, 0.40, 0.38), vec3(0.72), age) * (0.75 + 0.5 * n)
                + tint * 0.9 * smoothstep(0.18, 0.0, age)) * a;
    } else if (Look == 7) {
        // plasma ball: a lit sphere wrapped in two boiling shells, eaten away from the thin parts as it cools
        float r = length(p);
        float grow = 1.0;
        if (r < 1.0) {
            float z = sqrt(1.0 - r * r);
            vec3 q = vec3(p, z);
            float spin = t * 0.9;
            vec2 u1 = vec2(atan(q.x, q.z) * 1.4 + spin, q.y * 2.6 - t * 0.7);
            vec2 u2 = vec2(q.x, q.y) * (2.4 + z) - vec2(spin * 1.3, t * 0.9);
            float warp = fbm(u2 * 0.9);
            float n = fbm(u1 + warp * 1.6) * 0.55 + fbm(u2 * 1.7 + warp) * 0.45;
            float veins = pow(1.0 - abs(n - 0.5) * 2.0, 9.0);
            float rim = pow(1.0 - z, 1.6);
            float eaten = smoothstep(age * 1.15 - 0.35, age * 1.15 - 0.1, n);
            float hot = pow(1.0 - age, 2.5);
            float edge = smoothstep(1.0, 0.93, r + (n - 0.5) * 0.12);
            c = tint * (0.28 + 0.9 * n + 0.9 * rim) + white * (veins * 0.85 + hot * z * 1.7);
            c *= eaten * edge * s * smoothstep(1.0, 0.6, age);
            a = clamp(0.30 + 0.35 * n + 0.4 * rim + hot * 0.5, 0.0, 0.92) * eaten * edge * s * smoothstep(1.0, 0.6, age);
        }
    } else if (Look == 8) {
        // droplets thrown from the centre, falling
        for (int i = 0; i < 14; i++) {
            float n = float(i);
            float ang = 6.2831853 * hash(vec2(n, tint.r + 1.0));
            float speed = 0.45 + 0.55 * hash(vec2(n, 2.0));
            vec2 at = vec2(cos(ang), sin(ang)) * speed * (1.0 - pow(1.0 - age, 2.0)) - vec2(0.0, 0.55 * age * age);
            vec2 d = p - at;
            float size = 0.035 * (1.0 - age) + 0.004;
            float g = exp(-dot(d, d) / (size * size));
            c += tint * exp(-dot(d, d) / (size * size * 6.0)) * 0.5 + white * g * 1.3;
            a += g;
        }
        c *= s * (1.0 - age);
        a = clamp(a, 0.0, 1.0) * s * (1.0 - age);
    } else if (Look == 10) {
        // tau: a hot thread that thrashes about, two torn strands lashing round it, arcs snapping off
        float life = 1.0 - age;
        float frame = floor(t * 30.0);
        float open = mix(0.22, 1.0, 1.0 - exp(-p.x * 0.8)); // narrow out of the barrel, no glare in the shooter's face
        float raw = p.y / open;
        float loose = 0.3 + 0.9 * age; // it loses its grip as it dies
        float y = raw - (jag(p.x * 0.9, frame * 7.3) * 0.34 + jag(p.x * 3.3, frame * 7.3 + 1.0) * 0.16) * loose;
        float d = abs(y);
        float fine = smoothstep(0.30, 0.06, fwidth(p.x)); // far off a turn is less than a pixel: melt into the sheath
        float flare = 0.65 + 0.75 * hash(vec2(frame, 3.0));
        float gas = fbm(vec2(p.x * 2.6 - t * 20.0, raw * 2.0 + age * 3.0));
        float swell = 0.55 + 0.9 * noise(vec2(p.x * 1.1 - t * 24.0, 9.0)); // surges racing down the beam
        float core = smoothstep((0.10 * life + 0.015) * swell, 0.0, d) * smoothstep(0.85, 0.15, age);
        float sheath = exp(-d * d * mix(44.0, 13.0, age) / swell) * mix(1.0, smoothstep(0.3, 0.7, gas) * 1.7, 0.5 + 0.5 * age);
        float halo = exp(-raw * raw * 4.5) * 0.26 * life;
        c = tint * (sheath * life * 1.15 + halo) * flare + white * core * (0.9 + flare * 0.7);
        a = core + sheath * life * 0.45;
        for (int i = 0; i < 2; i++) {
            float n = float(i);
            float turn = p.x * 4.6 - t * 38.0 + 3.14159265 * n + jag(p.x * 1.6 + n * 23.0, frame + n) * 1.6;
            float reach = (0.22 + 0.45 * age) * (0.5 + noise(vec2(p.x * 1.3 - t * 11.0, n * 7.0)));
            float e = abs(y - sin(turn) * reach - jag(p.x * 6.0 + n * 11.0, frame * 3.1 + n) * 0.16);
            float whole = smoothstep(0.22, 0.42, noise(vec2(p.x * 1.7 + n * 17.0, t * 13.0)) + 0.3 * life); // torn gaps
            float strand = (smoothstep(0.035, 0.0, e) * 1.3 + exp(-e * 20.0) * 0.5) * (0.65 + 0.35 * cos(turn)) * whole
                    * fine * life * flare;
            c += mix(tint, white, smoothstep(0.045, 0.0, e) * life) * strand;
            a += strand * 0.4;
        }
        for (int i = 0; i < 3; i++) {
            // an arc leaves the thread, bows out and dies or falls back, somewhere else every frame
            float n = float(i);
            float cell = p.x * 0.55 + hash(vec2(frame, n)) * 7.0;
            float along = fract(cell);
            float pick = hash(vec2(floor(cell) + n * 13.0, frame + 5.0));
            float bow = sin(along * 3.14159265) * (pick - 0.5) * 1.7;
            float e = abs(y - bow - jag(p.x * 5.0 + n * 9.0, frame * 1.7 + n) * 0.22 * sin(along * 3.14159265));
            float arc = (smoothstep(0.022, 0.0, e) * 1.6 + exp(-e * 26.0) * 0.4) * step(0.45, abs(pick - 0.5) * 2.0)
                    * fine * smoothstep(0.95, 0.4, age);
            c += mix(tint, white, 0.6) * arc;
            a += arc * 0.4;
        }
        float mask = smoothstep(1.0, 0.75, abs(raw)) * smoothstep(0.0, 0.1, p.x) * s;
        c *= mask;
        a = clamp(a, 0.0, 1.0) * mask;
    } else {
        // shock ring hugging the ground
        float r = length(p);
        float front = 0.25 + 0.7 * (1.0 - pow(1.0 - age, 3.0));
        float n = fbm(p * 6.0 - normalize(p + 1e-4) * t * 1.5);
        float ring = exp(-pow((r - front + (n - 0.5) * 0.12) * 9.0, 2.0));
        float mist = smoothstep(front, 0.0, r) * n * 0.45;
        c = tint * (ring * 1.2 + mist) * (1.0 - age) * (1.0 - age) * s;
        a = ring * 0.3 * (1.0 - age) * s;
    }
    if (max(a, max(c.r, max(c.g, c.b))) < 0.004) {
        discard;
    }
    fragColor = vec4(c, a);
}
