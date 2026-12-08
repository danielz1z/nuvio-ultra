// Post-polish subtle monochrome static film grain for Nuvio Ultra.
// Hooks OUTPUT so grain runs AFTER denoising, CNN restore, line thinning, and edge darkening —
// never feeding static noise into pre-upscale or MAIN sharpening passes.
//!DESC Nuvio-StaticGrain-Output
//!HOOK OUTPUT
//!BIND HOOKED

#define STRENGTH 24.0

float mod289(float x)  { return x - floor(x / 289.0) * 289.0; }
float permute(float x) { return mod289((34.0 * x + 1.0) * x); }
float rand(float x)    { return fract(x / 41.0); }

vec4 hook() {
    vec2 px = floor(HOOKED_pos * HOOKED_size);
    float h = permute(permute(px.x + 1.0) + px.y + 1.0);
    float n = (rand(h) - 0.5) * (STRENGTH / 8192.0);
    vec4 c = HOOKED_tex(HOOKED_pos);
    return vec4(clamp(c.rgb + vec3(n), vec3(0.0), vec3(1.0)), c.a);
}
