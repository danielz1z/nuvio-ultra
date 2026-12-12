// Nuvio Ultra — Highlight-Only OLED SDR-to-HDR Expander (Zero Blow-Out on Faces & Dialogue)
// MIT License — Original shader authored for Nuvio Ultra.
//
// Hooks LINEAR (floating-point linear light where 1.0 = SDR reference white) when mpv outputs
// PQ BT.2020 with inverse-tone-mapping=no:
//   - 0.00 .. 0.78 linear (faces, rooms, clothes, dialogue): untouched reference SDR
//   - 0.78 .. 1.00 linear (sunlight, sparks, glowing eyes, fire, magic): smooth C2 specular lift
//   - Vivid saturated emitters (>0.65 peak channel & high saturation): selective spectral HDR lift

//!DESC Nuvio-OLED-SpecularHDR
//!HOOK LINEAR
//!BIND HOOKED

#define SPEC_KNEE      0.78
#define PEAK_MULTIPLY  2.60
#define VIVID_LIFT     0.55

vec4 hook() {
    vec4 orig = HOOKED_tex(HOOKED_pos);
    vec3 c = max(orig.rgb, vec3(0.0));

    float y = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float mx = max(c.r, max(c.g, c.b));
    float mn = min(c.r, min(c.g, c.b));
    float sat = (mx > 1e-4) ? ((mx - mn) / mx) : 0.0;

    float t = clamp((y - SPEC_KNEE) / (1.0 - SPEC_KNEE), 0.0, 1.0);
    float specGain = 1.0 + (PEAK_MULTIPLY - 1.0) * (t * t * (0.65 + 0.35 * t));

    float vividT = clamp((mx - 0.65) / 0.35, 0.0, 1.0) * smoothstep(0.45, 0.80, sat);
    float totalGain = specGain + VIVID_LIFT * vividT * vividT;

    return vec4(c * totalGain, orig.a);
}
