# Changelog

All notable changes to **Neko Music** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

### Added
- **Automatic MP3 Download Export & Playlist Folder Organization:** Automatically exports completed individual song downloads to `downloads/<Song>.mp3` and playlist downloads to `downloads/<PlaylistName>/<Song>.mp3` when a Storage Folder is configured (`DownloadHelper`, `DownloadUtil`, `AudioExportService`), tracking exported files in `download_folder_manifest.json`, resolving filename collisions with short track-ID suffixes, and reconciling external file/folder deletions on resume.
- **Fast Cache-Backed Export & Immediate Folder Visibility:** Reuses already-downloaded audio bytes directly from `downloadCache` / `playerCache` in `AudioExportService` instead of re-downloading over the network, reads track year from Room with bounded concurrent metadata/artwork fetching, notifies MediaStore (`MediaScannerConnection.scanFile`) and SAF directory observers immediately after writing, and synchronizes download completion notifications with actual file export completion.
- **Consolidated Download & Playlist Toast Notifications:** Added `DownloadPromptController` to coordinate single-song and logical playlist download/deletion toasts without duplicate flashes or per-song toast spam during playlist batches.
- **Home & Search Shimmer Skeletons and Artwork Fallbacks:** Added a 3-card Hero Carousel placeholder, chip-row shimmer loading, Hero Carousel artwork loading shimmer (`HomeScreen`), structured Search Suggestions skeletons (`TrendingTracksSkeletonSection`, `HorizontalCardsSkeletonSection` in `TabNewsSuggestion`), and `music_note` fallback icons on missing or errored thumbnails (`HomeScreen`, `ItemThumbnail`, `LocalThumbnail`).
- **Night Theme Splash Styling:** Added `values-night/styles.xml` with a pitch-black `#000000` window background and transparent status/navigation bars to avoid bright launch flashes.
- **Unit Test Coverage:** Added `DownloadHelperTest` (including Robolectric `DocumentsProvider` SAF export tests and `SimpleCache` export tests), `Batch1DatabaseAndBackupTest`, `Batch1ReviewRegressionTest`, `StartupOptimizationTest`, `DataStoreCorruptionRecoveryTest`, and expanded `ExportTaskQueueTest`.

### Changed
- **Hero Carousel & Home UI Polish:** Refined Hero Carousel card sizing, padding, 2-line title wrapping, bounded `720px` artwork decode size, and smooth `graphicsLayer` alpha fading (`computeHeroCarouselOverlayAlpha`) on side cards' gradient, active badge, and text overlays; temporarily disabled the Winter Snowfall overlay and its Settings toggle (`AppearanceSettings`, `MainActivity`) to reduce idle UI/animation overhead.
- **Account & Integration Focus (Removed Google/YouTube Music Sign-In & Firebase):** Simplified the top-bar Settings button, quick menu (`SettingDialoge`), and `AccountSettingsScreen` into **Account & Integration** (`Subsonic, Jellyfin, Spotify, Discord & Last.fm`), removed Google/YTM login, account switcher, `UseLoginForBrowse`, `ytmSync`, and `Sync playlist` UI toggles across Home/Library/Playlist/Dialogs, redirected legacy `"account"` / `"login"` routes safely (`NavigationBuilder`), and cleared legacy stored Google credentials on startup. Removed the `google-services` Gradle plugin, `google-services.json`, and GMS Firebase Analytics dependencies.
- **Cold Startup, Low-Spec & Older-Device Stability:**
  - Bounded native `installSplashScreen()` retention (`180ms` hard cap with `120ms` `preloadPreferenceCache` warm-up and `withFrameNanos` first-frame gate) so slower storage devices never hang on the splash screen (`MainActivity`).
  - Added `DataStore` corruption recovery (`createSettingsCorruptionHandler` restoring safe empty defaults instead of crashing) and exception-guarded preference reads/writes (`DataStore`, `DataStoreCompose`), plus local-first non-blocking Home initialization (`isInitialLocalReady`, `initialLocalHeroSongs`, nullable `LocalPlayerConnection` guards in `HomeScreen` / `AlbumGridItem` / `YouTubeGridItem`, and a `15s` timeout on `YouTube.explore()`).
  - Hardened `PoTokenWebView` / `PoTokenGenerator` for older WebView implementations and slow threads: dispatched `WebView` teardown safely to the main `Looper`, prevented duplicate continuation resumes with `AtomicBoolean` (`initCompleted`, `isClosed`), isolated concurrent JS callbacks via unique `requestId`s, closed HTTP bodies safely, and tracked `generatorEpoch` across timeouts.
  - Preserved `PlayerConnection` and `ListenTogether` across `MainActivity.onStop`/`onStart` (pausing only SponsorBlock polling), guarded `MainActivity` service bind/unbind and retry jobs, scoped `PlayerConnection` coroutines to a disposable `connectionScope`, and safely released `MusicService`'s self-`MediaController` future on teardown.
  - Added atomic temp-directory staging, SQLite header validation, and automatic rollback for manual backup restores (`BackupRestoreViewModel`) under `BackupCoordinator.withBackupLock`.

