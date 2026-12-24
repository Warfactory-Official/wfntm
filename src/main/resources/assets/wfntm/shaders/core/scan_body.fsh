#version 150

// How strongly a body returns the scan: skin detail, faces turned away and edges brighter, like an x-ray plate
uniform sampler2D Sampler0;

in vec2 texCoord0;
in vec3 at;
in vec3 normal;
in float up;

out vec4 fragColor;

void main() {
    vec4 skin = texture(Sampler0, texCoord0);
    if (skin.a < 0.1) {
        discard;
    }
    float facing = abs(dot(normalize(normal), normalize(at)));
    vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));
    const vec3 LUMA = vec3(0.3, 0.59, 0.11);
    float lit = dot(skin.rgb, LUMA);
    float detail = abs(lit - dot(texture(Sampler0, texCoord0 + vec2(texel.x, 0.0)).rgb, LUMA))
            + abs(lit - dot(texture(Sampler0, texCoord0 + vec2(0.0, texel.y)).rgb, LUMA));
    float back = 0.34 + 0.30 * sqrt(lit) + 0.45 * detail + 0.40 * pow(1.0 - facing, 1.5) + 0.10 * max(up, 0.0);
    fragColor = vec4(min(back, 1.0), 0.0, 0.0, 1.0);
}
