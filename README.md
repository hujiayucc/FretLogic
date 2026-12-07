<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="128" height="128" alt="FretLogic" />
  <h1>FretLogic</h1>
  <p>An offline-first Android guitar workbench for chord fingerings, harmony analysis, transposition, progression practice, and interactive tablature editing.</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="Website" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 License" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <strong>English</strong> | <a href="README.zh_CN.md">简体中文</a> | <a href="README.zh_TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.es.md">Español</a> | <a href="README.ko.md">한국어</a>
  </p>
</div>

---

## Screenshots

<p>Real-device captures in the <strong>Fireflies</strong> theme across light and dark modes (also featured in the <a href="websize/">showcase website</a>):</p>

<table>
  <tr>
    <td align="center"><img src="websize/images/chords-light.webp" width="220" alt="Chord Explorer (Light)" /><br /><sub>Chord Explorer</sub></td>
    <td align="center"><img src="websize/images/harmony-light.webp" width="220" alt="Harmony &amp; Circle of Fifths (Light)" /><br /><sub>Harmony &amp; Circle of Fifths</sub></td>
    <td align="center"><img src="websize/images/transpose-light.webp" width="220" alt="Transposition &amp; Capo (Light)" /><br /><sub>Transposition &amp; Capo</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="websize/images/progression-light.webp" width="220" alt="Progression &amp; TAB Lab (Light)" /><br /><sub>Progression &amp; TAB Lab</sub></td>
    <td align="center"><img src="websize/images/tab-light.webp" width="220" alt="Interactive TAB Editor (Light)" /><br /><sub>Interactive TAB Editor</sub></td>
    <td align="center"><img src="websize/images/settings-light.webp" width="220" alt="Appearance &amp; Settings (Light)" /><br /><sub>Appearance &amp; Settings</sub></td>
  </tr>
</table>

<details>
  <summary>Dark Mode Screenshots</summary>
  <br />
  <table>
    <tr>
      <td align="center"><img src="websize/images/chords-dark.webp" width="220" alt="Chord Explorer (Dark)" /><br /><sub>Chord Explorer</sub></td>
      <td align="center"><img src="websize/images/harmony-dark.webp" width="220" alt="Harmony &amp; Circle of Fifths (Dark)" /><br /><sub>Harmony &amp; Circle of Fifths</sub></td>
      <td align="center"><img src="websize/images/transpose-dark.webp" width="220" alt="Transposition &amp; Capo (Dark)" /><br /><sub>Transposition &amp; Capo</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/images/progression-dark.webp" width="220" alt="Progression &amp; TAB Lab (Dark)" /><br /><sub>Progression &amp; TAB Lab</sub></td>
      <td align="center"><img src="websize/images/tab-dark.webp" width="220" alt="Interactive TAB Editor (Dark)" /><br /><sub>Interactive TAB Editor</sub></td>
      <td align="center"><img src="websize/images/settings-dark.webp" width="220" alt="Appearance &amp; Settings (Dark)" /><br /><sub>Appearance &amp; Settings</sub></td>
    </tr>
  </table>
</details>

---

## Features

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

### 5. Interactive Scores & TAB Editor
- **Six-line TAB & chord-sheet modes**: Create or import scores from images (on-device ML Kit OCR), text/ChordPro, JSON, or optional user-configured AI transcription/repair (supporting OpenAI Chat, OpenAI Responses, Anthropic Claude, Google Gemini, built-in provider presets, and custom relay hubs).
- **Capo-aware chord references (`X`)**: Place one or multiple chord marks per measure and enter `X` notes that play the capo-relative chord shape automatically.
- **Inline & multi-measure editing**: Tap strings for inline fret/`X` input, edit techniques with synchronized connected strum/arpeggio sweep arrows, multi-select measures to copy/cut/paste/clear/delete, and undo edits.
- **Export**: Render stereo 16-bit WAV audio or export structured JSON score documents.

### Audio, Themes & Library
- **On-device synthesized guitar engine**: Acoustic Steel, Nylon Classical, Electric Clean, Electric Overdrive, and Fingerstyle Bass with configurable audio quality (`22.05 kHz` / `44.1 kHz` / `96 kHz` / Auto).
- **Themes & navigation**: Liquid Glass, Classic Studio, Cyber Neon, Industrial Mono, and Dynamic Monet; Light/Dark/System modes; Fixed/Floating/Compact navigation styles; Left-handed fretboard & diagram mirroring.
- **Custom library & backup**: Rename or delete saved custom tunings, chord types, scales, and progressions; export/import/share JSON backups via SAF or clipboard.

---

## Project Structure

```text
FretLogic/
├── app/            # Android UI (Jetpack Compose + Material 3), navigation, settings, persistence
├── core/
│   ├── theory/     # Pure Kotlin music theory engine (chord parser, voicings, harmony, voice leading, TAB codec)
│   ├── audio/      # Real-time physical/synthesized guitar audio engine, PCM renderer, WAV exporter
│   └── score/      # Optional multi-protocol AI client (OpenAI Chat/Responses, Anthropic Claude, Google Gemini, relays) & encrypted config store
├── scripts/        # Verification scripts (i18n parity, audio checks, device verification)
└── websize/        # Static showcase website (en / zh-CN / zh-TW / ja / es / ko, light/dark sync, Web Audio demo, screenshots)
```

---

## Tech Stack & Requirements

- **Android**: Min SDK 26 (Android 8.0+), Target/Compile SDK 37
- **Language**: Kotlin `2.0.21` (JVM Target 17)
- **UI**: Jetpack Compose (BOM `2024.10.01`), Material 3
- **Persistence**: AndroidX Preferences DataStore `1.1.1`, `kotlinx-serialization-json` `1.7.3`
- **On-device OCR**: Google ML Kit Latin Text Recognition `16.0.1`
- **Build System**: Gradle `8.13` / Android Gradle Plugin `8.13.2`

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

---

## Privacy & Offline Design

FretLogic is designed to work completely offline with **no accounts, no ads, no analytics, and no cloud sync**. All preferences, favorites, and custom music data stay on your device. Optional AI score transcription/repair or manual app update checks (`Website` or `GitHub`) only send network requests when you explicitly trigger them.

---

## Contributing

Contributions are welcome, including bug reports, feature suggestions, translations, documentation, and pull requests. Please review [CONTRIBUTING.md](CONTRIBUTING.md) for module boundaries, local verification commands, and commit/PR guidelines before submitting.

---

## License

Copyright (C) 2026 HUJIAYUCC

Licensed under the [GNU General Public License v3.0](LICENSE).

- Website: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/) ([websize/](websize/))
- Website Mirror: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- Repository: [https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- Releases: [https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases) (Direct OSS mirror available on the website)
- Issues: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- Contact: `hujiayucc@qq.com`
