// MIT License - 4K/6K-scaled Anime4K Clamp Highlights for Nuvio Ultra.
//!DESC Nuvio-Clamp-Highlights-X
//!HOOK MAIN
//!BIND HOOKED
//!SAVE STATSMAX
//!COMPONENTS 1

float get_luma(vec4 rgba) {
    return dot(vec4(0.299, 0.587, 0.114, 0.0), rgba);
}

vec4 hook() {
    int kh = clamp(int(round(2.0 * float(HOOKED_size.y) / 1080.0)), 2, 6);
    float gmax = 0.0;
    for (int i = -kh; i <= kh; i++) {
        float g = get_luma(MAIN_texOff(vec2(float(i), 0.0)));
        gmax = max(g, gmax);
    }
    return vec4(gmax, 0.0, 0.0, 0.0);
}

//!DESC Nuvio-Clamp-Highlights-Y
//!HOOK MAIN
//!BIND HOOKED
//!BIND STATSMAX
//!SAVE STATSMAX
//!COMPONENTS 1

vec4 hook() {
    int kh = clamp(int(round(2.0 * float(HOOKED_size.y) / 1080.0)), 2, 6);
    float gmax = 0.0;
    for (int i = -kh; i <= kh; i++) {
        float g = STATSMAX_texOff(vec2(0.0, float(i))).x;
        gmax = max(g, gmax);
    }
    return vec4(gmax, 0.0, 0.0, 0.0);
}

//!DESC Nuvio-Clamp-Highlights-Apply
//!HOOK PREKERNEL
//!BIND HOOKED
//!BIND STATSMAX

float get_luma(vec4 rgba) {
    return dot(vec4(0.299, 0.587, 0.114, 0.0), rgba);
}

vec4 hook() {
    vec4 c = HOOKED_tex(HOOKED_pos);
    float current_luma = get_luma(c);
    float new_luma = min(current_luma, STATSMAX_tex(HOOKED_pos).x);
    return vec4(c.rgb - (current_luma - new_luma), c.a);
}
