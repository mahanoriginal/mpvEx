// MIT License - Lightweight GPU Debanding for mpv
//!DESC Lightweight-Deband
//!HOOK MAIN
//!BIND HOOKED
//!PARAM threshold
//!TYPE float
//!MINIMUM 0.0
//!MAXIMUM 0.1
0.018

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec4 hook() {
    vec4 orig = HOOKED_tex(HOOKED_pos);
    float rnd = hash12(HOOKED_pos * HOOKED_size + float(frame % 256));
    float angle = rnd * 6.2831853;
    float radius = mix(2.0, 12.0, hash12(HOOKED_pos * 137.0 + rnd));
    vec2 dir = vec2(cos(angle), sin(angle)) * radius * HOOKED_pt;

    vec3 avg = (
        HOOKED_tex(HOOKED_pos + dir).rgb +
        HOOKED_tex(HOOKED_pos - dir).rgb +
        HOOKED_tex(HOOKED_pos + vec2(-dir.y, dir.x)).rgb +
        HOOKED_tex(HOOKED_pos + vec2(dir.y, -dir.x)).rgb
    ) * 0.25;

    vec3 diff = abs(orig.rgb - avg);
    float mask = step(max(diff.r, max(diff.g, diff.b)), threshold);
    vec3 result = mix(orig.rgb, avg, mask);
    return vec4(result, orig.a);
}
