// MIT License - Per-pixel before/after wipe comparator for mpv (libplacebo / gpu-next)
// Captures the raw MAIN frame before enhancement shaders run, then composites
// enhanced (left of split_x) vs. raw (right of split_x) in OUTPUT.

//!DESC Capture-Raw-Frame
//!HOOK MAIN
//!BIND HOOKED
//!SAVE RAW_FRAME
//!COMPONENTS 4
vec4 hook() {
    return HOOKED_tex(HOOKED_pos);
}

//!DESC Split-Wipe-Composite
//!HOOK OUTPUT
//!BIND HOOKED
//!BIND RAW_FRAME
//!PARAM split_x
//!TYPE float
//!MINIMUM 0.0
//!MAXIMUM 1.0
1.0
vec4 hook() {
    if (HOOKED_pos.x <= split_x) {
        return HOOKED_tex(HOOKED_pos);
    }
    return RAW_FRAME_tex(RAW_FRAME_pos);
}
