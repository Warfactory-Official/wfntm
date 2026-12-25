#version 150

// Look: 0 folly millimeter scanner, 1 egon scope screen, 2 egon lamp, 3 ZOMG cannon's side screen
uniform float Seconds;
uniform int Look;
uniform sampler2D Scene;       // the world behind the glass
uniform sampler2D SceneDepth;
uniform sampler2D Clear;       // that world without smoke and other see-through things
uniform sampler2D Targets;     // enemies in range, walls or not: r how bright
uniform sampler2D TargetsDepth;
uniform sampler2D Canister;    // side screen: the canister from the side
uniform float Since;           // s since the last pulse, < 0 none
uniform vec2 Pulse;            // its speed m/s, s between two
uniform float Aim;             // 0 bare glass .. 1 sight up; side screen: what is left in the canisters
uniform vec2 Pixels;
uniform vec2 Depth;            // projection z terms
uniform float Power;  // egon beam, 0..1; side screen: also 1 at a shot, dying away; scanner: 1 => sight up, 2 => with the world in the glass
uniform vec2 Centre;  // bore line on the glass, -1..1; side screen: 0 charged shot .. 1 beam, trigger's charge
uniform vec2 Span;    // tangent of the glass's half angle

in vec2 texCoord0;

out vec4 fragColor;

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

// 1 inside |d| < half, softened over one pixel
float line(float d, float half_) {
    float w = max(fwidth(d), 1e-5);
    return 1.0 - smoothstep(half_ - w * 0.5, half_ + w, abs(d));
}

float metres(float d) {
    return Depth.y / (d * 2.0 - 1.0 + Depth.x);
}

float depthAt(vec2 at) {
    return texture(SceneDepth, at).r;
}

// depth is linear in screen space across a plane: what bends or breaks is an edge
float edge(sampler2D map, vec2 at) {
    vec2 x = vec2(1.0 / Pixels.x, 0.0), y = vec2(0.0, 1.0 / Pixels.y);
    at = (floor(at * Pixels) + 0.5) / Pixels;  // even steps, or a plane bends too
    float d = texture(map, at).r;
    float bend = max(abs(texture(map, at + x).r + texture(map, at - x).r - 2.0 * d), abs(texture(map, at + y).r + texture(map, at - y).r - 2.0 * d));
    return smoothstep(0.004, 0.03, bend / max(1.0 - d, 1e-6));
}

// 3x5 digits, one bit a cell from the top left
float digit(int n, vec2 cell) {
    if (cell.x < 0.0 || cell.y < 0.0 || cell.x >= 3.0 || cell.y >= 5.0) {
        return 0.0;
    }
    int rows[10] = int[10](31599, 11415, 29671, 29647, 23497, 31183, 31215, 29257, 31727, 31695);
    return float(rows[n] >> (14 - int(cell.y) * 3 - int(cell.x)) & 1);
}

// core in x, glow in y
vec2 reticle(vec2 c) {
    vec2 p = (c - Centre) * Span, q = abs(p);  // tangents off the bore: same size on the target at any eye distance
    float px = max(fwidth(p.y), 1e-5), w = max(0.0011, px * 0.75);
    float far = max(q.x, q.y), off = min(q.x, q.y);
    float d = min(length(vec2(max(max(0.013 - far, far - 0.042), 0.0), off)), max(length(p) - 0.0008, 0.0));
    return vec2(smoothstep(w + px, w, d), exp(-d / max(0.0032, px * 2.0)));
}

// what the pulse showed of an enemy here, where something is in front of him
float hidden(vec2 at) {
    float back = texture(Targets, at).r;
    if (back <= 0.0) {
        return 0.0;
    }
    float cover = step(0.12, metres(texture(TargetsDepth, at).r) - metres(depthAt(at)));
    float smoke = smoothstep(0.05, 0.22, length(texture(Scene, at).rgb - texture(Clear, at).rgb));
    return back * max(cover, smoke);
}

const vec3 LUMA = vec3(0.3, 0.59, 0.11);

