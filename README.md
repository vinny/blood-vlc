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

Performance comparisons will be recorded across both an **Android emulator** and a **physical device**, testing four media profiles:

| Profile | Format Target | Metrics |
|---|---|---|
| Audio (small) | ~5 MB FLAC / MP3 / AAC | Cold start, time to first sample, RAM (PSS), CPU, seek latency, APK size |
| Audio (large) | ~100–300 MB FLAC / WAV | Cold start, time to first sample, RAM (PSS), CPU, seek latency, APK size |
| Video (small) | ~10 MB 720p MP4 (H.264) | Cold start, time to first frame, RAM (PSS), CPU, dropped frames, seek latency, APK size |
| Video (large) | ~500 MB–2 GB 1080p/4K MP4 / MKV | Cold start, time to first frame, RAM (PSS), CPU, dropped frames, seek latency, APK size |

_Results will be published here once measured on emulator and hardware._

## Credits & Inspiration

`blood-vlc` is deeply inspired by **[VLC media player](https://www.videolan.org/vlc/)** and the **[VideoLAN](https://www.videolan.org/)** open-source community:

- VLC media player: https://www.videolan.org/vlc/
- VideoLAN organization: https://www.videolan.org/
- VLC source repository: https://code.videolan.org/videolan/vlc
- VLC for Android: https://code.videolan.org/videolan/vlc-android

`blood-vlc` is an independent project written in Blood and is not affiliated with or endorsed by VideoLAN.

## License

MIT
