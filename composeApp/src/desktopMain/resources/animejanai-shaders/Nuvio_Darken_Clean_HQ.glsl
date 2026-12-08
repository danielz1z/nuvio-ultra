// MIT License - Edge-gated + noise-deadzoned line darkening for Nuvio Ultra (zero darkening on flat skin).
//!DESC Nuvio-Darken-Clean-HQ-Luma
//!HOOK MAIN
//!BIND HOOKED
//!SAVE LINELUMA
//!COMPONENTS 1

float get_luma(vec4 rgba) {
    return dot(vec4(0.299, 0.587, 0.114, 0.0), rgba);
}

vec4 hook() {
    return vec4(get_luma(HOOKED_tex(HOOKED_pos)), 0.0, 0.0, 0.0);
}

//!DESC Nuvio-Darken-Clean-HQ-Difference-X
//!HOOK MAIN
//!BIND HOOKED
//!BIND LINELUMA
//!SAVE LINEKERNEL
//!COMPONENTS 1

#define SPATIAL_SIGMA clamp(1.0 * float(HOOKED_size.y) / 1080.0, 1.0, 3.0)
#define KERNELSIZE (max(int(ceil(SPATIAL_SIGMA * 2.0)), 1) * 2 + 1)
#define KERNELHALFSIZE (int(KERNELSIZE/2))

float gaussian(float x, float s) {
    float scaled = x / s;
    return exp(-0.5 * scaled * scaled);
}

vec4 hook() {
    float g = 0.0;
    float gn = 0.0;
    for (int i = 0; i < KERNELSIZE; i++) {
        float di = float(i - KERNELHALFSIZE);
        float gf = gaussian(di, SPATIAL_SIGMA);
        g += LINELUMA_texOff(vec2(di, 0.0)).x * gf;
        gn += gf;
    }
    return vec4(g / gn, 0.0, 0.0, 0.0);
}

//!DESC Nuvio-Darken-Clean-HQ-Difference-Y
//!HOOK MAIN
//!BIND HOOKED
//!BIND LINELUMA
//!BIND LINEKERNEL
//!SAVE LINEKERNEL
//!COMPONENTS 1

#define SPATIAL_SIGMA clamp(1.0 * float(HOOKED_size.y) / 1080.0, 1.0, 3.0)
#define KERNELSIZE (max(int(ceil(SPATIAL_SIGMA * 2.0)), 1) * 2 + 1)
#define KERNELHALFSIZE (int(KERNELSIZE/2))

float gaussian(float x, float s) {
    float scaled = x / s;
    return exp(-0.5 * scaled * scaled);
}

vec4 hook() {
    float g = 0.0;
    float gn = 0.0;
    for (int i = 0; i < KERNELSIZE; i++) {
        float di = float(i - KERNELHALFSIZE);
        float gf = gaussian(di, SPATIAL_SIGMA);
        g += LINEKERNEL_texOff(vec2(0.0, di)).x * gf;
        gn += gf;
    }
    float blur = g / gn;
    float diff = LINELUMA_tex(HOOKED_pos).x - blur;
    // Deadzone suppresses low-amplitude noise troughs completely
    float dead = min(diff + 0.018, 0.0);
    // Resolution-scaled Sobel gradient mask: 0.0 on flat skin, 1.0 on coherent ink outlines
    float step_px = max(round(float(HOOKED_size.y) / 1080.0), 1.0);
    float tl = LINELUMA_texOff(vec2(-step_px, -step_px)).x;
    float tc = LINELUMA_texOff(vec2(0.0, -step_px)).x;
    float tr = LINELUMA_texOff(vec2(step_px, -step_px)).x;
    float ml = LINELUMA_texOff(vec2(-step_px, 0.0)).x;
    float mr = LINELUMA_texOff(vec2(step_px, 0.0)).x;
    float bl = LINELUMA_texOff(vec2(-step_px, step_px)).x;
    float bc = LINELUMA_texOff(vec2(0.0, step_px)).x;
    float br = LINELUMA_texOff(vec2(step_px, step_px)).x;
    float gx = (-tl - 2.0*ml - bl + tr + 2.0*mr + br) * 0.25;
    float gy = (-tl - 2.0*tc - tr + bl + 2.0*bc + br) * 0.25;
    float grad = sqrt(gx*gx + gy*gy);
    float mask = smoothstep(0.045, 0.130, grad);
    return vec4(dead * mask, 0.0, 0.0, 0.0);
}

//!DESC Nuvio-Darken-Clean-HQ-Gaussian-X
//!HOOK MAIN
//!BIND HOOKED
//!BIND LINEKERNEL
//!SAVE LINEKERNEL
//!COMPONENTS 1

#define SPATIAL_SIGMA clamp(1.0 * float(HOOKED_size.y) / 1080.0, 1.0, 3.0)
#define KERNELSIZE (max(int(ceil(SPATIAL_SIGMA * 2.0)), 1) * 2 + 1)
#define KERNELHALFSIZE (int(KERNELSIZE/2))

float gaussian(float x, float s) {
    float scaled = x / s;
    return exp(-0.5 * scaled * scaled);
}

vec4 hook() {
    float g = 0.0;
    float gn = 0.0;
    for (int i = 0; i < KERNELSIZE; i++) {
        float di = float(i - KERNELHALFSIZE);
        float gf = gaussian(di, SPATIAL_SIGMA);
        g += LINEKERNEL_texOff(vec2(di, 0.0)).x * gf;
        gn += gf;
    }
    return vec4(g / gn, 0.0, 0.0, 0.0);
}

//!DESC Nuvio-Darken-Clean-HQ-Gaussian-Y
//!HOOK MAIN
//!BIND HOOKED
//!BIND LINEKERNEL

#define SPATIAL_SIGMA clamp(1.0 * float(HOOKED_size.y) / 1080.0, 1.0, 3.0)
#define KERNELSIZE (max(int(ceil(SPATIAL_SIGMA * 2.0)), 1) * 2 + 1)
#define KERNELHALFSIZE (int(KERNELSIZE/2))
#define STRENGTH 0.55

float gaussian(float x, float s) {
    float scaled = x / s;
    return exp(-0.5 * scaled * scaled);
}

vec4 hook() {
    float g = 0.0;
    float gn = 0.0;
    for (int i = 0; i < KERNELSIZE; i++) {
        float di = float(i - KERNELHALFSIZE);
        float gf = gaussian(di, SPATIAL_SIGMA);
        g += LINEKERNEL_texOff(vec2(0.0, di)).x * gf;
        gn += gf;
    }
    vec4 c = HOOKED_tex(HOOKED_pos);
    return vec4(max(c.rgb + ((g / gn) * STRENGTH), vec3(0.0)), c.a);
}
