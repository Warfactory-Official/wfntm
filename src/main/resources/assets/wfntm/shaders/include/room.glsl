uniform mat4 ProjMat;
uniform sampler2D SceneDepth;

vec3 placed(vec2 pixel, float depth) {
    vec4 p = inverse(ProjMat) * vec4(vec3(pixel / vec2(textureSize(SceneDepth, 0)), depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

vec3 placed(ivec2 pixel) {
    return placed(vec2(pixel) + 0.5, texelFetch(SceneDepth, pixel, 0).r);
}

// Metres from this fragment straight to the surface behind it. Depth along the view would jump at a shallow angle
float room() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    vec3 here = placed(at);
    vec3 left = here - placed(at - ivec2(1, 0)), right = placed(at + ivec2(1, 0)) - here;
    vec3 down = here - placed(at - ivec2(0, 1)), up = placed(at + ivec2(0, 1)) - here;
    // the nearer neighbour is the one on the same surface
    vec3 flat_ = cross(dot(left, left) < dot(right, right) ? left : right, dot(down, down) < dot(up, up) ? down : up);
    return abs(dot(flat_, placed(gl_FragCoord.xy, gl_FragCoord.z) - here)) / max(length(flat_), 1.0e-9);
}
