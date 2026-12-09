# AGENTS.md — FretLogic Engineering Guide

This file provides repository-specific guidance for AI coding agents working in **FretLogic**, an offline-first Android guitar workbench (chord voicings, harmony/circle of fifths, transposition, progression lab, interactive tablature editor, Karplus-Strong synthesis, optional AI score codecs, offline Audio-to-TAB transcription, and a 6-language static showcase website).

---

## 1. Repository & Module Architecture

```text
FretLogic/
├── app/                     # Jetpack Compose + Material 3 UI, navigation, DataStore prefs, WorkManager, update checker
│   └── src/main/kotlin/com/hujiayucc/fretlogic/
│       ├── application/     # AppContainer & DI wiring
│       ├── data/            # AppUpdateChecker (Website/GitHub dual-source + 6-locale releaseNotes)
│       ├── transcribe/      # AudioTranscribeWorker, DualTrackSyncController, TranscribePipelineFactory
│       ├── workbench/       # Core workbench state & actions
│       └── ui/              # pages/, components/, transcribe/, score/, settings/, theme/, navigation/, onboarding/
├── core/
│   ├── theory/              # Pure Kotlin/JVM music theory engine, ChordParser, VoicingGenerator, ScoreDocumentCodec
│   ├── audio/               # Real-time Karplus-Strong synth, AndroidGuitarAudioEngine, ScorePcmRenderer, WavExporter
│   ├── score/               # Score import/export codecs, optional user-configured AI client, 6-locale strings.xml
│   └── transcribe/          # Offline Audio-to-TAB: C++ SpeexDSP resampler (NDK/CMake), AudioSignalConditioner,
│                            # BasicPitchOnnxTranscriber (assets/models/basic_pitch_nmp.onnx), HtdemucsGuitarSeparator,
│                            # DefaultGuitarNoteCleaner, AcousticOnsetAnalyzer, DefaultRhythmQuantizer,
│                            # ChromaChordDetector, ViterbiTabMapper, SamePitchStringSwitcher
├── docs/releases/           # Optional 6-language release notes JSON (<tag>.json or v<version>.json)
├── gradle/libs.versions.toml# Single version catalog for all plugins and dependencies
├── scripts/                 # Verification & release automation scripts
├── websize/                 # 6-language static website (index.html, js/app.js, subsetted WOFF2 fonts, latest.json)
└── .github/workflows/       # build-release.yml (tag-triggered APK release) & pages.yml (GitHub Pages deploy)
```

### Hard Module Boundaries
- **`:core:theory` MUST stay pure JVM** (`org.jetbrains.kotlin.jvm`). Never add Android framework or AndroidX dependencies to `:core:theory`.
- **Single version catalog**: All dependency and plugin versions live in `gradle/libs.versions.toml`. Do not hardcode dependency versions in module `build.gradle.kts` files.
- **AGP 9.5.3 Built-in Kotlin**: Android modules use built-in Kotlin from AGP `9.5.3` — do **not** apply `org.jetbrains.kotlin.android`. Use `kotlin-test-junit` (`libs.kotlin.test`) for JVM tests.

---

## 2. Toolchain & Host Environment

- **Toolchain**: Gradle `9.9.3`, AGP `9.5.3`, Kotlin `2.5.0`, JDK `17` (Temurin 17 in CI), `compileSdk 37.2`, `minSdk 26`, `targetSdk 37`, `buildTools 37.0.0`, `ndk 27.0.12077973`, `cmake 3.22.1`, Compose BOM `2026.12.00` (Material 3 `1.5.0`), ONNX Runtime `1.32.0`.
- **`gradle.properties` ARM64 override**: `gradle.properties` sets `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2` for Ubuntu ARM64 build hosts and `org.gradle.jvmargs=-Xmx3072m -XX:MaxMetaspaceSize=768m`. On x86_64 Linux, macOS, or Windows, override on the CLI instead of editing `gradle.properties`:
  ```bash
  ./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
  ```
- **Host JNI build for `:core:transcribe` unit tests**: On Linux, `:core:transcribe:buildHostTestResampler` automatically compiles `core/transcribe/src/main/cpp/resampler_jni.cpp` + `speexdsp/resample.c` with `clang`/`clang++` into `libfretlogic_resampler.so` before JVM unit tests run.
- **ARM64 `adb` gotcha**: If `/opt/android-sdk/platform-tools/adb` is x86_64 on an ARM64 host, use system `adb` (`/usr/bin/adb`) and `am instrument` directly rather than Gradle `connectedDebugAndroidTest`.

---

## 3. Core Engineering Invariants

1. **Offline-first & Privacy-first**:
   - No accounts, ads, analytics, or background telemetry.
   - Network requests are allowed **only** when explicitly initiated by the user (optional AI requests in `:core:score`, optional HTDemucs stem model download in `:core:transcribe`, manual update check in `AppUpdateChecker`).
