<div align="center">
  <img src="assets/banner.png" alt="Neko Music Banner" width="100%"/>
  <p><b>A modern, ad-free Android music streaming client built natively with Kotlin and Jetpack Compose.</b></p>
</div>

<p align="center">
  <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/Kotlin-2.0-7F52FF.svg?style=flat&logo=kotlin&logoColor=white" alt="Kotlin"></a>
  <a href="https://developer.android.com/jetpack/compose"><img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4.svg?style=flat&logo=android&logoColor=white" alt="Compose"></a>
  <a href="https://developer.android.com/media/media3"><img src="https://img.shields.io/badge/AndroidX-Media3%20ExoPlayer-3DDC84.svg?style=flat&logo=android&logoColor=white" alt="Media3"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-blue.svg?style=flat" alt="GPL-3.0 License"></a>
  <br />
  <a href="https://github.com/PurveshShinde/Neko-Music/releases"><img src="https://img.shields.io/github/downloads/PurveshShinde/Neko-Music/total?style=flat&logo=github&label=Total%20Downloads&color=10B981&labelColor=1F2937&cacheSeconds=300" alt="Total Downloads"></a>
  <a href="https://github.com/PurveshShinde/Neko-Music/releases"><img src="https://img.shields.io/github/downloads/PurveshShinde/Neko-Music/latest/total?style=flat&logo=github&label=Latest%20Downloads&color=0EA5E9&labelColor=1F2937&cacheSeconds=300" alt="Latest Downloads"></a>
  <a href="https://buymeacoffee.com/purvesh.dev"><img src="https://img.shields.io/badge/Buy_Me_A_Coffee-FFDD00?style=flat&logo=buy-me-a-coffee&logoColor=black" alt="Buy Me A Coffee"></a>
</p>

---

## Overview

**Neko Music** is an ad-free, open-source Android music streaming client engineered for audiophiles, enthusiasts, and users who value privacy and design.

Operating directly with YouTube Music via the InnerTube API, Neko Music provides uninterrupted, high-fidelity audio streaming without advertisements, proprietary tracking, or background telemetry. The app features native Bit-Perfect USB DAC audio output, multi-source synchronized lyrics, a responsive parametric equalizer, and an immersive Material 3 user interface with full AMOLED dark mode.

---

## Download & Installation

<p align="center">
  <a href="https://github.com/PurveshShinde/Neko-Music/releases/latest/download/NekoMusic_Universal.apk">
    <img src="https://img.shields.io/badge/Direct_Download-Universal_APK-2ea44f?style=for-the-badge&logo=android&logoColor=white" alt="Direct Download Universal APK" />
  </a>
  &nbsp;&nbsp;
  <a href="https://github.com/PurveshShinde/Neko-Music/releases/latest/download/NekoMusic_ARM64.apk">
    <img src="https://img.shields.io/badge/Direct_Download-ARM64_APK-blue?style=for-the-badge&logo=android&logoColor=white" alt="Direct Download ARM64 APK" />
  </a>
  <br />
  <a href="https://github.com/PurveshShinde/Neko-Music/releases/latest">
    <img src="https://img.shields.io/badge/All_Releases-GitHub-24292e?style=for-the-badge&logo=github&logoColor=white" alt="All Releases" />
  </a>
</p>

