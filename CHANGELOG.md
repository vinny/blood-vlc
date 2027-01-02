# Changelog

All notable changes to `blood-vlc` are documented in this file.

## [0.2.4] - 2027-01-02

### Changed
- Upgraded compiler target, CI workflows, README, and About screen to **Blood `0.0.30`** (`api-diff`: 0 removed, 0 changed, 0 added).
- Updated dependencies in `package.blood` and `package.lock`:
  - `blood_android_fs` `v0.2.3` → `v0.2.4`
  - `blood_iconify` `v0.2.3` → `v0.2.4`
  - `blooding_core` `v0.2.1` → `v0.2.2`
  - `vtt_srt` (`main`) and first-party `.Blood` packages updated via `blood pkg update`
- Bumped package and APK version to `0.2.4` (`versionCode 6`).

## [0.2.3] - 2026-12-31

### Changed
- Updated git dependencies in `package.blood` and `package.lock`:
  - `blood_android_fs` `v0.2.2` → `v0.2.3`
  - `blood_iconify` `v0.2.2` → `v0.2.3`
  - `blooding_core` `v0.2.0` → `v0.2.1`
  - `korotkoff` `v0.4.0` → `v0.5.0`
- Bumped package and APK version to `0.2.3` (`versionCode 5`).

## [0.2.2] - 2026-12-31

### Security
- Fixed 6 CodeQL high-severity alerts in `BloodVlcActivity.java` (`4x java/path-injection`, `2x java/android/unsafe-content-uri-resolution`): validated canonical `file://` media/subtitle paths against shared-storage roots (blocking `..`, NUL bytes, and private app data) and validated `content://` URIs before calling `ContentResolver` (blocking own-package authorities and traversal).
- Bumped package and APK version to `0.2.2` (`versionCode 4`).

## [0.2.1] - 2026-12-31

### Changed
- Upgraded compiler target, CI workflows, README, and About screen to **Blood `0.0.29`**.
- Updated `package.lock` (16 dependencies updated to `e81cbcb1b714`, including `vtt_srt` `0.1.0 -> 0.2.0`).
- Bumped package and APK version to `0.2.1` (`versionCode 3`).

## [0.2.0] - 2026-12-30

### Added
- Custom **Blood Disc** icon (`assets/icon.svg` and Android mipmaps `mdpi` through `xxxhdpi`) and updated installed app label to **`BloodVLC`**.
- MIT `LICENSE` and README badges (Blood Tests, Release APK, License, Ko-fi).

### Fixed
- Fixed Blood `0.0.28` Linux tarball download URL in `.github/workflows/blood-tests.yml` and `.github/workflows/release-apk.yml`.

### Changed
- Unified player icons into a single source of truth in pure Blood: replaced Java `Canvas` path drawing in `LucideIcons.java` with runtime rasterization via `blood_iconify` + official Blood `pkg/svg` (`render_vlc_icon_rgba` → `bloodvlc_raster_icon` → tinted Android `BitmapDrawable`).
- Expanded embedded Lucide `IconifyJSON` subset to 12 icons (`play`, `pause`, `square`, `folder`, `captions`, `volume-2`, `rewind`, `fast-forward`, `film`, `list`, `settings`, `maximize`).
- Bumped package and APK version to `0.2.0` (`versionCode 2`).

## [0.1.0] - 2026-12-30

### Added
- Pure-Blood core (`caps: []`) with media types, `MemorySource`, `Playlist` (`Off` / `One` / `All`), deterministic `MediaClock` and `decide_video_frame`, `Player` state machine (`0..=200%` volume, `0.25x..=4.0x` speed), and in-memory `MediaLibrary` with `LIBRARY_SCHEMA_SQL` ready for `bsqlite`.
- Ecosystem and community package integration (`package.lock`): `vtt_srt`, `korotkoff`, `remux`, `blood_iconify`, `blooding_core` (`v0.2.0`), `blood_android_fs`, `timeline`, and `audio`.
- Pure-Blood adapters and tests (`13/13` passing): `src/subtitles.blood`, `src/demux.blood`, `src/audio_decoder.blood`, `src/theme.blood`, `src/library.blood`, and `src/icons.blood`.
- Signed Android `arm64-v8a` APK build pipeline without Gradle (`scripts/build-apk.ps1`, `0.43 MB` APK, zero build cache retained).
- Real media playback on Android using `AAudio` (float32 low-latency output with `0–200%` gain) and `AMediaExtractor` / `AMediaCodec` with automatic software decoder fallback (`c2.android.avc/hevc/vp9/vp8/av1.decoder`) for 4K streams.
- Separate dedicated threads for video and audio decoding with `AMediaCodec_releaseOutputBufferAtTime` VSYNC pacing and partial `AAudio` write loop.
- Native `blooding_core` Light / Dark / High-Contrast (OLED) theming, bottom navigation (**Player / Library / Playlists / Settings**), `WindowInsets` handling, aspect-ratio-preserving `SurfaceView`, landscape fullscreen mode, `FLAG_KEEP_SCREEN_ON`, speed selector (`0.5x / 1x / 1.5x / 2x`), and video gestures (double-tap seek/play-pause, vertical brightness/volume drag).
- Synchronized `.srt` / `.vtt` subtitle overlay (auto-cleared per media, sidecar auto-detection for `file://` URIs, manual picker and toggle in Settings).
- Persistent SQLite media library and resume positions (`MediaDb.java`).
- Baseline and active playback benchmarks against VLC recorded on both `sdk_gphone64_x86_64` emulator and `motorola moto g85 5G` (`30/30` desktop audio/video files verified on device).
- GitHub Actions workflows: `blood-tests.yml` (`blood check && blood test`) and `release-apk.yml` (automated signed APK release on `v*` tags).
- `README.md` with personal/hobby project note, AI assistance disclosure, VLC inspiration link, and full dependency credits.