### Fixed
- **SAF Export & Foreground Service Reliability:** Removed unreliable `DocumentFile.canWrite()` checks on SAF directories, replaced SAF `DocumentFile.length()` verification with copied byte-count verification (`copyExport(): Long`) with safe zero-byte cleanup, added persisted SAF permission and URI-scheme diagnostics without altering user preferences, promoted `AudioExportService` consistently via `ContextCompat.startForegroundService()` + `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC)`, and surfaced genuine export failures with deduplicated notifications and stage logging.
- **Export Queue & Uploaded Album Queries:** Keyed `ExportTaskQueue` by `(songId, subfolderName)` with exact `songId` cancellation (`cancelSongs`), and fixed `DatabaseDao` uploaded-album queries (`isUploaded = 1`, `LEFT JOIN song`).

---

## [0.5.0] - 2026-12-28

New Year 2027 countdown & celebration, seasonal winter snowfall, Lyrics Search (Beta), Material You updater polish, and In-App Library search fixes.

### Added
- **New Year 2027 Live Countdown & Midnight Celebration:** Added a dynamic split-flap Home banner counting down in real time to midnight on January 1, 2027, followed by a once-only full-screen Midnight Celebration with procedural fireworks and snowfall once the timer hits zero.
- **Winter Snowfall Experience:** Gentle seasonal snowfall is enabled by default through winter, drifting softly across the interface and collecting lightly along your floating navigation bar and mini-player. *(Hint: Try scooping and rolling the snow gathered along those capsules together for a little hidden winter friend — and give it a tap once you build one!)*
  - **How to Disable:** If you prefer a minimal look, you can toggle snowfall off anytime in **Settings → Appearance → Seasonal snowfall**.
- **Lyrics Search (Beta):** Added a 3rd search mode (**Global → Library → Lyrics**) so you can switch directly between Global discovery, In-App Library, and Lyrics Search—matching saved lyrics offline and lyric phrases online with highlighted snippet previews.

### Improved
- **Material You Squiggly Download Progress Bar:** Replaced the plain update progress bar in the in-app Update Available dialog with an animated Material You wavy progress indicator (`NekoSquigglyProgressIndicator`) and smooth monotonic download progress updates.
- **Automix Battery & Thermal Guards:** Skipped look-ahead beat analysis on Battery Saver, low battery (`<= 15%` unplugged), metered networks, and severe thermal states, and cancelled in-flight beat analysis jobs immediately when Automix is disabled or the playback service stops.
- **Update Settings Skeleton UI & Updater Polish:** Added a shimmer skeleton loader for the "What's New" card in Update Settings, removed the redundant `Downloads` section from the Update Available dialog, filtered `### Downloads` / SHA-256 Markdown tables from in-app *What's New* views, and published `CHANGELOG.md` notes + SHA-256 checksums in release notes.

### Fixed
- **In-App Library Search & Search History:** Fixed in-app Library search to find songs, artists, and albums from all in-app playlists (including playlists imported from Spotify) as well as matching songs by artist and album names, fixed Enter/Voice search staying inside Library search when selected, and ensured search queries save reliably to Search History.
- **Updater APK Fallback URL:** Fixed `NekoUpdateConfig.releaseApkUrl` fallback to target `NekoMusic_ARM64.apk` / `NekoMusic_Universal.apk`.

