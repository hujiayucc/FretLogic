<div align="center">
  <img src="docs/assets/fretlogic-preview.webp" width="100%" alt="FretLogic" />
  <h1>FretLogic</h1>
  <p>An offline-first Android guitar workbench featuring <strong>100% local Audio-to-TAB transcription</strong> (on-device ONNX Basic Pitch + optional HTDemucs guitar stem separation), ergonomic chord voicings, Circle of Fifths harmony, smart capo transposition, progression practice, and interactive TAB &amp; numbered-notation editing.</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="Website" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5.0" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 License" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <strong>English</strong> | <a href="README.zh_CN.md">简体中文</a> | <a href="README.zh_TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.es.md">Español</a> | <a href="README.ko.md">한국어</a>
  </p>

  <p>
    <strong><a href="https://github.com/hujiayucc/FretLogic/releases/latest">⬇ Download Latest APK (GitHub Releases)</a></strong> · <a href="https://fretlogic.hujiayucc.cn/">Direct Mirror (Official Website)</a><br />
    <sub>Install <code>app-release-arm64-v8a.apk</code> (recommended for modern 64-bit Android devices) or <code>app-release-universal.apk</code>.</sub>
  </p>
</div>

---

## Screenshots

<p>Real-device captures in the <strong>Fireflies</strong> (Liquid Glass) dark theme (also featured on the <a href="https://fretlogic.hujiayucc.cn/">official website</a> / <a href="websize/">websize/</a>):</p>

<table>
  <tr>
    <td align="center"><img src="websize/assets/images/chords-dark.webp" width="190" alt="Chord Explorer (Dark)" /><br /><sub>Chord Explorer</sub></td>
    <td align="center"><img src="websize/assets/images/harmony-dark.webp" width="190" alt="Harmony &amp; Circle of Fifths (Dark)" /><br /><sub>Harmony &amp; Circle of Fifths</sub></td>
    <td align="center"><img src="websize/assets/images/tab-dark.webp" width="190" alt="Interactive TAB &amp; Numbered Notation (Dark)" /><br /><sub>TAB &amp; Numbered Notation</sub></td>
    <td align="center"><img src="docs/assets/audio-to-tab-demo.webp" width="190" alt="Offline Audio-to-TAB Dual-Track Playback Demo (Dark)" /><br /><sub>Audio-to-TAB Dual-Track Demo</sub></td>
  </tr>
</table>

<p align="center">
  <sub>▶ Watch full 69s dual-track Audio-to-TAB &amp; guitar-synth demo with audio: <a href="https://fretlogic.hujiayucc.cn/#demo">Official Website Player</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-dark.mp4">Dark MP4</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-light.mp4">Light MP4</a></sub>
</p>

<details>
  <summary>More dark screens &amp; Light Mode gallery</summary>
  <br />
  <p><strong>Additional Dark Mode screens</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/transpose-dark.webp" width="200" alt="Transposition &amp; Capo (Dark)" /><br /><sub>Transposition &amp; Capo</sub></td>
      <td align="center"><img src="websize/assets/images/progression-dark.webp" width="200" alt="Progression &amp; TAB Lab (Dark)" /><br /><sub>Progression &amp; TAB Lab</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-dark.webp" width="200" alt="Offline Audio-to-TAB Dual-Track Sync (Dark)" /><br /><sub>Offline Audio-to-TAB</sub></td>
    </tr>
  </table>
  <p><strong>Light Mode gallery</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/chords-light.webp" width="200" alt="Chord Explorer (Light)" /><br /><sub>Chord Explorer</sub></td>
      <td align="center"><img src="websize/assets/images/harmony-light.webp" width="200" alt="Harmony &amp; Circle of Fifths (Light)" /><br /><sub>Harmony &amp; Circle of Fifths</sub></td>
      <td align="center"><img src="websize/assets/images/transpose-light.webp" width="200" alt="Transposition &amp; Capo (Light)" /><br /><sub>Transposition &amp; Capo</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/assets/images/progression-light.webp" width="200" alt="Progression &amp; TAB Lab (Light)" /><br /><sub>Progression &amp; TAB Lab</sub></td>
      <td align="center"><img src="websize/assets/images/tab-light.webp" width="200" alt="Interactive TAB &amp; Numbered Notation (Light)" /><br /><sub>TAB &amp; Numbered Notation</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-light.webp" width="200" alt="Offline Audio-to-TAB Dual-Track Sync (Light)" /><br /><sub>Offline Audio-to-TAB</sub></td>
    </tr>
  </table>
</details>

---

## Features

