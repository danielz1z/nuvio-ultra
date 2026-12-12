// Nuvio Ultra — Perceptual OKLab Cinema OLED Mastering (4K Output)
// MIT License — Original shader authored for Nuvio Ultra.
//!DESC Nuvio-OKLab-CinemaOLED-4K
//!HOOK OUTPUT
//!BIND HOOKED

#define VIBRANCE        0.38   // Lush OLED color depth without cartoon oversaturation
#define SHADOW_CHROMA   0.20   // Velvet chroma richness in dark tones
#define SKIN_PROTECT    0.92   // Keeps faces natural and porcelain-clean (never orange)
#define BLACK_ANCHOR    0.026  // True OLED black anchor (clears washed-out legacy haze)
#define SHADOW_DEPTH    0.34   // Sleek cinema shadow depth while preserving dark hair detail
#define MID_CLARITY     0.014  // Clean midtone separation
#define COOL_SLEEK      0.014  // Whisper-subtle cool shadow clarity

vec3 srgbToLinear(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
vec3 linearToSrgb(vec3 c) { return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)); }

vec3 linearSrgbToOklab(vec3 c) {
    float l = 0.4122214708 * c.r + 0.5363325363 * c.g + 0.0514459929 * c.b;
    float m = 0.2119034982 * c.r + 0.6806995451 * c.g + 0.1073969566 * c.b;
    float s = 0.0883024619 * c.r + 0.2817188376 * c.g + 0.6299787005 * c.b;
    float l_ = pow(max(l, 0.0), 1.0 / 3.0);
    float m_ = pow(max(m, 0.0), 1.0 / 3.0);
    float s_ = pow(max(s, 0.0), 1.0 / 3.0);
    return vec3(
        0.2104542553 * l_ + 0.7936177850 * m_ - 0.0040720468 * s_,
        1.9779984951 * l_ - 2.4285922050 * m_ + 0.4505937099 * s_,
        0.0259040371 * l_ + 0.7827717662 * m_ - 0.8086757660 * s_
    );
}

vec3 oklabToLinearSrgb(vec3 c) {
    float l_ = c.x + 0.3963377774 * c.y + 0.2158037573 * c.z;
    float m_ = c.x - 0.1055613458 * c.y - 0.0638541728 * c.z;
    float s_ = c.x - 0.0894841775 * c.y - 1.2914855480 * c.z;
    float l = l_ * l_ * l_, m = m_ * m_ * m_, s = s_ * s_ * s_;
    return vec3(
        +4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
        -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
        -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
    );
}

vec4 hook() {
    vec4 orig = HOOKED_tex(HOOKED_pos);
    vec3 lin = srgbToLinear(orig.rgb);
    vec3 lab = linearSrgbToOklab(lin);
    float L = lab.x, a = lab.y, b = lab.z;
    float C = sqrt(a * a + b * b);
    float h = atan(b, a);

    float hDist = abs(atan(sin(h - 0.72), cos(h - 0.72)));
    float skinMask = (1.0 - smoothstep(0.24, 0.64, hDist))
                   * (1.0 - smoothstep(0.065, 0.145, C))
                   * smoothstep(0.30, 0.54, L) * (1.0 - smoothstep(0.92, 0.99, L));

    float hiGuard = 1.0 - smoothstep(0.80, 0.95, L);
    float shadowWeight = 1.0 - smoothstep(0.20, 0.68, L);
    float satWeight = 1.0 - smoothstep(0.12, 0.30, C);
    float nonNeutral = smoothstep(0.008, 0.028, C);
    float chromaScale = 1.0 + (VIBRANCE + SHADOW_CHROMA * shadowWeight) * satWeight * nonNeutral * hiGuard * (1.0 - SKIN_PROTECT * skinMask);

    float anchored = max(L - BLACK_ANCHOR * (1.0 - smoothstep(0.0, 0.36, L)), 0.0) / (1.0 - BLACK_ANCHOR * 0.22);
    float shadowDip = -SHADOW_DEPTH * sin(clamp(anchored / 0.58, 0.0, 1.0) * 3.14159265) * smoothstep(0.03, 0.15, anchored);
    float midLift = MID_CLARITY * sin(clamp((anchored - 0.36) / 0.54, 0.0, 1.0) * 3.14159265);
    float Lnew = clamp(anchored + shadowDip * 0.24 + midLift, 0.0, 1.0);

    float shadowCool = COOL_SLEEK * (1.0 - smoothstep(0.08, 0.46, L)) * smoothstep(0.02, 0.10, L);
    vec3 outLin = oklabToLinearSrgb(vec3(Lnew, a * chromaScale, b * chromaScale - shadowCool));
    float maxC = max(outLin.r, max(outLin.g, outLin.b));
    if (maxC > 1.0) outLin /= maxC;
    return vec4(linearToSrgb(max(outLin, vec3(0.0))), orig.a);
}
