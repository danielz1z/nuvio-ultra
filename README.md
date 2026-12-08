# Nuvio Ultra

Nuvio Ultra is a free, open-source Windows x64 fork of [Nuvio Desktop](https://github.com/NuvioMedia/NuvioDesktop) built for high-end anime and movie playback, integrating [AnimeJaNai 3.13.0](https://github.com/the-database/mpv-AnimeJaNai) neural upscaling, TemporalFix, RIFE frame interpolation, clean 4K/6K shaders, and OLED HDR calibration directly into Nuvio's embedded player.

## Features

- **Real-Time 4K/6K GPU Upscaling & RIFE Interpolation:** Powered by `libaji` (`v0.35.1`) and the AnimeJaNai `libmpv` fork on NVIDIA RTX 20/30/40/50 GPUs (automatic FP8 on RTX 50-series, FP16 on RTX 20/30/40, and clean standard playback on non-NVIDIA GPUs).
- **One-Click AI Engine Setup:** Install the inference runtime, CUDA libraries, neural upscaling models, and RIFE v4.26 Heavy directly from Settings or the in-player Video & AI drawer with automatic SHA-256 verification.
- **5 Calibrated Look Presets:** Switch instantly during playback (`Ctrl+Shift+1`–`5`), toggle live Original A/B bypass (`Ctrl+Shift+0`), or view the live telemetry HUD (`Ctrl+Shift+J`):
  - **Ultra Remaster** *(Recommended)* — Sharp 4K AI with clean denoise, crisp linework, and Cinema contrast. Best all-rounder for older and newer anime.
  - **Precision 4K** *(Zero Blur)* — Sharp 4K AI with zero smoothing so fine modern textures and grain stay untouched.
  - **6K Restore** *(6K · 24p)* — Supersamples soft older releases to 6K, then downscales to 4K for ultra-clean lines.
  - **Reference** *(Studio)* — Natural 4K AI only, keeping original line weight and studio colors untouched.
  - **Anime4K Shaders** *(GPU Only)* — Classic 11-pass Anime4K GPU shader stack with no AI upscaler — lighter, and works on any GPU.
- **Flexible Mix & Match:** Pair any preset with **Native (24)**, **Cinema (48)**, **Smooth (60)**, or **Ultra (120)** motion, fine-tune **AI Only / Clean + Lines / Lines Only / Anime4K** shaders, and pick **Reference / Cinema / Deep Contrast / Vivid OLED** color looks.
- **Watch Tracking & Sync:** Supports Official Nuvio Sync out of the box (plus optional Custom Server support) along with Trakt watch history, library, progress, and playback scrobble sync via Device Code sign-in.
- **Side-by-Side Install:** Uses separate Windows app identity and data folders (`%APPDATA%\NuvioUltra`, `%LOCALAPPDATA%\NuvioUltra`) so it installs cleanly alongside stock Nuvio Desktop.

## Download & Install

Grab the latest Windows x64 `.msi` installer from [GitHub Releases](https://github.com/danielz1z/nuvio-ultra/releases).

After installing:
1. Launch **Nuvio Ultra** and sign in to your Nuvio account (or optionally connect Trakt in Settings).
2. Open **Settings → Video Enhancement** (or click the **Video & AI** icon in the player) and click **Install AI Upscaling Engine** if you have an NVIDIA RTX GPU.

## In-Player Shortcuts

- `Ctrl+Shift+1` – `Ctrl+Shift+5`: Instant Look Preset switch
- `Ctrl+Shift+0`: Live Pure Reference A/B compare toggle
- `Ctrl+Shift+J`: Live Telemetry Stats HUD overlay

## Build from Source (Windows x64)

Requirements: JDK 25, Visual Studio C++ Build Tools (MSVC), and the `Microsoft.Web.WebView2` NuGet package.

```powershell
# 1. Stage the SHA-256-verified AnimeJaNai libmpv-2.dll fork
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\windows\fetch-animejanai-runtime.ps1 -LibmpvOnly

# 2. Run locally or package a clean Windows MSI
.\gradlew.bat :composeApp:run
.\gradlew.bat :composeApp:packageReleaseMsi "-Pnuvio.cleanReleaseBuild=true" "-Pcompose.desktop.packaging.checkJdkVendor=false" --no-configuration-cache
```

## Trakt Notice

Nuvio Ultra uses Trakt but is not endorsed or certified by Trakt.

## Privacy Policy

See [PRIVACY.md](./PRIVACY.md).

## Credits & License

- Built on [NuvioMedia/NuvioDesktop](https://github.com/NuvioMedia/NuvioDesktop)
- Neural upscaling, TemporalFix, RIFE, and mpv fork by [the-database/mpv-AnimeJaNai](https://github.com/the-database/mpv-AnimeJaNai)
- Shader building blocks based on [Anime4K](https://github.com/bloc97/Anime4K) and community mpv shaders

Licensed under the [GNU General Public License v3.0](./LICENSE).
