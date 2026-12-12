// Nuvio Ultra — Precision Optical Cinema Glow (4K Output, Zero Hair/Sky Halo)
// MIT License — Original shader authored for Nuvio Ultra.
//!DESC Nuvio-CinemaGlow-4K-Extract
//!HOOK OUTPUT
//!BIND HOOKED
//!SAVE GLOW_TIGHT
//!WIDTH OUTPUT.w 4 /
//!HEIGHT OUTPUT.h 4 /
//!COMPONENTS 4

vec3 toLin(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }

vec4 hook() {
    vec3 lin = toLin(HOOKED_tex(HOOKED_pos).rgb);
    float mx = max(lin.r, max(lin.g, lin.b));
    float mn = min(lin.r, min(lin.g, lin.b));
    float sat = (mx - mn) / max(mx, 1e-4);
    float l = dot(lin, vec3(0.2126, 0.7152, 0.0722));

    // Guard warm pastel clothes & skin from blooming white
    float warmPastel = smoothstep(0.55, 0.85, lin.r) * smoothstep(0.42, 0.78, lin.g)
                     * (1.0 - smoothstep(0.25, 0.65, lin.b)) * (1.0 - smoothstep(0.45, 0.75, sat));

    // Trigger 1: Pure high specular peaks (sun glare, eye sparkles, bright reflections)
    float specGate = smoothstep(0.86, 0.99, l);
    // Trigger 2: Genuine bright emissives (lanterns, fire, neon red/gold light)
    float hotEmissive = smoothstep(0.80, 0.97, mx) * smoothstep(0.52, 0.86, sat) * smoothstep(0.22, 0.62, l);
    // Guard cool blue/cyan/green matte hair from glowing like neon
    float coolHairGuard = smoothstep(0.45, 0.85, lin.b + lin.g * 0.5) * (1.0 - smoothstep(0.20, 0.55, lin.r)) * (1.0 - smoothstep(0.75, 0.92, l));
    hotEmissive *= (1.0 - 0.85 * coolHairGuard);

    float w = max(specGate * 0.65, hotEmissive * 0.95) * (1.0 - 0.88 * warmPastel);
    return vec4(lin * w, 1.0);
}

//!DESC Nuvio-CinemaGlow-4K-TightH
//!HOOK OUTPUT
//!BIND GLOW_TIGHT
//!SAVE GLOW_TH
//!WIDTH OUTPUT.w 4 /
//!HEIGHT OUTPUT.h 4 /
//!COMPONENTS 4

vec4 hook() {
    vec2 px = GLOW_TIGHT_pt;
    vec3 s = GLOW_TIGHT_tex(GLOW_TIGHT_pos).rgb * 0.227027;
    s += (GLOW_TIGHT_tex(GLOW_TIGHT_pos + vec2(1.3846, 0.0) * px).rgb + GLOW_TIGHT_tex(GLOW_TIGHT_pos - vec2(1.3846, 0.0) * px).rgb) * 0.316216;
    s += (GLOW_TIGHT_tex(GLOW_TIGHT_pos + vec2(3.2308, 0.0) * px).rgb + GLOW_TIGHT_tex(GLOW_TIGHT_pos - vec2(3.2308, 0.0) * px).rgb) * 0.070270;
    return vec4(s, 1.0);
}

//!DESC Nuvio-CinemaGlow-4K-TightV
//!HOOK OUTPUT
//!BIND GLOW_TH
//!SAVE GLOW_TIGHT2
//!WIDTH OUTPUT.w 4 /
//!HEIGHT OUTPUT.h 4 /
//!COMPONENTS 4

vec4 hook() {
    vec2 px = GLOW_TH_pt;
    vec3 s = GLOW_TH_tex(GLOW_TH_pos).rgb * 0.227027;
    s += (GLOW_TH_tex(GLOW_TH_pos + vec2(0.0, 1.3846) * px).rgb + GLOW_TH_tex(GLOW_TH_pos - vec2(0.0, 1.3846) * px).rgb) * 0.316216;
    s += (GLOW_TH_tex(GLOW_TH_pos + vec2(0.0, 3.2308) * px).rgb + GLOW_TH_tex(GLOW_TH_pos - vec2(0.0, 3.2308) * px).rgb) * 0.070270;
    return vec4(s, 1.0);
}