// the pulse rolling out over the terrain: x its front, y the returns it leaves on edges and block patterns
vec2 terrain(vec2 at, float lines) {
    float d = depthAt(at), m = metres(d), age = Since - m / Pulse.x;
    if (d > 0.99999 || age < 0.0) {
        return vec2(0.0);
    }
    vec2 px = 1.0 / Pixels;
    float grey = dot(texture(Scene, at).rgb, LUMA);
    float pattern = abs(dot(texture(Scene, at + vec2(px.x * 1.5, 0.0)).rgb, LUMA) - grey) + abs(dot(texture(Scene, at + vec2(0.0, px.y * 1.5)).rgb, LUMA) - grey);
    vec2 o = px * 2.0;
    float halo = (edge(SceneDepth, at + o) + edge(SceneDepth, at - o) + edge(SceneDepth, at + vec2(o.x, -o.y)) + edge(SceneDepth, at + vec2(-o.x, o.y))) * 0.25;
    float near = 1.0 - smoothstep(21.0, 26.0, m);
    return vec2(exp(-age * 6.0), (lines + halo * 0.5 + smoothstep(0.04, 0.2, pattern) * 0.7) * exp(-age * 2.2)) * near;
}

vec3 scanned(vec2 at) {
    vec2 px = 1.0 / Pixels;
    vec3 world = texture(Scene, at).rgb;
    if (Since < 0.0) {
        return world;
    }
    float flash = smoothstep(0.0, 0.03, Since) * exp(-max(Since - 0.06, 0.0) * 9.0);
    float tick = floor(Seconds * 40.0), grain = hash(floor(gl_FragCoord.xy / 1.5) + tick) - 0.5;
    float streak = hash(vec2(floor(gl_FragCoord.y / 2.0), tick + 3.0)) - 0.5;
    float lines = edge(SceneDepth, at) * step(depthAt(at), 0.99999);

    // the return: slightly soft, creases and outline a little brighter, grainy
    float body = hidden(at) * 0.36;
    body += (hidden(at + px * vec2(1.5, 0.5)) + hidden(at + px * vec2(-0.5, 1.5)) + hidden(at + px * vec2(-1.5, -0.5)) + hidden(at + px * vec2(0.5, -1.5))) * 0.16;
    float crease = edge(TargetsDepth, at) * step(0.01, body);
    float back = clamp(body * (1.0 + grain * 0.35) + crease * 0.22, 0.0, 1.0);

    // white flash, the world coming back through it in a quarter second
    float grey = dot(world, LUMA);
    vec3 white = vec3(0.95, 0.96, 1.0) + vec3(grey - 0.5) * 0.12 + grain * 0.06 + streak * 0.03;
    vec3 rgb = mix(world, white, flash * 0.95);
    vec2 land = terrain(at, lines);
    rgb = mix(rgb, vec3(grey) * vec3(0.62, 0.62, 0.95) + vec3(0.13, 0.12, 0.24) + grain * 0.10, land.x * 0.9);
    rgb += vec3(0.80, 0.80, 1.0) * land.y * 1.25;
    // shown from the moment the front reaches them
    vec4 o = vec4(1.5, 0.5, -1.5, -0.5) * px.xyxy;
    float first = min(texture(TargetsDepth, at).r, min(min(texture(TargetsDepth, at + o.xy).r, texture(TargetsDepth, at + o.wy * vec2(1.0, 3.0)).r), min(texture(TargetsDepth, at + o.zw).r, texture(TargetsDepth, at - o.wy * vec2(1.0, 3.0)).r)));
    float age = Since - metres(first) / Pulse.x;
    float ghost = smoothstep(0.0, 0.06, age) * (1.0 - smoothstep(0.38, 0.62, age));
    // bodies lie over the wall like a plate: cold grey to white, the wall still faintly there
    vec3 plate = mix(vec3(0.30, 0.36, 0.44), vec3(0.90, 0.95, 1.0), back);
    return mix(rgb, plate + (rgb - 0.4) * 0.18, clamp(body * 1.7, 0.0, 0.86) * ghost);
}

