#version 150

// Char, embers and glowing cracks over the terrain, as much of each as Marks says (scorch_mark.fsh)
uniform sampler2D Marks;
uniform sampler2D SceneDepth;
uniform mat4 Back;
uniform vec3 Camera;
uniform float Seconds;

out vec4 fragColor;

vec3 hash3(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.xxy + p.yxx) * p.zyx);
}

float noise(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float n = 0.0;
    for (int k = 0; k < 8; k++) {
        vec3 c = vec3(k & 1, k >> 1 & 1, k >> 2);
        vec3 w = mix(1.0 - f, f, c);
        n += w.x * w.y * w.z * hash3(i + c + 100.0).x;
    }
    return n;
}

// distance to the nearest border between cells
float border(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    float first = 9.0, second = 9.0;
    for (int k = 0; k < 27; k++) {
        vec3 c = vec3(k % 3, k / 3 % 3, k / 9) - 1.0;
        float d = distance(c + hash3(i + c + 100.0), f);
        if (d < first) {
            second = first;
            first = d;
        } else {
            second = min(second, d);
        }
    }
    return second - first;
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec3 marks = texelFetch(Marks, pixel, 0).rgb;
    if (marks.r + marks.g + marks.b < 0.004) {
        discard;
    }
    vec2 uv = gl_FragCoord.xy / vec2(textureSize(SceneDepth, 0));
    vec4 clip = Back * vec4(vec3(uv, texelFetch(SceneDepth, pixel, 0).r) * 2.0 - 1.0, 1.0);
    vec3 at = floor((clip.xyz / clip.w + Camera) * 32.0 + 0.01) / 32.0;  // half a block texel

    float grain = 0.6 * noise(at * 5.0) + 0.4 * noise(at * 17.0);
    float burnt = smoothstep(0.10, 0.55, marks.r + 0.5 * (grain - 0.5) * smoothstep(0.0, 0.2, marks.r));
    float embers = marks.g * smoothstep(0.35, 0.75, noise(at * 11.0 + vec3(0.0, -Seconds * 0.6, 0.0)) + marks.g * 0.7);
    float line = border(at * 2.3 + 0.6 * noise(at * 5.0));
    float width = 0.26 * marks.b * (0.35 + 1.1 * noise(at * 1.7));  // some run wide, some thin out
    float crack = marks.b > 0.02 ? 1.0 - smoothstep(width * 0.35, width, line) : 0.0;
    crack *= smoothstep(0.02, 0.25, marks.b) * (0.85 + 0.15 * sin(Seconds * 23.0 + at.x * 5.0 + at.y * 7.0));

    const vec3 PINK = vec3(1.0, 0.21, 0.42), PURPLE = vec3(0.63, 0.25, 1.0);
    vec3 glow = PINK * embers * 0.9 + mix(PURPLE, PINK, clamp(marks.b * 1.6, 0.0, 1.0)) * crack;
    glow += vec3(1.0, 0.85, 0.92) * (crack * smoothstep(0.45, 0.9, marks.b) + smoothstep(0.55, 1.0, marks.g) * 0.8);
    float cover = clamp(max(0.88 * burnt, crack), 0.0, 1.0);
    fragColor = vec4(vec3(0.012, 0.010, 0.014) * burnt + glow, cover);
}
