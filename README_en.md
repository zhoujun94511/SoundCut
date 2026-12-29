<div align="center">

<h1><img src="docs/images/logo.webp" width="64" height="64" alt="SoundCut logo"><br>SoundCut</h1>

**A minimal, 100% offline Android video-to-audio extractor**

[![Kotlin](https://img.shields.io/badge/Kotlin-2.1.0-7F52FF.svg)](https://kotlinlang.org)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84.svg)](https://developer.android.com)
[![Compose](https://img.shields.io/badge/UI-Compose%20Material%203-4285F4.svg)](https://developer.android.com/compose)
[![Media3](https://img.shields.io/badge/Player-Media3%201.5.1-0F9D58.svg)](https://developer.android.com/media/media3)
[![License](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

[中文](README.md) · [English](README_en.md)

**[PRD](docs/PRD.md)** · **[Architecture](docs/ARCHITECTURE.md)** · **[Audio & codec specs](docs/AUDIO_SPECS.md)**

</div>

SoundCut is a native Android app that extracts audio from local videos in one tap—pick a video and extraction starts right away with no extra confirmation dialog. It supports **M4A, MP3, WAV, FLAC, and OGG**, visual waveform trimming with instant clip preview, multi-track selection, cosine fade-in/out, smart peak normalization, batch extraction, and variable-speed playback.

No ads, no sign-in, no backend. **SoundCut declares zero network or broad storage permissions**—every input is read strictly via single-file system URI grants, and finished audio can be saved in one tap to `Music/SoundCut/` or exported anywhere via SAF. The UI supports English and Simplified Chinese switching, Light/Dark themes, and tablet `NavigationRail` adaptation.

## Screens

| Extract Workbench | Audio Library | Settings |
|:---:|:---:|:---:|
| <img src="docs/images/screen_extract_en.webp" width="210" alt="Extract Workbench"> | <img src="docs/images/screen_library_en.webp" width="210" alt="Audio Library"> | <img src="docs/images/screen_settings_en.webp" width="210" alt="Settings"> |

---

## Highlights

* **Pick and extract** — The animated Lottie splash transitions into the workbench in ~2 s (tap to skip). Switch between 5 persisted output formats directly on the home card; picking a video from Gallery, Files, or the Android Share sheet starts extraction immediately.
* **Five offline formats, lossless remux first** — `M4A` remuxes compatible AAC streams directly with zero re-encoding (falling back to AAC-LC transcode when needed), `MP3` encodes offline via pure-Java LAME, `WAV` and `FLAC` deliver lossless output, and `OGG` provides compact Opus voice—all without bundling heavy FFmpeg binaries.
* **Visual waveform trim & multi-track selection** — *Trim & Track* renders a 72-bar acoustic envelope, lets you audition the exact clip range before extracting, switches language tracks, and trims compatible M4A streams in milliseconds without re-encoding.
* **Studio-grade DSP & broad media compatibility** — Handles `3..8` surround channels (including 5.1 / 7.1) via ITU-R BS.775 clip-safe stereo downmixing, `4 ~ 192 kHz` anti-aliased resampling, smooth half-cosine fade-in/out, and `-1.0 dBFS` smart peak normalization.
* **Automated i18n & privacy build gates** — Every build runs `validateLocaleCatalog` before packaging to enforce 100% EN/ZH string key parity and zero hardcoded UI literals, while packaging scripts verify zero network or broad storage permissions in `AndroidManifest.xml`.

---

## Get started

**Requirements:** Windows 10+ / macOS / Linux · JDK 17 / 21 · Android SDK Platform 35 · Build-Tools 35.0.0 · `adb` (Platform-Tools) · a device on Android 8.0 or later.

### 1. Configure SDK path

Copy `local.properties.template` to `local.properties` and set the Android SDK path for your OS (optional if `ANDROID_HOME` is already set):

```properties
# Pick one: uncomment the sdk.dir line for your OS
# Windows:
# sdk.dir=C:/Users/<user>/AppData/Local/Android/Sdk
# macOS:
# sdk.dir=/Users/<user>/Library/Android/sdk
# Linux:
# sdk.dir=/home/<user>/Android/Sdk
```

### 2. Build and test

```powershell
# Windows
.\gradlew.bat testDebugUnitTest          # JVM unit tests (including i18n & source gates)
.\gradlew.bat assembleDebug              # Debug APK
.\gradlew.bat connectedDebugAndroidTest  # Instrumented tests on a connected device
```

```bash
# macOS / Linux (run chmod +x gradlew first if you get "Permission denied")
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew connectedDebugAndroidTest
```

Once dependencies are cached locally, append `--offline` to build completely offline. Debug output: `app/build/outputs/apk/debug/app-debug.apk`.

### 3. Signed release (optional)

Copy `keystore.properties.template` to `keystore.properties` and fill in local signing credentials, or use the cross-platform packaging script to initialize a local keystore, shrink with R8, verify V2/V3 signatures via `apksigner`, and archive to `dist/android/`:

```powershell
# Windows
.\scripts\build_android.ps1 -BuildType release -AutoInitKeystore -RunTests
```

```bash
# macOS / Linux
./scripts/build_android.sh release --auto-init-keystore --test
```

Release APKs are named `SoundCut_v<version>_<timestamp>.apk` (~**2.4 MB**).

### 4. Install and use

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

1. Open **SoundCut**—no storage or network permissions are requested.
2. Pick an output format (`M4A` / `MP3` / `WAV` / `FLAC` / `OGG`) on the home workbench, or tap the parameter pill in the top-right of the card to adjust quality, channels, volume, and fade in Settings.
3. Tap **Select Video** (choose from Gallery or Files), or share any video to **SoundCut** from another app to extract immediately.
4. Use **Trim & Track** to clip a range or switch audio tracks, or **Batch Extract** to queue multiple videos in sequence.
5. Preview the extracted audio (with `0.75x ~ 2.0x` speed and `±5s` skip), save to `Music/SoundCut/`, export via SAF, or share—and manage all history in the **Library** tab.

---

## Coverage

| Area | Capability | Notes |
|:-----|:-----|:-----|
| Video input | System Photo Picker, SAF File Picker, system Share (`ACTION_SEND`) | Falls back to SAF picker when Photo Picker is unavailable; supports FUSE & pipe streams |
| Output formats | `M4A`, `MP3`, `WAV`, `FLAC`, `OGG` | Defaults to `M4A`; zero-reencode remux for compatible AAC tracks |
| Audio DSP | 3 quality tiers, Auto / Mono channels, `+6 dB` boost / `-1 dBFS` Auto Peak, `0.5s ~ 2.0s` fade | ITU-R BS.775 downmix for `3..8` channels and `4 ~ 192 kHz` anti-aliased resampling |
| Advanced tools | 72-bar waveform trim, pre-extraction clip preview, track switcher, batch queue | Millisecond zero-reencode trim for compatible M4A; on-demand foreground service for long batches |
| Preview & export | Media3 player (`0.75x ~ 2.0x` speed + `±5s`), 1-tap save to `Music/SoundCut/`, SAF save, share | Handles audio focus & headphone unplug pause; supports multi-select batch save & share |
| Library & settings | Filename search, format/saved filters, rename, cache cleanup, EN/ZH locales, Light/Dark themes | Live zero-flash locale & theme switching; triple-tap *About → Version* to export sanitized logs |

---

## Key capabilities

**Media pipeline** — Built directly on `MediaExtractor`, `MediaCodec`, and `MediaMuxer` with bounded `32 ~ 64 KB` streaming buffers so memory usage stays flat regardless of video size. When a hardware codec rejects non-standard parameters, `CodecSupport` automatically falls back to AOSP software codecs with a 15-second stall watchdog. Full codec parameters are documented in [docs/AUDIO_SPECS.md](docs/AUDIO_SPECS.md).

**Concurrency & atomic storage** — `ExtractionTaskCoordinator` atomically reserves the task slot before awaiting DataStore preferences and locks an immutable settings snapshot per task. Outputs are written to private `tmp/`, verified by `OutputValidator` (non-empty, audio-only, valid codec), and atomically renamed into `extracted/`. History metadata uses dual-file self-healing persistence (`records.json` + `records.json.bak`), ensuring cancellations or crashes never leave partial files behind.

---

## Layout

```
app/src/main/java/com/soundcut/app/
  data/                 DataStore preferences, self-healing history store, storage stats, rotating logs
  export/               FileProvider sharing, MediaStore Music/SoundCut export, SAF document writer
  i18n/                 Component-level bilingual runtime (AppI18n / UiText / ProvideAppI18n)
  media/                Track probing, unified PCM decoder, 5 format pipelines, waveform & DSP
  model/                Formats, encoding presets, task states, and audio record models
  playback/             Media3 local preview player and clipped range audition
  service/              On-demand mediaProcessing foreground service for background extraction
  task/                 Single-task and batch queue coordinator
  ui/                   Lottie splash, welcome, workbench, library, settings, and floating notices
app/src/test/           JVM unit tests and bilingual static build gate
app/src/androidTest/    Device media pipeline & UI instrumented tests (with assets test samples)
docs/                   PRD, architecture, audio specs, test plan, and third-party notices
scripts/                Cross-platform packaging, keystore signing, quality gate, and sample scripts
```

---

## Documentation

| Doc | Audience | Notes |
|:----|:---------|:------|
| This file | Users / Developers | Build, install, highlights, and capability overview |
| [docs/PRD.md](docs/PRD.md) | Product / Design | User flows, screen hierarchy, and accessibility rules |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Developers | Package layout, task state machine, and media pipeline |
| [docs/AUDIO_SPECS.md](docs/AUDIO_SPECS.md) | Media engineers | Codec bitrates, DSP algorithms, and verified container matrix |
| [docs/TEST_PLAN.md](docs/TEST_PLAN.md) | QA | Build gates, reproducible sample matrix, and device test suite |
| [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md) | Compliance | Open-source notices including `jump3r` LGPL-2.1 compliance |
| [README.md](README.md) | 中文 | Chinese readme |

The design documents under `docs/` are written in Chinese.

---

## FAQ

**Why do videos picked via *Choose from Gallery* get numeric names like `9175.m4a`?** — On Android 14+, the system Photo Picker redacts original filenames for privacy and exposes only the media ID. Use **Choose from Files** to keep the original filename, or rename the extracted item in the Library tab.

**Why is OGG unavailable on Android 8 / 9?** — OGG/Opus muxing relies on `MediaMuxer.MUXER_OUTPUT_OGG`, introduced in Android 10 (API 29). Use `M4A`, `MP3`, `WAV`, or `FLAC` on Android 8 and 9 devices.

**Are 5.1 surround or 96 kHz Hi-Res videos supported?** — Yes. `3..8` channel tracks are downmixed cleanly to stereo using ITU-R BS.775 coefficients, and non-standard sample rates are resampled with an anti-aliased Butterworth filter. Tracks exceeding 8 channels or protected by DRM report a clear unsupported-format error.

**Does deleting items in Library remove files I already saved externally?** — No. Deleting in Library or running *Clear Saved Copies* in Settings only removes internal private copies; files saved to `Music/SoundCut/` or exported via SAF remain untouched.

**`./gradlew` fails with `Permission denied` or `bad interpreter` on macOS / Linux** — For the first, run `chmod +x gradlew scripts/*.sh`. The second means CRLF line endings were introduced; `.gitattributes` pins Unix scripts to LF, so re-checkout those files.

---

## License

This project's source code is licensed under the [MIT License](LICENSE).

## Acknowledgments

- MP3 encoding uses [`de.sciss:jump3r:1.0.5`](https://repo1.maven.org/maven2/de/sciss/jump3r/1.0.5/) (a pure-Java port of LAME 3.98.4, hosted on Maven Central), licensed under **GNU LGPL v2.1**. Full compliance notes and archived upstream sources are in [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md) (also viewable in-app under *Settings → About → Open Source Licenses*).
- UI, persistence, animations, and local playback build on Jetpack Compose, Material 3, AndroidX DataStore, AndroidX Media3 ExoPlayer, and [Lottie](https://github.com/airbnb/lottie-android), all under the Apache 2.0 License.