### Changed
- **Version Bump:** Bumped version to `0.5.0` (`versionCode = 15`).

---

## [0.4.1] - 2026-12-17

Playback responsiveness, stream resilience, Spotify track matching, and UI scroll smoothness update.

### Added
- **Accurate Spotify Track Matching & Persistent Cache:** Modeled Spotify ISRC (`external_ids.isrc`) with ISRC-first InnerTube search, unified `SpotifyMapper` scoring (preserving version modifiers like `remix`, `live`, `slowed`, `reverb`, `acoustic`, and `cover` while penalizing unwanted mismatches and enforcing a minimum confidence threshold), and added a persistent `SpotifyTrackMatchEntity` Room table (DB v49) shared by playback and import.

### Improved
- **Instant Playback & First-Chunk Pre-Warm:** Added 256 KB `playerCache` first-chunk pre-warming for Hero Carousel tracks (respecting Data Saver and metered network settings), eager ViewModel-level Hero Carousel prefetching with neighbor coverage, and touch-down (`PointerEventPass.Initial`) stream resolution prefetching on Home song cards.
- **Stream Resilience & Network Handoffs:** Added automatic HTTP 403 recovery with per-track retry limits (`2` max), bounded `hotStreamCache` (`80` entries, 35-minute TTL), metered/timeout bitrate fallback (`251` -> `250`/`140`), and `NET_CAPABILITY_VALIDATED` offline span protection for partial caches.
- **Compose UI & Scroll Smoothness:** Added stable `contentType` across Home lazy lists, isolated high-frequency playback position polling to leaf seekbar and elapsed-time composables, added a 64-entry `LruCache` for album palette extraction, and constrained Home Coil thumbnail decode sizes.

### Fixed
- **Spotify Playlist Sync Reuse:** Fixed the `syncPlaylist` score-scale bug (`> 80.0` → `>= 0.80`) so existing matched tracks are reused properly.
- **Library Scroll Restoration:** Eliminated Frame-1 DataStore preference fallback flashes via an in-memory preference cache and hoisted `LibraryScreen` / `LibraryMixScreen` preferences into `LibraryMixViewModel`, preserving exact scroll positions when returning from detail screens.

### Changed
- **Version Bump & Static APK Naming:** Bumped version to `0.4.1` (`versionCode = 14`) and standardized release APK filenames (`NekoMusic_Universal.apk` and `NekoMusic_ARM64.apk`).

---

## [0.4.0] - 2026-12-14

Major stability, playback, and synchronization update consolidating all improvements since v0.2.7.

### Added
- **Automatic Backups (Stable):** Scheduled `.backup` generation inspired by Mihon's backup architecture, featuring 12-hour, 24-hour, 7-day, and custom interval WorkManager scheduling, atomic staging with archive validation, rolling 4-file retention, and unified Storage Folder support (`autobackup/` and `downloads/`).

### Improved
- **Enhanced Music Experience:** Accelerated tap-to-playback responsiveness with in-flight stream resolution coalescing, a 5-minute hot stream cache, tap-time stream prefetching, and reduced next-track preload latency.
- **Enhanced Listen Together:** Improved host-to-guest playback synchronization so track changes, queue transitions, and playback states propagate reliably to all room participants.

### Fixed
- **Minor Bug Fixes & Sync Reliability:** Protected local liked songs and saved playlists against empty or failed remote sync responses, ensured deterministic liked-song and playlist ordering, and fixed the in-app updater and *What's New* dialogs to display full release changelogs.

### Changed
- **Version Bump:** Bumped version to `0.4.0` (`versionCode = 13`).

---

## [0.3.9] - 2026-12-13

Playback responsiveness and changelog display fixes.

### Improved
- **Faster Tap-to-Playback:** Added in-flight stream resolution coalescing, a 5-minute hot stream cache, tap-time stream prefetching in `playQueue()`, skipped unnecessary DB/main-thread hops when audio addons are inactive, reduced next-track preload delay to 2s, and sped up InnerTubeX warm-up to 300ms.

