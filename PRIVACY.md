# Nuvio Ultra Privacy Policy

Last updated: December 8, 2026

Nuvio Ultra is a free, open-source Windows desktop media player and watch-library client. Nuvio Ultra does not operate its own tracking, advertising, or analytics servers, and we do not sell or collect personal data.

## Data Stored Locally on Your Device

Your app settings, playback preferences, watch progress cache, provider tokens, and optional downloaded AI upscaling models are stored locally on your Windows PC inside:

- `%APPDATA%\NuvioUltra`
- `%LOCALAPPDATA%\NuvioUltra`

This local data stays on your device unless you choose to sign in to a sync or tracking service.

## Optional Third-Party Services You Connect

Nuvio Ultra only sends network requests to third-party services that you explicitly use or sign in to:

- **Trakt (`api.trakt.tv`):** If you choose to connect your Trakt account via Device Code sign-in, Nuvio Ultra exchanges your device code directly with Trakt to obtain OAuth access and refresh tokens, which are stored locally on your machine. Those tokens are used solely to read and update your Trakt watch history, library, progress, and playback scrobbles. You can disconnect and revoke access at any time from Nuvio Ultra Settings or from your Trakt account's Connected Apps page.
- **Nuvio Sync (`api.nuvio.tv`) or Custom Sync Server:** Used only if you sign in to sync your Nuvio profile, settings, and watch progress across devices.
- **Metadata & Optional Trackers (TMDB, Simkl, MDBList):** Contacted only when fetching movie/show metadata or when you connect those accounts in Settings.
- **AI Upscaling Engine Downloads:** When you click **Install AI Upscaling Engine**, Nuvio Ultra downloads pinned open-source runtime files and ONNX models directly from GitHub (`the-database/animejanai-inference`, `the-database/mpv-AnimeJaNai`) and NVIDIA's CUDA redistributable CDN, verifying each file's SHA-256 checksum locally.
- **App Updates:** Checks GitHub Releases (`danielz1z/nuvio-ultra`) for newer Windows installers.

Each third-party service you connect is governed by its own privacy policy.

## Deleting Your Data

You can disconnect Trakt or any other linked service inside **Settings** at any time. To remove all local application data and caches from your PC, uninstall Nuvio Ultra and delete `%APPDATA%\NuvioUltra` and `%LOCALAPPDATA%\NuvioUltra`.

## Contact

For questions or privacy requests, please open an issue on [github.com/danielz1z/nuvio-ultra](https://github.com/danielz1z/nuvio-ultra/issues).
