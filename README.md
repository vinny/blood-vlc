<p align="center">
  <img src="assets/icon.svg" alt="BloodVLC icon" width="72" height="72" /><br />
  <strong style="font-size: 2rem;">BloodVLC</strong>
</p>

<p align="center">
  <a href="https://github.com/vinny/blood-vlc/actions/workflows/blood-tests.yml"><img src="https://github.com/vinny/blood-vlc/actions/workflows/blood-tests.yml/badge.svg" alt="Blood Tests" /></a>
  <a href="https://github.com/vinny/blood-vlc/actions/workflows/release-apk.yml"><img src="https://github.com/vinny/blood-vlc/actions/workflows/release-apk.yml/badge.svg" alt="Release APK" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue.svg" alt="License: MIT" /></a>
  <a href="https://ko-fi.com/vinny1"><img src="https://img.shields.io/badge/Ko--fi-Support-FF5E5B?logo=ko-fi&logoColor=white" alt="Ko-fi" /></a>
</p>

<p align="center">
  A VLC-inspired multimedia player built in the <a href="https://blood-lang.org/">Blood</a> programming language, designed around a pure-Blood core (<code>caps: []</code>) with planned reuse of ecosystem packages and Android native platform bridges (<code>blood-android-fs</code>, <code>blooding</code>, <code>blood-iconify</code>, <code>ui.android</code>, <code>AAudio</code>, and <code>AMediaCodec</code>).
</p>

> **Note:** This is a personal hobby and learning project. It is under active experimentation and contains known bugs and rough edges.

## Overview

`blood-vlc` separates platform-independent playback logic from UI, storage, and hardware codecs:

- **`MediaKind` / `MediaItem` / `PlayerError`** (`src/types.blood`): core media metadata, extension detection, and typed errors.
- **`MemorySource`** (`src/media_source.blood`): seekable positioned-read abstraction for host tests and future adapters (e.g. Android SAF `pread`).
- **`Playlist`** (`src/playlist.blood`): queue management with `Off`, `One`, and `All` repeat modes.
- **`MediaClock` / `decide_video_frame`** (`src/sync.blood`): deterministic nanosecond clock with speed scaling and A/V frame sync decisions.
- **`Player`** (`src/player.blood`): playback state machine with VLC-style volume boost (`0..=200%`), mute, seek clamping, and playback speed (`0.25x..=4.0x`).

## Requirements

