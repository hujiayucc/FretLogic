<div align="center">
  <h1>為弦理（FretLogic）做出貢獻</h1>
  <p>感謝你關注並願意參與弦理（FretLogic）的開發與改進。</p>
  <p>
    <a href="CONTRIBUTING.md">English</a> | <a href="CONTRIBUTING.zh_CN.md">简体中文</a> | <strong>繁體中文</strong> | <a href="CONTRIBUTING.ja.md">日本語</a> | <a href="CONTRIBUTING.es.md">Español</a> | <a href="CONTRIBUTING.ko.md">한국어</a>
  </p>
</div>

---

## 參與貢獻的方式

- **回報問題（Bug）**：前往 [GitHub Issues](https://github.com/hujiayucc/FretLogic/issues) 提交問題，請盡量附上裝置型號、Android 系統版本、應用程式版本號/Tag、重現步驟以及預期與實際表現。若涉及選用的 AI 轉譜/修補功能，請說明所選協定或服務商類型，**切勿貼上個人 API Key 或敏感介面憑證**。
- **提出功能建議**：歡迎交流和弦指法演算法、和聲分析、調弦預設、演奏技法音色、六線譜編輯體驗或無障礙改進建議。
- **提交程式碼與文件（PR）**：歡迎提交 Bug 修復、樂理/音訊單元測試、Compose UI 最佳化、多語系文案完善或官網頁面（`websize/`）改進。

---

## 專案架構與開發邊界

修改程式碼前，請先了解模組劃分與專案核心規範：

```text
FretLogic/
├── app/            # Android 介面層（Jetpack Compose + Material 3）、導覽、設定與 DataStore 儲存
├── core/
│   ├── theory/     # 純 Kotlin/JVM 樂理引擎與 MIDI / MusicXML 4.0 匯出（嚴禁引入 Android Framework 相依性）
│   ├── audio/      # 即時吉他合成、分小節多層樂器、Hi-Fi PCM/WAV/RF64 與 MP3 匯出、獨佔 USB DAC 與無損解碼 NDK/CMake 引擎（libusb + libFLAC）
│   ├── score/      # 曲譜編解碼（TAB/ChordPro/JSON）、選用使用者自訂 AI 用戶端、可續傳 AI 檢查點與廠商方案/橋接
│   └── transcribe/ # 離線音訊轉六線譜管線（Basic Pitch ONNX、NDK/CMake C++ DSP、選用 HTDemucs 分軌）
├── docs/
│   ├── releases/   # 選用 6 語言版本更新日誌 JSON（供 Android Release CI 自動讀取）
│   └── verification/ # Hi-Fi USB DAC、曲譜匯出與 Profile 效能驗證指南
├── scripts/        # 自動化與驗證腳本（verify_i18n.py、verify_audio_licenses.py、verify_web_fonts.py、subset_web_fonts.py、test_asset_checks.py、verify_audio.py、verify_debug_apks.py、verify_hifi.sh、verify_score_exports.py、prepare_guitarset.py、verify_device.sh、profile_release.sh、generate_release_notes.py、copilot/）
└── websize/        # 靜態官網頁面（zh-CN / zh-TW / en / ja / es / ko 六語、子集化 WOFF2 字型、latest.json）
```

### 核心原則
1. **離線優先與零隱私採集**：應用程式無帳號、無廣告、無數據統計、無背景遙測；外部網路請求僅允許在使用者主動觸發對應功能時發起（例如 `:core:score` 中的 AI 請求、`:core:transcribe` 中的選用分軌模型下載，或使用者手動觸發的更新偵測）。
2. **保持 `:core:theory` 純淨**：`:core:theory` 使用 `org.jetbrains.kotlin.jvm` 外掛程式建置，請勿引入 Android SDK 相關相依套件。
3. **六語資源嚴格同步**：新增或修改應用程式文案時，必須同步更新 `app/src/main/res/` 與 `core/score/src/main/res/` 下以下六個目錄並於合併前通過 `python3 -B scripts/verify_i18n.py` 驗證：
   - `values/strings.xml`（English）
   - `values-b+zh+Hans/strings.xml`（简体中文）
   - `values-b+zh+Hant/strings.xml`（繁體中文）
   - `values-ja/strings.xml`（日本語）
   - `values-es/strings.xml`（Español）
   - `values-ko/strings.xml`（한국어）
4. **嚴禁提交敏感資訊與本機設定**：切勿提交簽章金鑰庫（`*.jks`、`*.keystore`）、`local.properties`、`keystore.properties`、`.env` 或任何 Token/金鑰。

---

## 本機開發環境設定

### 基礎環境需求
- **JDK**：Java 17（CI 使用 Temurin 17）
- **Android SDK**：`platforms;android-37.2`、`build-tools;37.0.0`、`ndk;27.0.12077973` 與 `cmake;3.22.1`（AGP `9.5.3`、Kotlin `2.5.0`、Gradle `9.9.4`，相依版本統一管理於 `gradle/libs.versions.toml`）
- **Python 3**：用於執行 `scripts/` 下的本機驗證與發佈日誌產生腳本
- **Node.js** *（選用；使用 `scripts/copilot/` 需 `22.12+`）*：用於檢查 `websize/js/app.js` 語法以及測試 `scripts/copilot/` 中的個人 GitHub Copilot USB 橋接
- **宿主機原生與匯出驗證工具** *（Linux）*：Linux 下執行 `:core:transcribe:testDebugUnitTest`（透過 `buildHostTestResampler` 編譯宿主機 SpeexDSP JNI）需要 `clang` 與 `clang++`；可選安裝 `libusb`、`ffmpeg` 以執行 `scripts/verify_hifi.sh`，以及 Python 套件 `mido`、`lxml`、`verovio` 以執行 `scripts/verify_score_exports.py`

### 關於 `gradle.properties` 的建置說明
專案根目錄 [gradle.properties](gradle.properties) 中為適配 Ubuntu ARM64 環境設定了 `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2`。在 x86_64 Linux、macOS 或 Windows 開發機上建置時，建議透過命令列參數覆蓋為本機 SDK 的 `aapt2` 路徑，避免將本機路徑修改提交到倉庫：

```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
```

---

## 測試與驗證清單

提交 Pull Request 前，請依修改範圍執行以下驗證：

```bash
# 1. 驗證六語 strings.xml 一致性與內建音訊授權清單/全文
python3 -B scripts/verify_i18n.py
python3 -B scripts/verify_audio_licenses.py

# 2. 執行 JVM 單元測試（包含樂理引擎與音訊合成測試）
./gradlew :core:theory:test testDebugUnitTest

# 3. 驗證單元測試產生的 WAV 音訊輸出（位於 core/audio/build/test-audio）
python3 -B scripts/verify_audio.py

# 4. 執行全部 Android 模組 Lint 靜態檢查並建置 Debug APK
./gradlew :app:lintDebug :core:audio:lintDebug :core:score:lintDebug :core:transcribe:lintDebug assembleDebug

# 5. 驗證 5 個 Debug APK 的內建音訊授權、原生 ABI 涵蓋與 16 KB ELF 頁對齊
python3 -B scripts/verify_debug_apks.py --allow-existing-mlkit
```

如需執行實機/模擬器整合驗收（需事先連線 `adb` 裝置，`FRETLOGIC_DEVICE` 預設值為 `127.0.0.1:33445`）：

```bash
./gradlew assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

選用的 Hi-Fi、曲譜匯出與 Profile 效能驗證（詳見 `docs/verification/README.md` 與 `docs/verification/HiFi.md`）：

```bash
# 宿主機 Hi-Fi 原生引擎與 FLAC/DSD/USB 驗證（Linux）
bash scripts/verify_hifi.sh

# MIDI 與 MusicXML 4.0 生態匯出驗證
./gradlew :core:theory:test --tests '*EcosystemExportTest'
python3 -B scripts/verify_score_exports.py /path/to/musicxml-4.0-schema

# 建置用於效能取樣的 Profile 套件
./gradlew :app:assembleProfile
```

若修改涉及靜態官網 `websize/`：
- 使用 `node --check websize/js/app.js` 檢查腳本語法。
- 確保 `websize/js/app.js` 與 `websize/index.html` 中 `zh-CN`、`zh-TW`、`en`、`ja`、`es`、`ko` 六語詞條鍵一致。
- 若頁面文案新增了 CJK 字元，請執行 `python3 -B scripts/subset_web_fonts.py` 重新產生 `websize/assets/fonts/` 字型子集，安裝 `scripts/web_fonts_requirements.txt` 後執行 `python3 -B scripts/verify_web_fonts.py` 驗證字形涵蓋，並保留 `websize/assets/fonts/OFL.txt`。
- 非必要請勿手動修改 `websize/latest.json` 中的發佈雜湊；正式發版時由 CI 自動產生並回寫。

---

## GitHub Actions 與自動發佈流程

專案透過 `.github/workflows/` 下的三個工作流程自動完成品質檢查、發版與官網部署：

### 1. Android quality（[quality.yml](.github/workflows/quality.yml)）
- **觸發條件**：Pull Request、推送至 `main` 以及手動 `workflow_dispatch`。
- **檢查內容**：執行 `verify_i18n.py`、`node --check websize/js/app.js`、`verify_audio_licenses.py`、`verify_web_fonts.py` 與 `test_asset_checks.py`；執行全五模組 JVM 單元測試、四模組 `lintDebug`（要求 0 issue）並建置 Debug 與測試 APK，且任何 Kotlin 編譯警告都會導致失敗；接著驗證合成 WAV（`verify_audio.py`）、5 個 Debug APK 的內建音訊授權與 16 KB ELF 對齊（`verify_debug_apks.py --allow-existing-mlkit`）與 GuitarSet 回歸指標報告。

### 2. Android Release（[build-release.yml](.github/workflows/build-release.yml)）
- **觸發條件**：推送符合 `^([1-9][0-9]*)-([0-9]+\.[0-9]+\.[0-9]+)$` 格式的 Tag（例如 `2-1.0.1` 對應 `versionCode=2`、`versionName=1.0.1`、Release 標題 `v1.0.1`），或手動觸發 `workflow_dispatch` 並傳入 `tag`。
- **建置與簽章驗證**：於 `ubuntu-latest` + Temurin JDK 17 環境安裝 `platforms;android-37.2`、`build-tools;37.0.0`、`ndk;27.0.12077973`、`cmake;3.22.1`，執行 `./gradlew :app:assembleRelease`（帶入 `-Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"`、`-PreleaseVersionCode`、`-PreleaseVersionName`）；接著驗證 5 個架構 APK（`arm64-v8a`、`universal`、`armeabi-v7a`、`x86_64`、`x86`）內的內建音訊授權（`verify_audio_licenses.py`）、`.so` ABI 是否精確一致，並透過 `apksigner` 驗證 v2/v3 簽章，產生 `SHA256SUMS.txt` 與 `latest.json`。
- **多語言更新日誌**：執行 `python3 -B scripts/generate_release_notes.py` 比對上一個 App 版本 Tag（自動略過非版本 Tag 與 `chore(web): update release manifest`）。若存在 `docs/releases/<tag>.json`（或 `docs/releases/v<version>.json`），則輸出 6 語言發佈頁（預設展開 `en`，折疊 `zh-Hans` / `zh-Hant` / `ja` / `es` / `ko`）並將 `releaseNotes` 與 `releaseNotesI18n` 寫入 `latest.json`；否則自動依英文 Conventional Commits 分類產生（並支援 annotated tag 說明或 `CHANGELOG.md` 亮點）。維護者可在建立 Tag 前產生 6 語範本：
  ```bash
  python3 -B scripts/generate_release_notes.py --tag <tag> --repo hujiayucc/FretLogic --dump-template docs/releases/<tag>.json --out-body /tmp/release-notes.md
  ```
- **發佈與金鑰設定**：將 5 個 APK、`SHA256SUMS.txt` 與 `latest.json` 發佈至 GitHub Releases。簽章需設定 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`（或對應 `ANDROID_*` 別名）；若設定了 `OSS_ACCESS_KEY_ID`、`OSS_ACCESS_KEY_SECRET`、`OSS_BUCKET`、`OSS_ENDPOINT`（及選用 `OSS_PREFIX`、`OSS_PUBLIC_BASE_URL`），也會自動上傳至阿里雲 OSS。最後自動將最新的 `websize/latest.json` 回寫至 `main` 分支並觸發 `pages.yml`。

### 3. Deploy Pages（[pages.yml](.github/workflows/pages.yml)）
- **觸發條件**：推送至 `main` 且修改了 `websize/**` 或 `.github/workflows/pages.yml`、手動 `workflow_dispatch`，或由 `build-release.yml` 回寫 `websize/latest.json` 後自動觸發。
- **執行動作**：執行 `verify_web_fonts.py` 驗證字型子集，再將 `websize/` 封裝上傳並直接部署至 GitHub Pages。

---

## Pull Request 與提交規範

1. **分支管理**：Fork 本倉庫後從 `main` 建立功能或修復分支。
2. **提交訊息（Commit Message）**：建議遵循 Conventional Commits 風格，與倉庫歷史保持一致（發版時 `scripts/generate_release_notes.py` 會直接依類型歸類）：
   - 如 `feat:`、`fix:`、`perf:`、`refactor:`、`docs:`、`test:`、`ci:`、`chore:`（可加上作用域，例如 `chore(web): ...`，破壞性變更可加 `!`）。
3. **保持修改聚焦**：功能/修復 PR 中避免混入無關格式整理或大範圍順手改寫。
4. **註明驗證情況**：在 PR 描述中說明修改涉及的模組以及實際執行並通過的指令。
5. **版本發佈說明**：正式發佈由維護者推送 `<versionCode>-<versionName>`（如 `2-1.0.1`）格式 Tag 觸發 `.github/workflows/build-release.yml` 自動完成（詳見上文「GitHub Actions 與自動發佈流程」），一般 PR 無需自行修改版本號或建立 Tag。

---

## 開源授權與聯絡方式

向弦理（FretLogic）提交的所有貢獻均視為依 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 授權條款釋出。

- 官方網站：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- 備用鏡像：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 問題回報：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 聯絡信箱：`hujiayucc@qq.com`