> 💡 **Which one should you download?**
>
> - **Universal APK** *(56.1 MB)*: Works on **any** Android device (ARM64, ARMv7, x86, x86_64), including older smartphones, emulators, and Android TV boxes. Choose this if you are unsure which processor your device uses!
> - **ARM64 APK** *(Recommended, 25.6 MB)*: Optimized for all modern 64-bit Android phones and tablets (e.g., Samsung Galaxy S/A series, Google Pixel, Xiaomi, OnePlus, Nothing Phone). Smaller download size with native 64-bit performance.
>
> All releases are also available on the **[GitHub Releases](https://github.com/PurveshShinde/Neko-Music/releases/latest)** page. For prerequisites, SDK/NDK configuration, signing keys, and building from source, see **[SETUP.md](SETUP.md)** and **[CONTRIBUTING.md](CONTRIBUTING.md)**.

---

## Table of Contents

- [Overview](#overview)
- [Download & Installation](#download--installation)
- [Screenshots](#screenshots)
- [Features](#features)
- [Audio Extensions](#audio-extensions)
- [Architecture](#architecture)
- [Documentation](#documentation)
- [Contributors](#contributors)
- [Developer & Support](#developer--support)
- [License & Credits](#license--credits)
- [Disclaimer](#disclaimer)

---

## Screenshots

<div align="left">
  <table style="margin: 0 auto; border-collapse: collapse;">
    <tr>
      <td align="center" style="padding: 15px; border: none;">
        <b>Home Screen</b><br><br>
        <img src="Screenshots/Home.png" alt="Home Screen" width="220" style="border-radius: 12px; box-shadow: 0 8px 16px rgba(0,0,0,0.2);"/>
      </td>
      <td align="center" style="padding: 15px; border: none;">
        <b>Search &amp; Explore</b><br><br>
        <img src="Screenshots/search%20page.png" alt="Search &amp; Explore" width="220" style="border-radius: 12px; box-shadow: 0 8px 16px rgba(0,0,0,0.2);"/>
      </td>
      <td align="center" style="padding: 15px; border: none;">
        <b>Music Library</b><br><br>
        <img src="Screenshots/library.png" alt="Music Library" width="220" style="border-radius: 12px; box-shadow: 0 8px 16px rgba(0,0,0,0.2);"/>
      </td>
    </tr>
    <tr>
      <td align="center" style="padding: 15px; border: none;">
        <b>Material Player</b><br><br>
        <img src="Screenshots/Material%20you%20music%20page.png" alt="Material Player" width="220" style="border-radius: 12px; box-shadow: 0 8px 16px rgba(0,0,0,0.2);"/>
      </td>
      <td align="center" style="padding: 15px; border: none;">
        <b>Synchronized Lyrics</b><br><br>
        <img src="Screenshots/lyrics.png" alt="Synchronized Lyrics" width="220" style="border-radius: 12px; box-shadow: 0 8px 16px rgba(0,0,0,0.2);"/>
      </td>
      <td align="center" style="padding: 15px; border: none;">
        <b>Apple Style Player</b><br><br>
        <img src="Screenshots/Apple%20inspired%20music%20page.png" alt="Apple Style Player" width="220" style="border-radius: 12px; box-shadow: 0 8px 16px rgba(0,0,0,0.2);"/>
      </td>
    </tr>
  </table>
</div>

---

## Features

<details>
<summary><b>Streaming &amp; Playback</b></summary>
<br>

- **Ad-Free Streaming** — Direct audio streaming from YouTube Music without advertisements or sponsored interruptions.
- **Background Playback** — Continuous playback with screen off or while multitasking using AndroidX Media3 ExoPlayer.
- **Offline Mode &amp; Caching** — Download songs, albums, and playlists for offline playback via the built-in download manager.
- **Gapless Playback &amp; Crossfade** — Configurable crossfade durations and gapless audio track transitions.
- **Audio &amp; Video Mode Switching** — Toggle seamlessly between audio-only streams and companion video playback.
- **Smart Queue Management** — Dynamic queue insertion, playlist mixing, and persistent queue state across app launches.
- **Dedicated Podcasts Section** — Browse, follow, and stream podcasts and episodes with personalized recommendations.
</details>

<details>
<summary><b>Audio Engine &amp; DSP</b></summary>
<br>

- **Bit-Perfect USB DAC Output** — Native C++ JNI bridge and USB Host audio driver (`:usbaudio`) that bypasses the standard Android OS 48 kHz audio resampler for bit-perfect output.
- **Parametric Equalizer** — 10-band equalizer with fine-grained frequency, gain, and bandwidth control (`:audio-dsp`, `:dsp-core`).
- **Audio DSP Processing** — Integrated bass boost, virtualizer, and loudness normalization.
- **Bluetooth Telemetry &amp; Codec Badging** — Real-time audio pipeline badges for active codecs, bit depth, and sample rates.
</details>

<details>
<summary><b>Lyrics &amp; Visuals</b></summary>
<br>

- **Multi-Source Synced Lyrics** — Fallback aggregation across LRCLIB, KuGou, BetterLyrics, SimpMusic, YouLyPlus, Paxsenix, and Unison.
- **Syllable-Level Synchronization** — Word-by-word synchronized lyric rendering.
- **AI Lyrics Translation** — In-app translation for foreign language lyrics using user-provided API keys (OpenRouter, DeepL, or Mistral AI).
- **Animated Video Canvas** — Looping canvas video support for compatible tracks via Apple Music Canvas integration.
</details>

<details>
<summary><b>User Interface &amp; Customization</b></summary>
<br>

- **True AMOLED Dark Mode** — Pitch-black surfaces (`#000000`) optimized for battery efficiency on OLED displays.
- **Liquid Glass Aesthetic** — Modern glassmorphism, customizable blur backdrops, and squircle corner geometry.
- **Dynamic Monet Theming** — Theme accent colors adapt dynamically to current track album artwork.
- **Glance Home Screen Widgets** — Multiple widget styles including Modern Flow, Vinyl Turntable, and Compact Glow.
- **Customizable Layouts** — Adjustable player styles (Material 3 and Apple-inspired), thumbnail visibility, and UI density.
- **Music Flow, Ambient Mode & Replay** — Full-screen Music Flow discovery, Ambient Mode, and personalized Year in Music (Replay) stats.
</details>

<details>
<summary><b>Integrations &amp; Media Management</b></summary>
<br>

- **Spotify Playlist Mirroring** — Connect Spotify to browse and import public and private playlists directly into Neko Music.
- **Listen Together** — Synchronized real-time playback sessions with friends over WebSockets.
- **Last.fm Scrobbling** — Automatic track scrobbling and now-playing status updates.
- **Discord Rich Presence** — Displays currently playing track, artist, and playback progress on Discord.
- **Local Audio Indexing** — Scan, index, and organize local device music alongside streaming catalogs.
- **AI Playlist Generation & Taste Mix** — Generate personalized playlists and Taste Mixes from your local listening profile and prompts.
- **Self-Hosted Media Servers** — Connect and stream from Jellyfin and Navidrome servers.
</details>

---

## Audio Extensions

Neko Music includes native client support for self-hosted audio extension servers, enabling higher-fidelity playback streams:

- **320 kbps Audio Extension**: Streams high-bitrate 320 kbps MP3/AAC audio before falling back to YouTube Music.
- **Lossless Audio Extension**: Streams studio-master lossless FLAC and ALAC audio (up to 24-bit / 192 kHz) with direct bit-perfect DAC pass-through.

### How to Configure an Extension Server:
1. Open Neko Music and navigate to **Settings** &rarr; **Extensions**.
2. Tap **Add Custom Server**, specify a name, and enter your deployed server URL.
3. Toggle **Prefer Extension Audio** to **ON** to prioritize extension audio sources over standard streaming.

---

## Architecture

Neko Music is built on a clean, modular multi-project Gradle architecture:

| Module | Description |
| :--- | :--- |
| **`:app`** | Main entry point, Jetpack Compose UI screens, ViewModels, navigation, and dependency injection |
| **`:core`** | Room SQLite database (`InternalDatabase`), schema migrations, DataStore, and shared utilities |
| **`:domain`** | Pure Kotlin domain models, business logic interfaces, and contracts |
| **`:playback`** | Media3 ExoPlayer service (`MusicService`), notification management, queue control, and downloads |
| **`:innertube`** | YouTube Music InnerTube client (stream resolution, search, playlists, albums, and artist info) |
| **`:lyrics`** | Synchronized lyrics engine with fallback chain across 6+ providers and AI translation |
| **`:usbaudio`** | Native C++ JNI bridge and USB Host driver for Bit-Perfect DAC output |
| **`:audio-dsp`** | Equalizer engine, parametric EQ, and digital signal processing (`:dsp-core`) |
| **`:canvas`** / **`:applecanvas`** | Animated video canvas playback engine and providers |
| **`:metadata`** | Metadata enrichment from Spotify, MusicBrainz, and Last.fm |

---

## Documentation

| Document | Purpose |
| :--- | :--- |
| **[SETUP.md](SETUP.md)** | Environment setup, SDK/NDK configuration, signing keys, and build instructions |
| **[DESIGN.md](DESIGN.md)** | Jetpack Compose guidelines, Material 3 theming tokens, and Liquid Glass specs |
| **[CONTRIBUTING.md](CONTRIBUTING.md)** | Contribution standards, code style, git workflow, and pull request procedures |
| **[CREDITS.md](CREDITS.md)** | Upstream lineage, copyright notices, and third-party dependency licenses |
| **[PRIVACY_POLICY.md](PRIVACY_POLICY.md)** | Privacy guarantees, zero-telemetry commitment, and permissions policy |
| **[SECURITY.md](SECURITY.md)** | Security vulnerability reporting guidelines |
| **[CHANGELOG.md](CHANGELOG.md)** | Release notes and version history |
| **[LICENSE](LICENSE)** | GNU General Public License v3.0 text |

---

## Contributors

<!-- readme: contributors -start -->
<table>
<tr><td align="center"><a href="https://github.com/PurveshShinde"><img src="https://avatars.githubusercontent.com/u/134372658?v=4" width="60" height="60" style="border-radius: 50%;" /></a></td></tr>
</table>
<!-- readme: contributors -end -->

---

## Developer

<div align="center">

<a href="https://github.com/PurveshShinde">
  <img src="https://wsrv.nl/?url=github.com/PurveshShinde.png&w=240&h=240&mask=circle&fit=cover" width="100" height="100" alt="Purvesh Shinde" style="border-radius: 50%;" />
</a>

### **[Purvesh Shinde](https://github.com/PurveshShinde)**
*Lead Developer & Maintainer*

<p>
  <a href="https://purveshshinde.vercel.app">Portfolio</a> • 
  <a href="https://github.com/PurveshShinde">GitHub</a>
</p>

</div>

---

## License & Credits

Neko Music is free and open-source software created and maintained by **[Purvesh Shinde](https://github.com/PurveshShinde)** and licensed under the **[GNU General Public License v3.0](LICENSE)**.

The project is derived from **[Echo Music](https://github.com/EchoMusicApp/Echo-Music)** by Aditya ([@iad1tya](https://github.com/iad1tya)) and contributors, building upon foundational open-source work from **[InnerTune](https://github.com/z-huang/InnerTune)** and **[ViMusic](https://github.com/vfsfitvnm/ViMusic)**.

For full copyright notices, upstream lineage details, component contributors (including Spotify integration and Lossless extensions), and third-party dependency licenses, please refer to **[CREDITS.md](CREDITS.md)**.

---

## Disclaimer

Neko Music is a free, open-source client developed strictly for personal, non-commercial, and educational use under the GNU General Public License v3.0. It does not host, store, cache on remote servers, or distribute copyrighted media files. All streams originate directly from YouTube's public infrastructure. Users are encouraged to support creators through official services and subscriptions such as [YouTube Premium](https://www.youtube.com/premium). For comprehensive data handling, privacy guarantees, and permissions, please review **[PRIVACY_POLICY.md](PRIVACY_POLICY.md)**.
