# blood-vlc

A VLC-inspired multimedia player built in the [Blood](https://blood-lang.org/) programming language, designed around a pure-Blood core (`caps: []`) with planned reuse of ecosystem packages and Android native platform bridges (`blood-android-fs`, `blooding`, `blood-iconify`, `ui.android`, `AAudio`, and `AMediaCodec`).

## Overview

`blood-vlc` separates platform-independent playback logic from UI, storage, and hardware codecs:

- **`MediaKind` / `MediaItem` / `PlayerError`** (`src/types.blood`): core media metadata, extension detection, and typed errors.
- **`MemorySource`** (`src/media_source.blood`): seekable positioned-read abstraction for host tests and future adapters (e.g. Android SAF `pread`).
- **`Playlist`** (`src/playlist.blood`): queue management with `Off`, `One`, and `All` repeat modes.
- **`MediaClock` / `decide_video_frame`** (`src/sync.blood`): deterministic nanosecond clock with speed scaling and A/V frame sync decisions.
- **`Player`** (`src/player.blood`): playback state machine with VLC-style volume boost (`0..=200%`), mute, seek clamping, and playback speed (`0.25x..=4.0x`).

## Requirements

- [Blood](https://github.com/anomalyco/blood) compiler `0.0.28` or compatible.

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
| **Physical Device** | _Pending_ | _Pending_ | _Pending_ | _Pending_ | _Pending_ | _Pending_ |

### Baseline Measurements (Emulator `sdk_gphone64_x86_64`, idle)

| Metric | `blood-vlc` (`0.1.0`, `arm64-v8a`*) | VLC for Android (`3.7.2`, `MainActivity`) |
|---|---|---|
| APK size | **0.41 MB** (430,963 bytes) | **47.35 MB** (49,645,764 bytes) |
| Cold start (`am start -W`, 2 runs) | **729 ms / 733 ms** (avg **731 ms***) | **711 ms / 734 ms** (avg **723 ms**) |
| Idle RAM (`TOTAL PSS`) | **41.0 MB** (41,965 KB) | **143.4 MB** (146,806 KB) |
| Idle RSS (`TOTAL RSS`) | **147.4 MB** (150,924 KB) | **277.3 MB** (283,972 KB) |
| Idle Native Heap | **9.0 MB** (9,180 KB) | **17.0 MB** (17,404 KB) |

_\* On `sdk_gphone64_x86_64`, `blood-vlc` runs under ARM64 translation, and VLC `3.7.2` is a full-featured production APK bundling `libVLC` and multiple codecs/ABIs._

### Media Playback Matrix (Emulator & Physical Device)

| Profile | Format Target | `blood-vlc` (Emu / Device) | VLC (Emu / Device) |
|---|---|---|---|
| Audio (small) | ~5 MB FLAC / MP3 / AAC | _Pending_ | _Pending_ |
| Audio (large) | ~100–300 MB FLAC / WAV | _Pending_ | _Pending_ |
| Video (small) | ~10 MB 720p MP4 (H.264) | _Pending_ | _Pending_ |
| Video (large) | ~500 MB–2 GB 1080p/4K MP4 / MKV | _Pending_ | _Pending_ |

Metrics tracked per run: time to first audio sample / video frame, average/peak PSS RAM, CPU %, dropped frames, seek latency.

## Credits & Inspiration

`blood-vlc` is deeply inspired by **[VLC media player](https://www.videolan.org/vlc/)** and the **[VideoLAN](https://www.videolan.org/)** open-source community:

- VLC media player: https://www.videolan.org/vlc/
- VideoLAN organization: https://www.videolan.org/
- VLC source repository: https://code.videolan.org/videolan/vlc
- VLC for Android: https://code.videolan.org/videolan/vlc-android

`blood-vlc` is an independent project written in Blood and is not affiliated with or endorsed by VideoLAN.

## License

MIT