### Why FretLogic?
- **100% Offline & Zero Telemetry**: No accounts, ads, analytics, or cloud sync—all scores, recordings, and models stay on your device.
- **On-Device Audio-to-TAB & Stem Isolation**: Local Basic Pitch (ONNX) transcription + optional HTDemucs 6-stem guitar separation with dual-track waveform sync review.
- **Ergonomic Chord & Harmony Engine**: Real-time playable voicings across any tuning or capo, interactive Circle of Fifths, modulation analysis, and voice-leading optimization.
- **TAB, Numbered Notation & Chord Sheets**: Switch between six-line TAB, numbered notation (`1=C`), rhythm, and chord sheets; import via ML Kit OCR, ChordPro, JSON, or optional BYOK cloud AI.
- **Hi-Fi Guitar Synth, Exclusive USB DAC & Multi-Format Export**: Real-time Karplus-Strong synthesis up to `768 kHz` (`16/24/32-bit` integer & `32-bit` float), exclusive USB DAC & local lossless playback, plus WAV/RF64, MP3, MIDI, MusicXML 4.0, and score project export.

### 1. Chord Explorer
- **Real-time voicing generation**: Ranks ergonomic guitar fingerings across standard, alternate, and custom tunings with full capo support (keep shape or keep sounding pitch).
- **Multiple views**: Interactive chord diagram (swipe horizontally to browse positions), full 15-fret fretboard with scale overlays, and rhythm TAB view.
- **Reverse chord finder**: Tap frets across strings on the fretboard to identify chords and intervals.
- **Custom chords & scales**: Build custom chord qualities and custom scale overlays by required/optional intervals, and bookmark favorite chords.

### 2. Harmony & Circle of Fifths
- **Interactive Circle of Fifths**: Tap or drag to switch keys and modes (Major, Natural Minor, Harmonic Minor, Dorian, Mixolydian), or long-press `F#/Gb` to toggle enharmonic spelling.
- **Diatonic & chromatic relations**: Inspect triads and seventh chords, harmonic functions (`T` / `S` / `D`), secondary dominants, borrowed chords, tritone substitutions, and common tones.
- **Modulation analysis**: Select a target key to view pivot chords, dominant bridge chords, and enharmonic modulation paths.

### 3. Transposition & Capo Calculator
- **Side-by-side comparison**: Compare progression templates or custom Roman numeral formulas across base and target keys with compact chord diagrams.
- **Smart capo suggestions**: Automatically ranks capo positions by open-chord count and barre reduction, and applies the chosen key, capo, and progression with one tap.

### 4. Progression & TAB Lab
- **Progression builder**: Edit bars using chord symbols or Roman numerals (e.g., `ii7`, `V7`, `Imaj7`), choose from built-in presets, or save custom progressions.
- **Voice-leading optimization**: Optimizes fret movement and harmony smoothness with ergonomic or strict-harmony profiles and step-by-step reports.
- **Practice playback**: Adjustable BPM, rhythm patterns, loop, metronome, count-in, and an interactive playing-technique demo library.

### 5. Interactive Scores, Offline Audio-to-TAB & Multi-Notation Editor
- **Offline Audio-to-TAB transcription**: Convert local audio files or live microphone recordings into editable TAB drafts 100% locally via Basic Pitch (ONNX) + SpeexDSP resampling, with optional HTDemucs 6-stem guitar isolation.
- **Dual-track sync review, low-confidence checks & loop-ramp practice**: Audition original audio alongside synthesized TAB with pitch-preserving speed (`0.50x`–`1.00x`), A-B loop, and mix balance; review flagged low-confidence bars, practice selected measures with progressive loop-and-ramp tempo stepping (synth or dual-track), keep/relink unavailable source audio, and tweak BPM, beat-1 waveform offset, grid, tuning/capo, and string assignment live without re-running AI inference.
- **Six-line TAB, numbered notation & chord-sheet modes**: Switch seamlessly between six-line TAB, full **numbered notation** (`1=Key` header, octave dots, underlines/augmentation lines, grace notes, tuplets, dynamics, and repeats), rhythm notation, and chord sheets; import from images (on-device ML Kit OCR), text/ChordPro, JSON, or optional BYOK cloud AI.
- **Capo-aware chord references (`X`), techniques & layered instruments**: Place multiple chord marks per measure with capo-relative `X` playback, tap strings for inline fret input with connected strum/arpeggio sweep arrows, render and edit cross-measure guitar playing techniques, assign per-measure instruments for layered multi-instrument playback, batch-edit multi-selected measures, and undo freely.
- **Export & Score Projects**: Export high-resolution **WAV / RF64** (up to `768 kHz`, `16/24/32-bit` integer & `32-bit` float), **MP3** (`48 kHz / 192 kbps`), **MIDI**, **MusicXML 4.0** (with compatibility report), autosaved **Score Project ZIP** packages (with optional user-approved trimmed audio clip), or structured **JSON**.

<details>
  <summary>Supported audio formats, live-recompute controls &amp; optional AI protocols</summary>

