<div align="center">
  <h1>Contributing to FretLogic</h1>
  <p>Thank you for your interest in contributing to FretLogic.</p>
  <p>
    <strong>English</strong> | <a href="CONTRIBUTING.zh_CN.md">简体中文</a> | <a href="CONTRIBUTING.zh_TW.md">繁體中文</a> | <a href="CONTRIBUTING.ja.md">日本語</a> | <a href="CONTRIBUTING.es.md">Español</a> | <a href="CONTRIBUTING.ko.md">한국어</a>
  </p>
</div>

---

## Ways to Contribute

- **Report bugs**: Open an issue on [GitHub Issues](https://github.com/hujiayucc/FretLogic/issues) with your device model, Android version, app version/tag, reproduction steps, and expected vs. actual behavior. If the issue involves optional AI score transcription or repair, include the API protocol/provider type without pasting API keys or sensitive endpoints.
- **Suggest enhancements**: Share ideas for chord voicings, harmony analysis, tunings, playback techniques, TAB editing UX, or accessibility.
- **Submit Pull Requests**: Fix bugs, add music theory/audio unit tests, improve Compose UI, maintain translations, or refine the static showcase website (`websize/`).

---

## Project Architecture & Principles

Before writing code, keep the module boundaries and core product principles in mind:

```text
FretLogic/
├── app/            # Android UI (Jetpack Compose + Material 3), navigation, settings, DataStore persistence
├── core/
│   ├── theory/     # Pure Kotlin/JVM music theory engine & MIDI / MusicXML 4.0 export (keep free of Android framework dependencies)
│   ├── audio/      # Real-time guitar synthesis, Hi-Fi PCM/WAV/RF64 & MP3 export, C++ NDK/CMake engine (libusb + libFLAC) for exclusive USB DAC
│   ├── score/      # Score codecs (TAB/ChordPro/JSON) & optional user-configured AI client
│   └── transcribe/ # Offline Audio-to-TAB pipeline (Basic Pitch ONNX, C++ DSP via NDK/CMake, optional HTDemucs)
├── docs/
│   ├── releases/   # Optional 6-language release notes JSON consumed by Android Release CI
│   └── verification/ # Verification guides for Hi-Fi USB DAC, notation exports, and profile builds
├── scripts/        # Automation & checks (verify_i18n.py, verify_audio.py, verify_hifi.sh, verify_score_exports.py, verify_device.sh, profile_release.sh, generate_release_notes.py)
└── websize/        # Static website (en / zh-CN / zh-TW / ja / es / ko, subsetted WOFF2 fonts, latest.json)
```

### Guardrails
1. **Offline-first & Privacy-first**: FretLogic has no accounts, no ads, no analytics, and no background cloud telemetry. External network requests must only occur when explicitly triggered by the user (e.g., AI score requests in `:core:score`, optional preset stem model downloads in `:core:transcribe`, or manual update checks against the chosen node).
2. **Pure theory core**: `:core:theory` uses `org.jetbrains.kotlin.jvm`. Avoid introducing Android SDK dependencies into `:core:theory`.
3. **Six-locale synchronization**: All user-facing Android string resources must stay synchronized across all 6 locales in both `app/src/main/res/` and `core/score/src/main/res/` (verified by `python3 -B scripts/verify_i18n.py`):
   - `values/strings.xml` (English)
   - `values-b+zh+Hans/strings.xml` (Simplified Chinese)
   - `values-b+zh+Hant/strings.xml` (Traditional Chinese)
   - `values-ja/strings.xml` (Japanese)
   - `values-es/strings.xml` (Spanish)
   - `values-ko/strings.xml` (Korean)
4. **No secrets or local overrides in commits**: Never commit keystores (`*.jks`, `*.keystore`), `local.properties`, `keystore.properties`, `.env`, or API tokens.

---

## Development Setup

### Prerequisites
- **JDK**: Java 17 (Temurin 17 in CI)
- **Android SDK**: `platforms;android-37.2`, `build-tools;37.0.0`, `ndk;27.0.12077973`, and `cmake;3.22.1` (AGP `9.5.3`, Kotlin `2.5.0`, Gradle `9.9.3`; versions centralized in `gradle/libs.versions.toml`)
- **Python 3**: Used by verification and release-notes scripts in `scripts/`
- **Node.js** *(optional)*: Useful for syntax checking `websize/js/app.js` when editing the website
- **Host native & export validation tools** *(optional, Linux)*: `clang++`, `libusb`, and `ffmpeg` for `scripts/verify_hifi.sh`; Python packages `mido`, `lxml`, and `verovio` for `scripts/verify_score_exports.py`

### Build Note (`gradle.properties`)
`gradle.properties` sets `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2` for Ubuntu ARM64 build hosts. On x86_64 Linux, macOS, or Windows environments, pass your SDK's `aapt2` path on the command line instead of committing changes to `gradle.properties`:

```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
```

---

## Verification & Testing

Run the relevant checks before opening a Pull Request:

```bash
# 1. Verify string key & format placeholder parity across en / zh-Hans / zh-Hant / ja / es / ko
python3 -B scripts/verify_i18n.py

# 2. Run JVM unit tests (includes theory and audio synthesis tests)
./gradlew :core:theory:test testDebugUnitTest

# 3. Verify synthesized WAV outputs generated by unit tests (in core/audio/build/test-audio)
python3 -B scripts/verify_audio.py

# 4. Run Android Lint and build Debug APKs
./gradlew :app:lintDebug assembleDebug
```

Optional on-device instrumentation verification (requires a connected device/emulator with `adb`; defaults to `FRETLOGIC_DEVICE=127.0.0.1:33445`):

```bash
./gradlew assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

Optional Hi-Fi, notation-export, and profile checks (see `docs/verification/README.md` and `docs/verification/HiFi.md`):

```bash
# Host Hi-Fi native + FLAC/DSD/USB verification (Linux)
bash scripts/verify_hifi.sh

# MIDI & MusicXML 4.0 ecosystem export verification
./gradlew :core:theory:test --tests '*EcosystemExportTest'
python3 -B scripts/verify_score_exports.py /path/to/musicxml-4.0-schema

# Profileable release-like build for performance profiling
./gradlew :app:assembleProfile
```

If you modify `websize/`:
- Validate JS syntax with `node --check websize/js/app.js`.
- Keep all keys balanced across `en`, `zh-CN`, `zh-TW`, `ja`, `es`, and `ko` in `websize/js/app.js` and `websize/index.html`.
- Keep subsetted fonts in `websize/fonts/` updated if new CJK characters are added to the website copy, and preserve `websize/fonts/OFL.txt`.
- Do not manually edit `websize/latest.json` release hashes unless intentionally fixing manifest fallback data; release workflows update it automatically on tag builds.

---

## GitHub Actions & Release Workflow

FretLogic automates releases and website deployments through two workflows under `.github/workflows/`:

### 1. Android Release ([build-release.yml](.github/workflows/build-release.yml))
- **Triggers**: Pushing a version tag matching `^([1-9][0-9]*)-([0-9]+\.[0-9]+\.[0-9]+)$` (for example `2-1.0.1` → `versionCode=2`, `versionName=1.0.1`, release title `v1.0.1`), or manually running `workflow_dispatch` with a `tag` input.
- **Build & Verification**: Runs on `ubuntu-latest` with Temurin JDK 17, installs `platforms;android-37.2`, `build-tools;37.0.0`, `ndk;27.0.12077973`, and `cmake;3.22.1`, and builds with `./gradlew :app:assembleRelease` (`-Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"`, `-PreleaseVersionCode`, `-PreleaseVersionName`). The workflow then verifies all 5 APK outputs (`arm64-v8a`, `universal`, `armeabi-v7a`, `x86_64`, `x86`) for exact `.so` ABI packaging and APK Signature Scheme v2/v3 via `apksigner`, generating `SHA256SUMS.txt` and `latest.json`.
- **Multilingual Release Notes**: Runs `python3 -B scripts/generate_release_notes.py` against the previous app version tag (ignoring non-app tags and skipping `chore(web): update release manifest`). If `docs/releases/<tag>.json` (or `docs/releases/v<version>.json`) exists, it renders 6-language notes (`en` expanded + `zh-Hans` / `zh-Hant` / `ja` / `es` / `ko` collapsed) and writes both `releaseNotes` and `releaseNotesI18n` into `latest.json`; otherwise it falls back to auto-categorized English Conventional Commits (plus optional annotated tag or `CHANGELOG.md` highlights). Maintainers can scaffold a 6-language template before tagging:
  ```bash
  python3 -B scripts/generate_release_notes.py --tag <tag> --repo hujiayucc/FretLogic --dump-template docs/releases/<tag>.json --out-body /tmp/release-notes.md
  ```
- **Publishing & Secrets**: Publishes the 5 APKs, `SHA256SUMS.txt`, and `latest.json` to GitHub Releases. Signing requires `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` (or `ANDROID_*` aliases). If `OSS_ACCESS_KEY_ID`, `OSS_ACCESS_KEY_SECRET`, `OSS_BUCKET`, and `OSS_ENDPOINT` (with optional `OSS_PREFIX` and `OSS_PUBLIC_BASE_URL`) are configured, artifacts and `latest.json` are also uploaded to Aliyun OSS. Finally, the workflow syncs `websize/latest.json` back to `main` and dispatches `pages.yml`.

### 2. Deploy Pages ([pages.yml](.github/workflows/pages.yml))
- **Triggers**: Pushes to `main` modifying `websize/**` or `.github/workflows/pages.yml`, manual `workflow_dispatch`, or automatic dispatch from `build-release.yml` after updating `websize/latest.json`.
- **Action**: Uploads `websize/` as a Pages artifact and deploys directly to GitHub Pages.

---

## Pull Request & Commit Guidelines

1. **Fork & branch**: Fork the repository and create a focused branch from `main`.
2. **Commit messages**: Follow Conventional Commits style matching the repository history (parsed automatically by `scripts/generate_release_notes.py` during releases):
   - `feat:` / `fix:` / `perf:` / `refactor:` / `docs:` / `test:` / `ci:` / `chore:` (optional scope such as `chore(web): ...`, and `!` for breaking changes).
3. **Keep PRs focused**: Avoid mixing unrelated formatting or documentation changes into functional PRs.
4. **Describe verification**: State what modules changed and which Gradle/script checks you ran locally.
5. **Releases**: Version tags follow `<versionCode>-<versionName>` (e.g., `2-1.0.1`) and trigger `.github/workflows/build-release.yml` (see [GitHub Actions & Release Workflow](#github-actions--release-workflow)). Contributors do not need to bump `versionCode`/`versionName` or edit release tags in feature/fix PRs.

---

## License & Contact

By contributing to FretLogic, you agree that your contributions will be licensed under the **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**.

- Website: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- Website Mirror: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- Issues: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- Contact: `hujiayucc@qq.com`