// the glass as a display: rgb over the picture, c -1..1 across it
vec3 display(vec3 rgb, vec2 uv, vec2 c, vec2 at) {
    float r2 = dot(c, c);
    vec2 fringe = c * r2 * 2.2 / Pixels;
    vec3 here = texture(Scene, at).rgb;
    rgb.r += texture(Scene, at + fringe).r - here.r;
    rgb.b += texture(Scene, at - fringe).b - here.b;
    rgb = mix(rgb, vec3(dot(rgb, LUMA)), 0.30) * vec3(0.88, 0.97, 1.08);
    rgb = rgb * 1.12 + vec3(0.016, 0.024, 0.036);  // lit from behind: black never quite is
    float row = uv.y * 110.0, fine = smoothstep(0.7, 0.3, fwidth(row));  // none when too small to draw
    rgb *= 1.0 - 0.20 * fine * (0.5 + 0.5 * sin(row * 6.2832));
    float roll = fract(uv.y + Seconds * 0.16) - 0.5;
    rgb += vec3(0.05, 0.06, 0.08) * exp(-roll * roll * 160.0);
    rgb += (hash(floor(gl_FragCoord.xy / 1.5) + floor(Seconds * 30.0)) - 0.5) * 0.045;
    rgb *= 0.985 + 0.015 * sin(Seconds * 47.0);
    rgb *= 1.0 - 0.45 * smoothstep(0.45, 1.9, r2);
    float rim = max(abs(c.x), abs(c.y));
    return rgb + vec3(0.10, 0.16, 0.24) * smoothstep(0.93, 1.0, rim);
}

vec4 sight(vec2 uv) {
    vec2 c = uv * 2.0 - 1.0;
    vec2 mark = reticle(c) * (Power > 0.5 ? Aim * Aim : 0.0);  // off the eye it would point at the launcher itself
    float flicker = 0.94 + 0.06 * sin(Seconds * 31.0) * sin(Seconds * 7.3);
    float glow = mark.y * 0.55 * flicker;
    // standby: tinted, faint lines, a slow band, lit rim
    float row = uv.y * 55.0, roll = fract(uv.y + Seconds * 0.16) - 0.5;
    float lit = 0.05 * smoothstep(0.7, 0.3, fwidth(row)) * (0.5 + 0.5 * sin(row * 6.2832)) + 0.07 * exp(-roll * roll * 160.0)
            + 0.22 * smoothstep(0.86, 1.0, max(abs(c.x), abs(c.y)));
    vec3 glass = mix(vec3(0.10, 0.12, 0.16), vec3(0.45, 0.65, 0.90), lit / (lit + 0.07));
    float solid = 0.07 + lit;
    if (Power > 0.5) {
        vec2 step_ = vec2(dFdx(c.x), dFdy(c.y));
        vec2 at = gl_FragCoord.xy / Pixels;
        at -= (c - Centre) * dot(c - Centre, c - Centre) * 0.012 / step_ / Pixels;  // curved, true at the crosshair
        if (Power > 1.5) {
            glass = mix(glass, display(scanned(at), uv, c, at), Aim);
            solid = mix(solid, 1.0, Aim);
        }
        // range under the crosshair, lower right; pulse countdown, lower left
        float m = metres(depthAt((gl_FragCoord.xy + (Centre - c) / step_) / Pixels));
        vec2 cell = vec2(uv.x - 0.87, 0.115 - uv.y) * vec2(128.0, 100.0);
        int n = int(clamp(m, 0.0, 999.0));
        float ink = 0.0;
        if (n < 400) {
            ink = max(digit(n % 10, floor(cell - vec2(8.0, 0.0))), max(digit(n / 10 % 10, floor(cell - vec2(4.0, 0.0))), digit(n / 100, floor(cell))));
        }
        vec2 bar = vec2(uv.x - 0.045, uv.y - 0.075);
        float ready = Since < 0.0 ? 1.0 : Since / Pulse.y;
        ink = max(ink, step(0.0, bar.x) * step(bar.x, 0.10 * ready) * step(abs(bar.y), 0.012) * step(0.3, fract(bar.x * 70.0)));
        glass = mix(glass, vec3(0.95, 0.16, 0.20), ink * 0.55 * Aim);
        solid = max(solid, ink * 0.55 * Aim);
    }
    vec3 rgb = mix(glass, vec3(1.0, 0.10, 0.20), glow);
    rgb = mix(rgb, vec3(1.0, 0.72, 0.74), mark.x);
    return vec4(rgb, max(solid, max(glow, mark.x)));
}

float wave(float x) {
    float t = Seconds * 5.0;  // never scaled by Power: a changing factor on a running clock races the trace
    float calm = sin((x * 2.0 + Seconds * 0.5) * 6.2832) * 0.55;
    float wild = sin((x * 3.0 + t) * 6.2832) * 0.6 + sin((x * 7.3 - t * 1.7) * 6.2832) * 0.3
            + (hash(vec2(floor(x * 32.0), floor(Seconds * 24.0))) - 0.5) * 0.5;
    return mix(calm, wild, Power);
}

