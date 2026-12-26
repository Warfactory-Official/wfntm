#version 150

// Foam from the thickness spray_splat.fsh laid down: the slope of the thickness is the surface.
uniform sampler2D Thickness;
uniform vec3 Light;  // to the sun or moon, in view space as Up
uniform vec3 Up;

out vec4 fragColor;

vec2 near(ivec2 p) {
    ivec2 most = textureSize(Thickness, 0) - 1;
    vec2 sum = texelFetch(Thickness, clamp(p, ivec2(0), most), 0).rg * 4.0;
    for (int i = 0; i < 4; i++) {
        ivec2 side = ivec2(i < 2 ? i * 2 - 1 : 0, i < 2 ? 0 : i * 2 - 5);
        ivec2 corner = ivec2((i & 1) * 2 - 1, (i & 2) - 1);
        sum += texelFetch(Thickness, clamp(p + side, ivec2(0), most), 0).rg * 2.0 + texelFetch(Thickness, clamp(p + corner, ivec2(0), most), 0).rg;
    }
    return sum / 16.0;
}

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    vec2 here = near(p);
    if (here.r < 0.12) {
        discard;
    }
    float l = near(p - ivec2(2, 0)).r, r = near(p + ivec2(2, 0)).r, d = near(p - ivec2(0, 2)).r, u = near(p + ivec2(0, 2)).r;
    vec3 n = normalize(vec3(-0.2 * vec2(r - l, u - d), 1.0));
    float crease = clamp((l + r + u + d - 4.0 * here.r) * 0.10, -0.25, 0.45);
    float through = 0.74 + 0.22 * dot(n, Light) + 0.08 * dot(n, Up);
    vec3 foam = mix(vec3(0.98, 0.985, 0.97), vec3(0.70, 0.77, 0.85), clamp(crease + 0.5 - 0.5 * through, 0.0, 1.0));
    foam *= here.g / here.r * (0.72 + 0.34 * through);
    fragColor = vec4(foam, smoothstep(0.3, 1.0, here.r) * (1.0 - exp(-here.r * 0.45)));
}