//!DESC Nuvio-CinemaGlow-4K-WideDown
//!HOOK OUTPUT
//!BIND GLOW_TIGHT2
//!SAVE GLOW_W0
//!WIDTH OUTPUT.w 8 /
//!HEIGHT OUTPUT.h 8 /
//!COMPONENTS 4

vec4 hook() {
    return GLOW_TIGHT2_tex(GLOW_TIGHT2_pos);
}

//!DESC Nuvio-CinemaGlow-4K-WideH
//!HOOK OUTPUT
//!BIND GLOW_W0
//!SAVE GLOW_WH
//!WIDTH OUTPUT.w 8 /
//!HEIGHT OUTPUT.h 8 /
//!COMPONENTS 4

vec4 hook() {
    vec2 px = GLOW_W0_pt;
    vec3 s = GLOW_W0_tex(GLOW_W0_pos).rgb * 0.204164;
    s += (GLOW_W0_tex(GLOW_W0_pos + vec2(1.4073, 0.0) * px).rgb + GLOW_W0_tex(GLOW_W0_pos - vec2(1.4073, 0.0) * px).rgb) * 0.304005;
    s += (GLOW_W0_tex(GLOW_W0_pos + vec2(3.2942, 0.0) * px).rgb + GLOW_W0_tex(GLOW_W0_pos - vec2(3.2942, 0.0) * px).rgb) * 0.093913;
    return vec4(s, 1.0);
}

//!DESC Nuvio-CinemaGlow-4K-WideV
//!HOOK OUTPUT
//!BIND GLOW_WH
//!SAVE GLOW_WIDE
//!WIDTH OUTPUT.w 8 /
//!HEIGHT OUTPUT.h 8 /
//!COMPONENTS 4

vec4 hook() {
    vec2 px = GLOW_WH_pt;
    vec3 s = GLOW_WH_tex(GLOW_WH_pos).rgb * 0.204164;
    s += (GLOW_WH_tex(GLOW_WH_pos + vec2(0.0, 1.4073) * px).rgb + GLOW_WH_tex(GLOW_WH_pos - vec2(0.0, 1.4073) * px).rgb) * 0.304005;
    s += (GLOW_WH_tex(GLOW_WH_pos + vec2(0.0, 3.2942) * px).rgb + GLOW_WH_tex(GLOW_WH_pos - vec2(0.0, 3.2942) * px).rgb) * 0.093913;
    return vec4(s, 1.0);
}

//!DESC Nuvio-CinemaGlow-4K-Composite
//!HOOK OUTPUT
//!BIND HOOKED
//!BIND GLOW_TIGHT2
//!BIND GLOW_WIDE

vec3 toLin(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
vec3 toSrgb(vec3 c) { return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)); }

vec4 hook() {
    vec4 orig = HOOKED_tex(HOOKED_pos);
    vec3 lin = toLin(orig.rgb);
    vec3 tight = GLOW_TIGHT2_tex(HOOKED_pos).rgb;
    vec3 wide  = GLOW_WIDE_tex(HOOKED_pos).rgb;
    vec3 glow = tight * 0.11 + wide * 0.13;

    float baseL = dot(lin, vec3(0.2126, 0.7152, 0.0722));
    float glowMx = max(glow.r, max(glow.g, glow.b));
    float glowMn = min(glow.r, min(glow.g, glow.b));
    float glowSat = (glowMx - glowMn) / max(glowMx, 1e-4);
    float darkGuard = mix(smoothstep(0.05, 0.28, baseL), 1.0, smoothstep(0.35, 0.75, glowSat));
    glow *= darkGuard;

    vec3 outLin = lin + glow * (1.0 - lin * 0.80);
    float maxC = max(outLin.r, max(outLin.g, outLin.b));
    if (maxC > 1.0) outLin /= maxC;
    return vec4(toSrgb(outLin), orig.a);
}