vec4 scope(vec2 uv) {
    vec2 g = floor(uv * 48.0) / 48.0;  // chunky, like the gun's own texture
    vec3 ink = mix(vec3(0.25, 0.95, 1.0), vec3(1.0, 0.75, 0.25), Power * 0.85);
    vec3 rgb = vec3(0.01, 0.07, 0.10);
    float lit = 0.0;
    if (uv.y > 0.46) {
        float y = (g.y - 0.72) / 0.22;
        rgb += vec3(0.0, 0.10, 0.12) * max(step(fract(g.x * 6.0), 0.13), step(fract((g.y - 0.46) * 8.0), 0.17));
        float here = wave(g.x), next = wave(g.x + 1.0 / 48.0);
        lit = step(min(here, next) - 0.1, y) * step(y, max(here, next) + 0.1);
    } else if (uv.y > 0.41) {
        lit = 0.45;
    } else {
        float n = floor(uv.x * 9.0), t = Seconds * mix(2.0, 14.0, Power);
        float level = mix(0.18 + 0.14 * sin(n * 1.7 + Seconds * 1.3), 0.45 + 0.5 * hash(vec2(n, floor(t))), Power);
        float y = uv.y / 0.39;
        lit = step(fract(uv.x * 9.0), 0.72) * step(y, level + 0.08) * step(0.25, fract(y * 8.0));
    }
    rgb += ink * lit;
    rgb *= 0.86 + 0.14 * sin(uv.y * 48.0 * 6.2832);
    rgb += ink * 0.10 * exp(-pow((uv.y - 1.3 + fract(Seconds * 0.4) * 1.6) * 8.0, 2.0));
    rgb *= 1.0 - Power * 0.18 * hash(vec2(floor(Seconds * 30.0), 5.0));
    return vec4(rgb, 1.0);
}

// a 13x13 button: a ball in a broken ring for the charged shot, a wave through a line for the beam; lit up when `on`
float button(vec2 p, bool shot, float on) {
    if (p.x < 0.0 || p.y < 0.0 || p.x > 12.0 || p.y > 12.0) {
        return 0.0;
    }
    vec2 c = p - 6.0, q = abs(c);
    float r = length(c);
    float ink = shot ? max(step(r, 2.3), step(3.6, r) * step(r, 5.0) * step(1.0, min(q.x, q.y)))
                     : step(q.x, 5.0) * max(step(q.y, 0.5), step(abs(c.y + 3.6 * sin(c.x * 0.63)), 1.0));
    float face = 1.0 - step(5.5, q.x) * step(5.5, q.y);  // its corners cut
    float rim = step(5.5, max(q.x, q.y));
    return face * mix(max(ink * 0.45, rim * 0.22), 1.0 - 0.92 * ink, on);
}

// the charged shot: rings drawn in on a core that grows with the trigger's charge, gauges either side; a ring thrown out by the shot
float capacitor(vec2 cell) {
    vec2 c = cell - vec2(33.0, 28.0);
    float frame = floor(Seconds * 24.0), charge = Centre.y;
    float d = length(c), core = 1.8 + 7.0 * charge + (hash(vec2(frame, 3.0)) - 0.5) * 3.0 * charge;
    float lit = step(d, core);
    for (int k = 0; k < 3; k++) {
        float in_ = fract(Seconds * 0.7 + float(k) / 3.0);
        float gap = step(0.25, fract(atan(c.y, c.x) / 6.2832 * 4.0 + in_));
        lit = max(lit, step(abs(d - core - 1.5 - (1.0 - in_) * 17.0), 0.6) * gap * in_ * mix(0.35, 1.0, charge));
    }
    float side = abs(c.x);
    if (side > 26.0 && side < 31.0 && cell.y < 37.0 && mod(cell.y, 3.0) > 0.5) {  // the hotbar covers what is lower
        lit = max(lit, 37.0 - cell.y <= charge * 18.0 ? 1.0 : 0.14);
    }
    if (charge <= 0.0 && Power > 0.03) {
        lit = max(lit, max(step(abs(d - (1.0 - Power) * 44.0), 2.0), 0.6 * Power * step(0.5, hash(cell + frame))) * min(1.0, Power * 2.0));
    }
    return lit;
}