### Fixed
- **What's New Dialog Changelog:** Fixed `isGenericReleaseBody()` and `fetchChangelogForVersion()` so GitHub Releases with auto-generated `Full Changelog` + `Downloads` bodies properly fall back to `CHANGELOG.md` instead of showing only the Maintainer section.

### Changed
- **Version Bump:** Bumped version to `0.3.9` (`versionCode = 12`).

---

## [0.3.8] - 2026-12-13

Hotfix release improving the App Updates & Changelog screens and refining Automatic Backups & Storage settings.

### Added
- **Custom Backup Frequency:** Added a custom interval option (in hours) for Automatic Backups alongside 12-hour, 24-hour, and 7-day presets.

### Fixed
- **App Updates & Changelog Screens:** Fixed the Settings App Updates **What's New** section and `ChangelogScreen` to fall back to `CHANGELOG.md` when GitHub Release notes are empty or `changelog.json` is unavailable, removed redundant download buttons from the Settings **What's New** card, and added a toast notification when tapping System Update while already on the latest version.

### Changed
- **Storage Subfolder & Backup UI:** Renamed the music export/download subfolder to `downloads/`, removed the Backup Status & Retention row, and bumped version to `0.3.8` (`versionCode = 11`).

---

## [0.3.7] - 2026-12-13

Introduces Automatic Backups (Beta) referenced from Mihon's backup system, critical liked-songs synchronization protection, and updated documentation.

### Added
- **Automatic Backups (Beta):** Added scheduled automatic `.backup` generation referenced from Mihon's backup system, featuring 12-hour, 24-hour, and 7-day WorkManager intervals, rolling 4-file retention, archive validation before replacing/pruning, Storage Access Framework folder selection (automatically creating `autobackup` and `download` subfolders), and a **Back up now** action. *Note: Auto Backup is currently a Beta release — if any issue happens, please contact the developer.*

### Fixed
- **Liked Songs & Playlist Sync Protection:** Fixed an issue where empty or failed remote liked-song responses could wipe local likes; added conditional `LastFullSyncKey` updates, library-sync protection so `liked` status is never cleared, deterministic `(likedDate, rowId)` liked-song ordering, and `(position, id)` playlist sorting.

### Changed
- **Version Bump:** Bumped version to `0.3.7` (`versionCode = 10`).
- **README & Screenshots:** Updated Home, Search, and Library screenshots, consolidated the Download & Installation section, added Podcasts/Music Flow/AI Playlist/Jellyfin & Navidrome coverage, and removed legacy song-recognition references.

---

## [0.2.7] - 2026-12-06

Major personalization update introducing tailored Home and Podcast recommendations alongside key bug fixes.

