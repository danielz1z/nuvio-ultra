// Work in SDR video space before scaling, display mapping, subtitles and grain.
// Four bilinear samples cover a 4x4 block. Diffuse only the highlight mask,
// never the drawing. A soft knee favors lamps over pale skin.
//!DESC Nuvio Kai - highlight mask
//!HOOK MAIN
//!BIND HOOKED
//!SAVE KAILIGHT
//!WIDTH HOOKED.w 4 /
//!HEIGHT HOOKED.h 4 /
//!COMPONENTS 1

float lightAt(vec2 offset) {
    vec3 c = HOOKED_texOff(offset).rgb;
    float y = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float peak = max(c.r, max(c.g, c.b));
    float k = smoothstep(0.48, 0.96, mix(y, peak, 0.28));
    return k * (0.35 + 0.65 * k);
}

vec4 hook() {
    float mask = lightAt(vec2(-1, -1)) + lightAt(vec2(1, -1))
               + lightAt(vec2(-1,  1)) + lightAt(vec2(1,  1));
    return vec4(mask * 0.25, 0.0, 0.0, 1.0);
}

//!DESC Nuvio Kai - horizontal light spread
//!HOOK MAIN
//!BIND KAILIGHT
//!SAVE KAIH
//!WIDTH KAILIGHT.w
//!HEIGHT KAILIGHT.h
//!COMPONENTS 1

vec4 hook() {
    float sum = 0.0;
    float weight = 0.0;
    float sigma = max(1.4, KAILIGHT_size.y * 0.013);
    for (int i = -12; i <= 12; i++) {
        float d = float(i);
        float w = exp(-0.5 * d * d / (sigma * sigma));
        sum += KAILIGHT_texOff(vec2(d, 0)).r * w;
        weight += w;
    }
    return vec4(sum / weight, 0.0, 0.0, 1.0);
}

//!DESC Nuvio Kai - vertical light spread
//!HOOK MAIN
//!BIND KAIH
//!SAVE KAISOFT
//!WIDTH KAIH.w
//!HEIGHT KAIH.h
//!COMPONENTS 1

vec4 hook() {
    float sum = 0.0;
    float weight = 0.0;
    float sigma = max(1.4, KAIH_size.y * 0.013);
    for (int i = -12; i <= 12; i++) {
        float d = float(i);
        float w = exp(-0.5 * d * d / (sigma * sigma));
        sum += KAIH_texOff(vec2(0, d)).r * w;
        weight += w;
    }
    return vec4(sum / weight, 0.0, 0.0, 1.0);
}

//!DESC Nuvio Kai - light wrap
//!HOOK MAIN
//!BIND HOOKED
//!BIND KAISOFT

vec4 hook() {
    vec4 src = HOOKED_tex(HOOKED_pos);
    float y = dot(src.rgb, vec3(0.2126, 0.7152, 0.0722));
    float peak = max(src.r, max(src.g, src.b));
    float k = smoothstep(0.48, 0.96, mix(y, peak, 0.28));
    // Subtract the pixel's own light. Flat paint, white cores and black ink
    // retain their original values. Equal RGB lift avoids a color cast.
    float wrap = max(KAISOFT_tex(KAISOFT_pos).r - k * (0.35 + 0.65 * k), 0.0);
    // Keep fine lines dark even when they cross a lit cheek or window.
    vec2 d = max(1.0, HOOKED_size.y / 1080.0) * HOOKED_pt;
    vec3 left = HOOKED_tex(HOOKED_pos - vec2(d.x, 0)).rgb;
    vec3 right = HOOKED_tex(HOOKED_pos + vec2(d.x, 0)).rgb;
    vec3 above = HOOKED_tex(HOOKED_pos - vec2(0, d.y)).rgb;
    vec3 below = HOOKED_tex(HOOKED_pos + vec2(0, d.y)).rgb;
    vec3 mean = (left + right + above + below) * 0.25;
    float localY = dot(mean, vec3(0.2126, 0.7152, 0.0722));
    float ink = smoothstep(0.015, 0.090, localY - y);
    float headroom = max(1.0 - peak, 0.0);
    float lift = 0.37 * wrap * (1.0 - ink) * smoothstep(0.055, 0.30, y) * headroom;
    // Smooth small fluctuations in flat fills only. A channel edge in any
    // direction protects the entire pixel, including thin colored strokes.
    vec3 span = max(max(abs(left - src.rgb), abs(right - src.rgb)),
                    max(abs(above - src.rgb), abs(below - src.rgb)));
    float flatWeight = 1.0 - smoothstep(0.008, 0.032, max(span.r, max(span.g, span.b)));
    vec3 fill = mix(src.rgb, mean, 0.52 * flatWeight);
    return vec4(fill + vec3(lift), src.a);
}