- **Audio input & stem separation**: Supports `WAV` / `MP3` / `M4A` / `FLAC` / `OGG` (with clip range trimming and 10-minute safety guard) plus live microphone recording; optional HTDemucs supports in-app official prebuilt presets, local `.onnx` import, or custom HTTPS URLs with SHA-256 verification.
- **Dual-track, practice & live-recompute controls**: Media3 ExoPlayer pitch-preserving playback (`0.50x` / `0.75x` / `1.00x`), A-B loop, progressive loop-and-ramp practice across selected measures, low-confidence bar review queue, and audio/TAB mix balance; instant `< 100 ms` recompute for BPM (auto / `0.5x` / `2x` / Tap Tempo), beat-1 offset (interactive waveform drag + `±10 ms`), grid (`1/16`, `1/8`, `1/8T`), time signature, tuning/capo, onset sensitivity, measure chord detection, and one-tap same-pitch string switching.
- **Optional BYOK AI transcription/repair**: Supports resumable AI checkpoints, Markdown live stream preview, OpenAI Chat, OpenAI Responses, Anthropic Claude, Google Gemini, built-in provider presets & personal plans (Poe, NanoGPT, Mistral, MiniMax, Ollama Cloud, Hugging Face, OpenRouter, ChatGPT OAuth), optional local USB GitHub Copilot bridge ([scripts/copilot/README.md](scripts/copilot/README.md)), and custom compatible relay hubs.

</details>

### Audio, Themes & Library
- **Hi-Fi on-device guitar engine, USB DAC & lossless playback**: Acoustic Steel, Nylon Classical, Electric Clean, Electric Overdrive, and Fingerstyle Bass with configurable sample rates (`Auto` and `22.05 kHz`–`768 kHz`) and bit depths (`16/24/32-bit` integer & `32-bit` float), wireless audio presets with live output route display, **exclusive USB DAC output (UAC1/UAC2)**, **local lossless playback** (stereo WAV/FLAC plus experimental DSF/uncompressed DFF via Native DSD or DoP), and Android **`MediaSession`** controls with system media notifications / Music Island integration and optional **background playback** (`mediaPlayback` foreground service, disabled by default).
- **Themes & navigation**: Fireflies (Liquid Glass), Classic Studio, Cyber Neon, Industrial Mono, and Material You (Dynamic Monet); Light/Dark/System modes; Fixed/Floating/Compact navigation styles; Left-handed fretboard & diagram mirroring.
- **Custom library & backup**: Rename or delete saved custom tunings, chord types, scales, and progressions; export/import/share JSON backups via SAF or clipboard.

---

## Project Structure

```text
FretLogic/
├── app/            # Android UI (Jetpack Compose + Material 3), navigation, settings, persistence
├── core/
│   ├── theory/     # Pure Kotlin music theory engine (chord parser, voicings, harmony, voice leading, TAB/numbered-notation codec, MIDI & MusicXML 4.0 export)
│   ├── audio/      # Real-time guitar synth, per-measure layered playback, Hi-Fi PCM/WAV/RF64 & MP3 export, NDK/CMake libusb/libFLAC native libs, exclusive USB DAC & lossless playback, practice loop-ramp
│   ├── score/      # Optional multi-protocol AI client (OpenAI Chat/Responses, Anthropic Claude, Google Gemini, provider plans, ChatGPT OAuth, relays), resumable AI checkpoints & encrypted config store
│   └── transcribe/ # Offline Audio-to-TAB pipeline (MediaCodec/Mic decode & clip trim, SpeexDSP JNI resampler, Basic Pitch ONNX, optional HTDemucs, rhythm & Viterbi TAB mapper, review analyzer)
├── docs/
│   ├── releases/   # Optional 6-language release notes JSON consumed by release CI
│   └── verification/ # Profiling, MIDI/MusicXML export, review & Hi-Fi verification records
├── scripts/        # Verification, profiling & model scripts (i18n parity, audio/Hi-Fi/export/APK ELF checks, Profile sampling, Basic Pitch / HTDemucs ONNX export, Golden alignment & personal Copilot USB bridge)
└── websize/        # Static showcase website (en / zh-CN / zh-TW / ja / es / ko, light/dark sync, Web Audio demo, screenshots)
```

---

## Tech Stack & Requirements