### Added
- **Personalized Home Screen:** Added *Your Music, Your Mood*, *Made for You*, *Your Favourite Artists*, *New From Your Favourite Artists*, *Because You Listen To*, and *Discover Something New* sections powered by your listening history, liked songs, and followed artists.
- **Personalized Podcast Experience:** Added *Made for You*, *Because You Listen To*, *Your Top Categories*, *New Episodes From Your Interests*, feed customization (reorder, hide, and reset sections), and recommendation feedback (*More like this*, *Not interested*, *Don't recommend this creator*).

### Fixed
- **In-App Updater & Changelog:** Fixed the Update Available and What's New dialogs to display the actual release changelog directly inside the app, and moved direct ARM64 and Universal APK download options to the Update Available dialog.
- **Artist Profile Thumbnails:** Fixed missing artist profile images in *Your Favourite Artists* by automatically loading missing artist artwork.
- **Podcast Listening & Deduplication:** Improved session listening duration tracking and deduplicated new podcast episodes.

---

## [0.0.5] - 2026-11-23

Listen Together physical device room creation fix with Protobuf Lite code shrinker rules, and full Echo Music 1.4.8 UI parity.

### Added
- **Protobuf Lite Proguard Rules:** Added explicit R8 / ProGuard keep rules for `app.listentogether.proto.**` and `com.google.protobuf.**`, preventing code shrinking from stripping Protobuf builders and message models in release builds on physical devices.
- **Enhanced Connection Error Feedback:** Improved `ListenTogetherClient` to catch `Throwable` and immediately emit connection errors instead of silently swallowing encoding and network exceptions.

### Changed
- **Echo 1.4.8 UI Alignment:** Aligned `ListenTogetherScreen` layout, button hierarchy, and avatar styling directly with Echo Music 1.4.8.
- **Version Bump:** Bumped version to `0.0.5` (`versionCode = 5`).

---

## [0.0.4] - 2026-11-23

Listen Together server visibility restoration, Android supported music link enhancements, and Android 12+ deep link compatibility fixes.

### Added
- **MetroList Poland Server Exposure:** Restored `MetroList Server` (Poland region, `wss://metroserverx.meowery.eu/ws`) in the Listen Together server chooser dialog, with pre-configured default server state and clean location/operator formatting.
- **YouTube Shorts Deep Linking:** Added intent filter and URI routing for `/shorts/{id}` links, playing directly through the queue engine.
- **Open Supported Links Setting:** Added a dedicated "Supported Links" shortcut in Settings to take users directly to Android's "Open by default" app configuration screen, with graceful fallback to Application Details.

### Changed
- **Android 12+ Deep Link Verification Fix:** Removed unverified `android:autoVerify="true"` from YouTube and MetroList intent filters, ensuring Android 12+ does not block or suppress incoming link resolution due to unowned third-party domain verification failures.
- **Listen Together Server Initialization:** Hardened `ListenTogetherServers.kt` and `ListenTogetherClient.kt` with a reliable fallback and dynamic server URL getter, preventing blank URL capture on startup.
- **Expanded Video Link Schemes:** Expanded intent filters to capture `/v/`, `/embed/`, and direct `youtu.be` links seamlessly.

---

## [0.0.3] - 2026-11-23

Major performance and storage optimization release reducing APK installation footprint by over 35%, restoring dynamic discovery feed search, and refining audio-only streaming architecture.

### Added
- **Dynamic Search & Discovery Feed:** Restored Echo Music style dynamic search feed displaying live Apple Music Top 100 charts, trending artists, and community albums.
- **Optimized Locale Target:** Focused resource packaging on primary supported languages (`en`, `hi`, `ja`), stripping 54 unused localization tables.
- **Normalized Mockup Showcase:** Updated repository and README screenshot suite with pixel-aligned 526x1067 mockups highlighting Material You and Apple player styles.

### Changed
- **Significant Storage Reduction:** Decreased arm64 APK binary size from 47.7 MB to 30.9 MB (-35.2% / -16.8 MB savings) and universal APK from 78.2 MB to 61.4 MB (-21.5% savings).
- **Streamlined Player Pill:** Cleaned playback mode selector to toggle between `Song` and `Music Flow` modes.
- **Fluid Navigation Physics:** Enhanced bottom dock navigation with elastic stretch-and-settle animation and softened `tween(300)` screen transitions.

### Removed
- **Video Podcast Architecture:** Completely removed legacy video podcast components (`PodcastVideoProvider.kt`, `PodcastVideoScreen.kt`, and video routing) to establish an ad-free, pure-audio music engine.
- **Kuromoji Romaji Dictionary:** Decoupled heavy uncompressed Kuromoji IPADIC dictionary JAR (~16 MB) while maintaining full support for synchronized English, Hindi, and native Japanese lyrics.
- **Static Search Categories:** Purged over 300 lines of hardcoded static category cards in favor of real-time trending InnerTube data.
- **Unused Assets:** Removed over 6 MB of obsolete repository assets (including 3 MB `LMEB.gif`, legacy badges, and deprecated screenshots).

---

## [0.0.2] - 2026-11-22

Integration of lightweight Spotify authentication and session infrastructure derived from Vivi Music, paired with GPL-3.0 attribution integrity and version maintenance.

### Added
- **Vivi Music Spotify Integration:** Lightweight GraphQL and web-session-based Spotify integration (`Spotify.kt`, `SpotifyAuth.kt`, `SpotifyLoginScreen.kt`, `SpotifySessionManager.kt`, `SpotifyCanvasProvider.kt`, `SpotifySession.kt`).
- **WebView Session Authentication:** In-app secure web login capturing session credentials (`sp_dc`, `sp_key`) with automated token refresh and expiration handling.
- **Spotify Canvas Support:** Canvas video artwork provider decoding background visual clips via Spotify's protobuf service.
- **Dual Attribution & Legal Compliance:** Preserved verbatim Chartreux Westia copyright notice alongside Vivi Music Project Contributors notice in `Spotify.kt`, standardized GPL-3.0 headers across all Spotify integration files, and expanded `CREDITS.md` documentation scope.

### Changed
- **Spotify Architecture Overhaul:** Replaced legacy Spotube client dependencies with modern Ktor-based GraphQL and REST endpoints.
- **Dynamic Client User-Agent Alignment:** Replaced static version strings in `ListenBrainzManager` and `JellyfinApiService` with dynamic `BuildConfig.VERSION_NAME`.

---

## [0.0.1] - 2026-11-22

Initial sovereign release of **Neko Music**, establishing an independent brand identity, updated UI visual language, and decoupled release infrastructure derived from Echo Music.

### Added
- **Neko Brand Identity:** High-resolution 512x512 Neko Cat icon with pink headphones across application launch icons, notifications, Quick Settings tiles, and placeholder art.
- **Redesigned About Screen:** Clean 4-section visual hierarchy (`Developer` → `Project` → `Support` → `Community`) with clickable links to the developer's GitHub profile and Vercel website.
- **About Screen Easter Egg:** 3D card-flip interaction displaying developer attribution and GitHub avatar upon tapping the app logo.
- **Welcome Onboarding Dialog:** Streamlined first-launch dialog clearly separating developer information from the project repository, featuring a direct "Star Neko Music" button.
- **Centralized Update Configuration (`NekoUpdateConfig.kt`):** Fully decoupled update system routing to `PurveshShinde/Neko-Music` on GitHub Releases with semantic version comparison.
- **Credits & Lineage Documentation ([`CREDITS.md`](CREDITS.md)):** Detailed technical attribution documenting inherited foundations from Echo Music, InnerTune, ViMusic, Vivi Music (Spotify integration), and Metrolist.

### Changed
- **Localized Branding:** Rebranded 291 strings across 31 `echo_strings.xml` locale files, 51 `discord_information` translations, and 7 `updater_strings.xml` files to Neko Music and developer Purvesh Shinde.
- **Settings Screen Update Indicator:** Guarded update badges so false "Update" alerts do not appear when no newer release is published on the official repository.
- **Update Settings Copy:** Replaced legacy ad-redirect copy with accurate information pointing to official GitHub Releases.
- **Build Performance:** Optimized Gradle build configuration (`gradle-9.8.2` and AGP `8.9.1`) with incremental Kotlin compilation.

### Fixed
- **Stale Update State Bug:** Added automatic clearing of `update_available` SharedPreferences on app version change to eliminate residual update prompts from previous installations.
- **Missing XML Default Resource Warnings:** Cleaned up orphaned French string references that caused resource merger warnings during release packaging.
- **Playlist Placeholder Rendering:** Resolved placeholder skeleton UI fallback to use Neko Cat assets instead of legacy artwork.

### Removed
- **Flow Neuroengine Dead Configuration:** Removed unused `FLOW_NEURO_BASE_URL` and `FLOW_NEURO_API_KEY` properties and BuildConfig fields.
- **Legacy Drawables:** Deleted obsolete, unreferenced `support_echo.xml` and `license_echo.xml` files.

### Upstream Foundations (Inherited)
- High-fidelity streaming from YouTube Music via InnerTube client.
- Spotube/Sonic-Liberation GraphQL Spotify authentication, library browsing, and playlist import.
- Bit-Perfect USB DAC audio output driver (`:usbaudio`) bypassing Android OS 48 kHz resampler.
- Multi-provider synchronized lyrics engine (LRCLIB, KuGou, BetterLyrics, SimpMusic).
- Parametric equalizer and 10-band DSP audio processor.
- True AMOLED pitch-black dark mode with Liquid Glass blur effects.
