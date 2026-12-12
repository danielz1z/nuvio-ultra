// Nuvio Ultra — Dual-Scale Edge-Stopping Linear-Light Sculpted Depth (4K Output)
// MIT License — Original shader authored for Nuvio Ultra.
//!DESC Nuvio-SculptDepth-4K
//!HOOK OUTPUT
//!BIND HOOKED

#define MICRO_STR   0.38   // Crisp hair strand, iris & fold separation (zero ink halos)
#define MACRO_STR   0.30   // Sculpted 3D light/shadow volume across cel shading
#define EDGE_SIGMA  0.055  // Tight linear-light edge stop (never halos black outlines)
#define MAX_DELTA   0.18

vec3 toLin(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
vec3 toSrgb(vec3 c) { return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)); }
float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

vec4 hook() {
    vec4 orig = HOOKED_tex(HOOKED_pos);
    vec3 lin = toLin(orig.rgb);
    float cL = luma(lin);
    vec2 px = HOOKED_pt;

    // 1. Micro edge-stopping local mean (~1.5 px at 4K)
    float wSum1 = 1.0, lSum1 = cL;
    vec2 o1[8] = vec2[8](
        vec2( 1.5,  0.0), vec2(-1.5,  0.0), vec2( 0.0,  1.5), vec2( 0.0, -1.5),
        vec2( 1.1,  1.1), vec2(-1.1,  1.1), vec2( 1.1, -1.1), vec2(-1.1, -1.1)
    );
    for (int i = 0; i < 8; i++) {
        float sL = luma(toLin(HOOKED_tex(HOOKED_pos + o1[i] * px).rgb));
        float d = sL - cL;
        float w = exp(-(d * d) / (2.0 * EDGE_SIGMA * EDGE_SIGMA));
        lSum1 += sL * w;
        wSum1 += w;
    }
    float microBlur = lSum1 / wSum1;

    // 2. Macro edge-stopping local mean (~9 px at 4K — broad cel volume)
    float wSum2 = 1.0, lSum2 = cL;
    vec2 o2[8] = vec2[8](
        vec2( 9.0,  0.0), vec2(-9.0,  0.0), vec2( 0.0,  9.0), vec2( 0.0, -9.0),
        vec2( 6.4,  6.4), vec2(-6.4,  6.4), vec2( 6.4, -6.4), vec2(-6.4, -6.4)
    );
    float macroSigma = EDGE_SIGMA * 2.2;
    for (int i = 0; i < 8; i++) {
        float sL = luma(toLin(HOOKED_tex(HOOKED_pos + o2[i] * px).rgb));
        float d = sL - cL;
        float w = exp(-(d * d) / (2.0 * macroSigma * macroSigma));
        lSum2 += sL * w;
        wSum2 += w;
    }
    float macroBlur = lSum2 / wSum2;

    float toneMask = smoothstep(0.015, 0.08, cL) * (1.0 - smoothstep(0.84, 0.98, cL));
    float detail = clamp((cL - microBlur) * MICRO_STR + (cL - macroBlur) * MACRO_STR, -MAX_DELTA, MAX_DELTA) * toneMask;
    float newL = max(cL + detail, 0.0);
    float ratio = newL / max(cL, 1e-4);
    vec3 outLin = lin * clamp(ratio, 0.72, 1.32);
    float maxC = max(outLin.r, max(outLin.g, outLin.b));
    if (maxC > 1.0) outLin /= maxC;
    return vec4(toSrgb(outLin), orig.a);
}