- [Blood](https://github.com/anomalyco/blood) compiler `0.0.29` or compatible.

## Build & Test

```sh
blood check
blood test
```

## Benchmarks (blood-vlc vs VLC for Android)

### Test Environments

| Environment | Model | Android / API | ABIs | CPU Cores | RAM (Total / Avail) | Screen |
|---|---|---|---|---|---|---|
| **Emulator** | `sdk_gphone64_x86_64` | Android 17 (API 37) | `x86_64, arm64-v8a` | 6 | 3.82 GB / 2.14 GB | 1080×2400 @ 420 dpi |
| **Physical Device** | `motorola moto g85 5G` | Android 16 (API 36) | `arm64-v8a` | 8 | 7.24 GB / 2.37 GB | 1080×2400 @ 400 dpi |

### Baseline Measurements (Physical Device `moto g85 5G`, native `arm64-v8a`, idle)

| Metric | `blood-vlc` (`0.1.0`, `arm64-v8a`) | VLC (`3.7.3 Beta 1`, `MainActivity`) |
|---|---|---|
| Cold start (`am start -W`, 2 runs) | **349 ms / 281 ms** (avg **315 ms**) | **402 ms / 328 ms** (avg **365 ms**) |
| Idle RAM (`TOTAL PSS`) | **74.9 MB** (76,693 KB) | **136.4 MB** (139,689 KB) |
| Idle RSS (`TOTAL RSS`) | **165.5 MB** (169,500 KB) | **248.9 MB** (254,864 KB) |
| Idle Native Heap | **7.4 MB** (7,604 KB) | **20.3 MB** (20,772 KB) |

### Baseline Measurements (Emulator `sdk_gphone64_x86_64`, idle)

| Metric | `blood-vlc` (`0.1.0`, `arm64-v8a`*) | VLC for Android (`3.7.2`, `MainActivity`) |
|---|---|---|
| APK size | **0.41 MB** (430,963 bytes) | **47.35 MB** (49,645,764 bytes) |
| Cold start (`am start -W`, 2 runs) | **729 ms / 733 ms** (avg **731 ms***) | **711 ms / 734 ms** (avg **723 ms**) |
| Idle RAM (`TOTAL PSS`) | **41.0 MB** (41,965 KB) | **143.4 MB** (146,806 KB) |
| Idle RSS (`TOTAL RSS`) | **147.4 MB** (150,924 KB) | **277.3 MB** (283,972 KB) |
| Idle Native Heap | **9.0 MB** (9,180 KB) | **17.0 MB** (17,404 KB) |

_\* On `sdk_gphone64_x86_64`, `blood-vlc` runs under ARM64 translation, and VLC `3.7.2` is a full-featured production APK bundling `libVLC` and multiple codecs/ABIs._

### Media Playback Matrix (5 s active playback, PSS RAM / Native Heap)

#### Physical Device (`moto g85 5G`, Android 16, native `arm64-v8a`)

| Profile | File | `blood-vlc` (`0.1.0`) | VLC (`3.7.3 Beta 1`) |
|---|---|---|---|
| **Audio (small)** | `sample-30s.mp3` (0.46 MB, MP3 44.1 kHz 2ch) | **61.8 MB** / 5.9 MB | **83.2 MB** / 12.2 MB |
| **Audio (large)** | `sample-speech-30m.wav` (151.25 MB, WAV 44.1 kHz 1ch) | **61.8 MB** / 5.9 MB | **89.1 MB** / 12.7 MB |
| **Video (small)** | `sample-10s-720p.mp4` (4.85 MB, 720p H.264 + AAC) | **62.8 MB** / 6.4 MB | **147.0 MB** / 22.1 MB |
| **Video (large)** | `sample-mkv-files-sample_3840x2160.mkv` (126.47 MB, 4K H.264) | **61.3 MB** / 5.7 MB (SW fallback\*) | **711.2 MB** / 532.5 MB |

#### Emulator (`sdk_gphone64_x86_64`, Android 17)

| Profile | File | `blood-vlc` (`0.1.0`, ARM trans.) | VLC (`3.7.2`) |
|---|---|---|---|
| **Audio (small)** | `sample-30s.mp3` (0.46 MB, MP3 44.1 kHz 2ch) | **45.5 MB** / 9.5 MB | **164.5 MB** / 15.6 MB |
| **Audio (large)** | `sample-speech-30m.wav` (151.25 MB, WAV 44.1 kHz 1ch) | **45.6 MB** / 9.6 MB | **178.9 MB** / 16.8 MB |
| **Video (small)** | `sample-10s-720p.mp4` (4.85 MB, 720p H.264 + AAC) | **46.6 MB** / 9.8 MB | **186.6 MB** / 24.3 MB |
| **Video (large)** | `sample-mkv-files-sample_3840x2160.mkv` (126.47 MB, 4K H.264) | **45.5 MB** / 9.4 MB | **193.8 MB** / 53.0 MB |

_\* On `moto g85 5G`, the default HW decoder rejected 3840×2160 `video/avc`, so `blood-vlc` automatically fell back to `c2.android.avc.decoder` in 72 ms and played cleanly._

## Credits

`blood-vlc` is inspired by **[VLC media player](https://www.videolan.org/vlc/)** and is an independent project with no affiliation with or endorsement by VideoLAN.

### Dependencies & Ecosystem Projects

- **[blood-android-fs](https://github.com/vinny/blood-android-fs)** — Android storage/SAF integration (by [@vinny](https://github.com/vinny)).
- **[blood-iconify](https://github.com/vinny/blood-iconify)** — offline IconifyJSON parsing and SVG icon rendering (by [@vinny](https://github.com/vinny)).
- **[blooding](https://github.com/vinny/blooding)** — `blooding_core` design tokens and Light/Dark/High-Contrast themes (by [@vinny](https://github.com/vinny)).
- **[BloodRead](https://github.com/vinny/bloodread)** — reference architecture for building signed Blood Android ARM64 APKs without Gradle (by [@vinny](https://github.com/vinny)).
- **[remux.blood](https://github.com/8bury/remux.blood)** — pure-Blood MKV, WebM, MP4, and MOV demuxer/muxer (by [@8bury](https://github.com/8bury)).
- **[korotkoff](https://github.com/sithtoast/korotkoff)** — pure-Blood audio decoding (AAC, AC-3, E-AC-3, ALAC, FLAC, MP2, MP3, Opus, Vorbis, WAV) (by [@sithtoast](https://github.com/sithtoast)).
- **[vtt-srt](https://github.com/Blood-Libs/vtt-srt)** — pure-Blood SRT, WebVTT, and ASS/SSA subtitle engine (by [@Blood-Libs](https://github.com/Blood-Libs)).
- **[Blood](https://github.com/anomalyco/blood)** — compiler and official packages (`ui`, `ui.android`, `timeline`, `audio`, `svg`) (by [@anomalyco](https://github.com/anomalyco)).
- **[Lucide](https://lucide.dev/)** — icon set used for player controls (ISC license, by [@lucide-icons](https://github.com/lucide-icons)).

## AI Assistance

This project was developed with the assistance of AI tools for architecture planning, code generation, debugging, benchmarking, and documentation.

## License

MIT
