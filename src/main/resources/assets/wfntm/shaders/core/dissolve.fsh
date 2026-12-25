#version 150

// A body eaten away from Hit outwards: a wave of the beam's purple, black behind it, then nothing (NtmDissolve's dust)
uniform sampler2D Sampler0;
uniform vec3 Hit;
uniform float Front;
uniform float Hot;  // blocks glow round Hit before they go

in vec3 at;
in vec2 texCoord0;
in vec4 shade;

out vec4 fragColor;

float hash(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.x + p.y) * p.z);
}

void main() {
    vec4 skin = texture(Sampler0, texCoord0);
    if (skin.a < 0.1) {
        discard;
    }
    // ragged by the texel-sized grain
    float ahead = distance(at, Hit) - Front + 0.22 * hash(floor(at * 20.0) + 50.0);
    if (ahead < 0.0) {
        discard;
    }
    vec3 body = skin.rgb * shade.rgb;
    const vec3 PURPLE = vec3(0.63, 0.25, 1.0);
    body = mix(body, vec3(1.0, 0.21, 0.42), Hot * 0.8 * exp(-0.35 * distance(at, Hit)));
    float wave = 1.0 - smoothstep(0.10, 0.55, ahead);
    float lit = 0.6 + 0.4 * dot(skin.rgb, vec3(0.333));
    body = mix(body, PURPLE * 1.25 * lit, wave);
    body = mix(body, vec3(1.0, 0.85, 1.0), (1.0 - smoothstep(0.0, 0.07, abs(ahead - 0.17))) * 0.8);
    body = mix(vec3(0.02, 0.01, 0.03), body, smoothstep(0.05, 0.10, ahead));
    fragColor = vec4(body, skin.a);
}