- **Android**: Min SDK 26 (Android 8.0+), Target/Compile SDK 37
- **Language**: Kotlin `2.5.0` (JVM Target 17)
- **UI**: Jetpack Compose (BOM `2026.12.00`), Material 3
- **Persistence**: AndroidX Preferences DataStore `1.3.0`, `kotlinx-serialization-json` `1.13.0`
- **On-device OCR**: Google ML Kit Latin Text Recognition `16.0.1`
- **On-device Audio-to-TAB**: ONNX Runtime Mobile `1.32.0` (16 KB page-aligned), Spotify Basic Pitch (`Apache-2.0`), SpeexDSP (`BSD-3-Clause`), AndroidX WorkManager `2.12.0`, Media3 ExoPlayer `1.11.1` (optional on-demand HTDemucs `MIT` stem separation)
- **Hi-Fi Audio & Export**: `libusb 1.0.30` (`LGPL-2.1+`, dynamically linked `libfretlogic_usb.so`), `libFLAC 1.5.0` (`BSD-3-Clause`), `jump3r 1.0.5` (`LGPL-2.1+` MP3 encoder), optional USB Host (`android.hardware.usb.host`)
- **Native Build**: Android NDK `27.0.12077973`, CMake `3.22.1` (for `:core:transcribe` SpeexDSP JNI resampler and `:core:audio` `libusb` / `libFLAC` Hi-Fi native libraries, all 16 KB page-aligned)
- **Build System**: Gradle `9.9.3` / Android Gradle Plugin `9.5.3`

---

## Build & Test

```bash
# Run all JVM unit tests
./gradlew :core:theory:test testDebugUnitTest

# Run Android Lint
./gradlew :app:lintDebug

# Build debug APKs (ABI splits + universal)
./gradlew assembleDebug

# Build instrumentation test APK
./gradlew assembleDebugAndroidTest
```

For signed release builds, set either `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`, or `ANDROID_KEYSTORE_PATH` and the corresponding `ANDROID_*` environment variables, then run:

```bash
./gradlew assembleRelease
```

### Optional Guitar Stem-Separation Model (`htdemucs_6s`)

To isolate guitar tracks before Audio-to-TAB transcription, select the official prebuilt INT8 ONNX preset (`htdemucs_6s_qint8.onnx`, `190.8 MB`, MIT License) directly inside the app (`GitHub Release` or `Aliyun OSS Mirror`), import a local `.onnx` file, or paste any compatible HTTPS URL.

<details>
  <summary>Self-export, download mirrors, SHA-256 &amp; custom ONNX contract</summary>

- **Prebuilt model**: `htdemucs_6s_qint8.onnx` (`190.8 MB`, MIT License, exported from Meta `facebookresearch/demucs` `htdemucs_6s` with real-valued STFT/iSTFT for Android ONNX Runtime Mobile)
- **GitHub Release**: `https://github.com/hujiayucc/FretLogic/releases/download/models-htdemucs-v1/htdemucs_6s_qint8.onnx`
- **Aliyun OSS Mirror**: `https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/htdemucs_6s_qint8.onnx`
- **SHA-256**: `7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c`
- **Self-export / custom `.onnx` contract**: Run `python3 scripts/export_htdemucs_onnx.py`. Custom models must accept a single `float32` input `[1, 2, 343980]` (44.1 kHz stereo, zero `complex64` ops) and output `[1, 2, 343980]` (guitar-only) or `[1, 6, 2, 343980]` (6-stem, guitar at index `4`).

</details>

---

## Privacy & Offline Design

FretLogic is designed to work completely offline with **no accounts, no ads, no analytics, and no cloud sync**. All preferences, favorites, latest score drafts, audio transcriptions, microphone recordings, imported project audio, and custom music data stay in private on-device storage until replaced or discarded; project exports include only the selected audio clip with your approval. Network requests are only sent when you explicitly trigger optional cloud AI score transcription/repair, manual app update checks (`Website` or `GitHub`), or optional stem-separation model downloads (official preset or user-supplied HTTPS URL).

---

## Contributing

Contributions are welcome, including bug reports, feature suggestions, translations, documentation, and pull requests. Please review [CONTRIBUTING.md](CONTRIBUTING.md) for module boundaries, local verification commands, and commit/PR guidelines before submitting.

---

## License

Copyright (C) 2026 HUJIAYUCC

Licensed under the [GNU General Public License v3.0](LICENSE).

Bundled offline transcription and audio/Hi-Fi components (Spotify Basic Pitch `Apache-2.0`, ONNX Runtime `MIT`, SpeexDSP `BSD-3-Clause`, AndroidX WorkManager & Media3 `Apache-2.0`, `libusb 1.0.30` `LGPL-2.1+` dynamically linked as `libfretlogic_usb.so`, `libFLAC 1.5.0` `BSD-3-Clause`, and `jump3r 1.0.5` `LGPL-2.1+`) are GPL-3.0 compatible; full license notices are packaged inside the APK (`assets/audio_licenses.json`, `assets/licenses/`, and `assets/models/BASIC_PITCH_LICENSE.txt`) and can all be viewed offline in-app under **Third-Party SDK and Component List** → **View open-source licenses**.

- Website: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/) ([websize/](websize/))
- Website Mirror: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- Repository: [https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- Releases: [https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases) (Direct OSS mirror available on the website)
- Issues: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- Contact: `hujiayucc@qq.com`