2. **Six-Locale Synchronization (`en`, `zh-Hans`, `zh-Hant`, `ja`, `es`, `ko`)**:
   - Any user-facing Android string change MUST be synchronized across all 6 `values*` directories in both `app/src/main/res/` and `core/score/src/main/res/`:
     - `values/strings.xml` (`en`)
     - `values-b+zh+Hans/strings.xml` (`zh-Hans`)
     - `values-b+zh+Hant/strings.xml` (`zh-Hant`)
     - `values-ja/strings.xml` (`ja`)
     - `values-es/strings.xml` (`es`)
     - `values-ko/strings.xml` (`ko`)
   - Always run `python3 -B scripts/verify_i18n.py` after touching string resources.
   - Root documentation (`README*.md`, `CONTRIBUTING*.md`) and `websize/js/app.js` also maintain 6-locale parity. If new CJK characters are added to `websize/`, update the subsetted WOFF2 fonts in `websize/fonts/` and preserve `websize/fonts/OFL.txt`.
3. **Zero Warnings & Modern Compose / Material 3 APIs**:
   - Keep **0 Kotlin compiler warnings** and **0 Android Lint errors**.
   - Follow Compose 1.13 / Material 3 1.5 conventions already adopted in `:app`: use `FretSlider` (`SliderState`), `OutlinedSecureTextField`, `BasicTextField(state)`, and `LocalResources.current` instead of deprecated APIs.
4. **Audio-to-TAB (`:core:transcribe`) Quality Guardrails**:
   - Keep `RawNoteEvent`, `RawTranscription`, and `TranscriptionConfig` serialization backward-compatible (always provide default values for new `@Serializable` fields so cached drafts in `transcribe_raw/` continue to load).
   - Keep `BasicPitchOnnxTranscriber(guitarMode = false)` bit-compatible with `GoldenAlignmentTest` (`F1 >= 0.98` against Python reference). Production uses `guitarMode = true`.
   - Never special-case golden fixture IDs (`01_single_note_scale`..`05_half_step_down`) in production algorithms; tune only general acoustic/musical parameters and verify with `GroundTruthAccuracyBenchmarkTest`.
   - Maintain `< 100 ms` live recompute latency on 3-minute drafts (`FingeringAndBenchmarkTest`) and preserve 16 KB ELF page alignment (`0x4000`) across all 5 ABI APK splits (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, `universal`) when updating native libraries.

---

## 4. Standard Verification Commands

Run the checks matching your change scope before finishing:

```bash
# 1. Six-locale Android string key & format-placeholder parity (app + core:score)
python3 -B scripts/verify_i18n.py

# 2. Core + App JVM unit tests (includes GoldenAlignmentTest, GroundTruthAccuracyBenchmarkTest,
#    FingeringAndBenchmarkTest, SpeexResamplerChirpTest, AppUpdateCheckerTest)
./gradlew :core:theory:test :core:transcribe:testDebugUnitTest :app:testDebugUnitTest --console=plain

# 3. Synthesized WAV verification (after running :core:audio unit tests)
./gradlew :core:audio:testDebugUnitTest --console=plain
python3 -B scripts/verify_audio.py

# 4. Android Lint & Debug APK build
./gradlew :app:lintDebug :app:assembleDebug --console=plain

# 5. Static website syntax check (when touching websize/)
node --check websize/js/app.js

# 6. Optional on-device Android acceptance suite (requires connected adb device)
./gradlew :app:assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

---

## 5. CI/CD, Releases & Commit Conventions

- **`.github/workflows/build-release.yml` (`Android Release`)**:
  - Triggered by pushing a version tag matching `^([1-9][0-9]*)-([0-9]+\.[0-9]+\.[0-9]+)$` (e.g., `2-1.0.1` → `versionCode=2`, `versionName=1.0.1`, title `v1.0.1`) or via `workflow_dispatch`. Pushing `main` alone does **not** trigger a release build.
  - Installs `platforms;android-37.2`, `build-tools;37.0.0`, `ndk;27.0.12077973`, `cmake;3.22.1`, builds & signs all 5 ABI APKs, verifies `.so` ABIs and v2/v3 signatures via `apksigner`, generates `SHA256SUMS.txt` and `latest.json`, uploads to GitHub Releases + optional Aliyun OSS, and syncs `websize/latest.json` back to `main`.
  - Runs `scripts/generate_release_notes.py`, which loads `docs/releases/<tag>.json` (or `v<version>.json`) if present to emit 6-language notes wrapped in `<!-- fretlogic:changelog:<locale>:begin/end -->` markers and injects `releaseNotes` + `releaseNotesI18n` into `latest.json` (parsed by `AppUpdateChecker`).
- **`.github/workflows/pages.yml` (`Deploy Pages`)**:
  - Deploys `websize/` to GitHub Pages when `websize/**` or `.github/workflows/pages.yml` changes on `main`.
  - Do **not** manually edit hashes in `websize/latest.json` unless intentionally repairing manifest fallback data.
- **Commit Messages**:
  - Use Conventional Commits (`feat:`, `fix:`, `perf:`, `refactor:`, `docs:`, `test:`, `ci:`, `chore:`, with optional scope and `!` for breaking changes), as `scripts/generate_release_notes.py` parses commit prefixes directly into release-note sections.

---

## 6. Safety & Repository Hygiene

- Never commit keystores (`*.jks`, `*.keystore`), `local.properties`, `keystore.properties`, `.env`, or API/GitHub tokens.
- Never print or persist tokens into `.git/config` or logs.
- Do not run `git commit`, `git push`, `git reset --hard`, or `rm -rf` unless explicitly instructed by the user.
