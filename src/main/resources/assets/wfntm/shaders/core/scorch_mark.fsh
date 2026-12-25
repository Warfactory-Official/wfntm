#version 150

// How burnt, hot and cracked the terrain in this pixel is: most in the middle of a ball, nothing at its edge (NtmScorch)
uniform sampler2D SceneDepth;
uniform mat4 Back;

flat in vec4 ball;
flat in vec3 amount;

out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / vec2(textureSize(SceneDepth, 0));
    vec4 at = Back * vec4(vec3(uv, texture(SceneDepth, uv).r) * 2.0 - 1.0, 1.0);
    float in01 = 1.0 - distance(at.xyz / at.w, ball.xyz) / ball.w;
    if (in01 <= 0.0) {
        discard;
    }
    fragColor = vec4(amount * in01, 1.0);
}
