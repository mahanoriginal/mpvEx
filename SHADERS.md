# Video Enhancement Shaders

This local-first fork of `mpvEx` relies strictly on `libmpv`'s GPU GLSL shader pipeline for real-time video enhancement (no heavy on-device ML runtime).

## 1. Bundled Shaders (Ready Out of the Box)
All files in `app/src/main/assets/shaders/` are extracted atomically on first launch (and automatically refreshed on app version upgrades) to:
```
<app-private-storage>/files/shaders/
```

### Anime Category
- **Anime4K Fast (Mode A · S):** `Anime4K_Clamp_Highlights.glsl`, `Anime4K_Restore_CNN_S.glsl`, `Anime4K_Upscale_CNN_x2_S.glsl`, `Anime4K_AutoDownscalePre_x2.glsl`
- **Anime4K Balanced (Mode B · M):** `Movie_Deband.glsl`, `Anime4K_Clamp_Highlights.glsl`, `Anime4K_Restore_CNN_Soft_M.glsl`, `Anime4K_Upscale_CNN_x2_M.glsl`, `Anime4K_AutoDownscalePre_x2.glsl`
- **Anime4K High (Mode A+ · L):** `Movie_Deband.glsl`, `Anime4K_Clamp_Highlights.glsl`, `Anime4K_Restore_CNN_L.glsl`, `Anime4K_Upscale_CNN_x2_L.glsl`, `Anime4K_AutoDownscalePre_x2.glsl`
- **Anime4K Denoise (Mode C · M):** `Anime4K_Clamp_Highlights.glsl`, `Anime4K_Upscale_Denoise_CNN_x2_M.glsl`, `Anime4K_AutoDownscalePre_x2.glsl`, `Anime4K_Upscale_CNN_x2_M.glsl`

### Movies / Live-Action Category
- **Cinema Adaptive Sharpen:** `Movie_AdaptiveSharpen.glsl`
- **Cinema Deband + Sharpen:** `Movie_Deband.glsl`, `Movie_AdaptiveSharpen.glsl`

### Per-Pixel Comparison Hook
- **Split-Wipe Comparator:** `Compare_SplitWipe.glsl` (used automatically during the in-player **AI** toggle wipe when running `vo=gpu-next`, then stripped once the wipe finishes so steady-state playback has zero extra texture overhead).

## 2. Optional External Movie Shaders (Not Bundled)
Due to upstream weight sizes and separate distribution licensing, neural live-action upscalers are not bundled directly in the APK. The **Cinema SuperRes (FSRCNNX + KrigBilateral)** and **Cinema SSimSuperRes** presets detect them automatically once imported:

| Shader | Upstream Source URL | Target Filename |
| --- | --- | --- |
| **FSRCNNX (x2 8-0-4-1)** | `https://github.com/igv/FSRCNN-TensorFlow/releases` | `FSRCNNX_x2_8-0-4-1.glsl` |
| **KrigBilateral** | `https://gist.github.com/igv/a015fc885d5c22e6891820ad89555637` | `KrigBilateral.glsl` |
| **SSimSuperRes** | `https://gist.github.com/igv/2364ffa6e81540f29cb7ab4c9bc05b6b` | `SSimSuperRes.glsl` |

### Manual Import Steps
1. Download the desired `.glsl` file(s) from the official upstream URLs above onto your Android device.
2. Open **Settings → Enhancer Presets** inside the app and tap **Import .glsl Shader**, selecting the downloaded file. The app copies it into `filesDir/shaders/` with its original filename.
3. Alternatively, copy via ADB (debug builds):
   ```bash
   adb push FSRCNNX_x2_8-0-4-1.glsl /sdcard/Download/
   ```
   and import via the in-app **Import .glsl Shader** button.
4. Select the preset as your **Default Enhancer** and tap **AI** in the video player overlay.