// the beam: two strands running round a line, thrown wide by firing
float strands(vec2 cell) {
    float y = 28.0 - cell.y, frame = floor(Seconds * 24.0), charge = max(Power, 0.5 * Centre.y);
    float turn = cell.x * 0.21 - Seconds * 7.0, wide = 3.5 + 4.5 * charge + (hash(vec2(cell.x, frame)) - 0.5) * 6.0 * Power;
    float lit = step(abs(y), 0.5 + 2.0 * Power) * max(charge, step(0.4, fract(cell.x * 0.1 - Seconds * 1.4)));
    lit = max(lit, step(abs(y - floor(wide * sin(turn) + 0.5)), 0.6 + Power));
    return max(lit, 0.5 * step(abs(y + floor(wide * sin(turn) + 0.5)), 0.6));
}

// the IMFE-15's side screen, all in one ink: which way it fires, its two canisters, and that way's own picture
vec4 imfe(vec2 uv) {
    const vec2 CELLS = vec2(66.0, 44.0);
    const vec3 INK = vec3(0.0, 0.937, 1.0);
    vec2 at = vec2(uv.x, 1.0 - uv.y) * CELLS, cell = floor(at);  // from the top left
    float lit = 0.0;
    if (cell.y < 17.0) {
        lit = max(button(cell - vec2(2.0), true, 1.0 - Centre.x), button(cell - vec2(17.0, 2.0), false, Centre.x));
        for (int k = 0; k < 2; k++) {
            vec2 q = (at - vec2(37.0, 1.5 + 7.5 * float(k))) / vec2(27.0, 7.0);
            if (q.x > 0.0 && q.x < 1.0 && q.y > 0.0 && q.y < 1.0) {
                vec4 can = textureLod(Canister, q, 0.0);
                float full = clamp(Aim * 2.0 - float(1 - k), 0.0, 1.0);  // the upper one is used first
                float shown = q.x > 1.0 - full ? 1.0 : 0.2;
                if (Aim < 0.2) {
                    shown *= 0.35 + 0.65 * step(0.4, fract(Seconds * 2.0));
                }
                lit = pow(can.r, 0.55) * can.a * shown;
            }
        }
    } else if (cell.y < 18.0) {
        lit = 0.4;
    } else {
        lit = 0.09 * max(step(mod(cell.x, 11.0), 0.5), step(mod(cell.y - 28.0, 7.0), 0.5));
        float edge_ = Centre.x * 68.0 - 1.0;  // the new picture wiped over the old
        lit = max(lit, cell.x < edge_ ? strands(cell) : capacitor(cell));
        lit = max(lit, step(abs(cell.x - edge_), 1.0) * step(0.02, Centre.x) * step(Centre.x, 0.98));
    }
    vec3 rgb = INK * (0.05 + lit);
    rgb *= 0.88 + 0.12 * sin(uv.y * CELLS.y * 6.2832);
    rgb += INK * (0.07 * exp(-pow((uv.y - 1.3 + fract(Seconds * 0.3) * 1.6) * 8.0, 2.0)) + 0.12 * Power * Power);
    return vec4(rgb, 1.0);
}

vec4 lamp(vec2 uv) {
    float r = length(uv * 2.0 - 1.0);
    float idle = 0.25 + 0.75 * smoothstep(0.55, 0.95, 0.5 + 0.5 * sin(Seconds * 4.0));
    float hot = 0.75 + 0.25 * step(0.5, fract(Seconds * 9.0));
    float on = mix(idle, hot, Power);
    float glow = (exp(-r * r * 30.0) + 0.8 * pow(max(1.0 - r, 0.0), 2.0) * (1.0 + 0.5 * Power)) * on;
    return vec4(mix(vec3(1.0, 0.12, 0.06), vec3(1.0, 0.75, 0.5), exp(-r * r * 60.0) * on), min(glow, 1.0));
}

void main() {
    fragColor = Look == 0 ? sight(texCoord0) : Look == 1 ? scope(texCoord0) : Look == 2 ? lamp(texCoord0) : imfe(texCoord0);
    if (fragColor.a < 0.004) {
        discard;
    }
}
