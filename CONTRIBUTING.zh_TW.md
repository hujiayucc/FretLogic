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
│   ├── theory/     # 純 Kotlin/JVM 樂理引擎（嚴禁引入 Android Framework 相依性）
│   ├── audio/      # 即時吉他音訊合成引擎與離線 PCM/WAV 渲染匯出
│   └── score/      # 曲譜編解碼（TAB/ChordPro/JSON）與選用使用者自訂 AI 用戶端
├── scripts/        # 自動化驗證腳本（verify_i18n.py、verify_audio.py、verify_device.sh）
└── websize/        # 靜態官網頁面（zh-CN / zh-TW / en / ja / es / ko 六語、子集化 WOFF2 字型、latest.json）
```

### 核心原則
1. **離線優先與零隱私採集**：應用程式無帳號、無廣告、無數據統計、無背景遙測；外部網路請求僅允許在使用者主動觸發對應功能時發起（例如 `:core:score` 中的 AI 請求或使用者手動觸發的更新偵測）。
2. **保持 `:core:theory` 純淨**：`:core:theory` 使用 `org.jetbrains.kotlin.jvm` 外掛程式建置，請勿引入 Android SDK 相關相依套件。
3. **六語資源嚴格同步**：新增或修改應用程式文案時，必須同步更新以下六個目錄並於合併前通過驗證：
   - `app/src/main/res/values/strings.xml`（English）
   - `app/src/main/res/values-b+zh+Hans/strings.xml`（简体中文）
   - `app/src/main/res/values-b+zh+Hant/strings.xml`（繁體中文）
   - `app/src/main/res/values-ja/strings.xml`（日本語）
   - `app/src/main/res/values-es/strings.xml`（Español）
   - `app/src/main/res/values-ko/strings.xml`（한국어）
4. **嚴禁提交敏感資訊與本機設定**：切勿提交簽章金鑰庫（`*.jks`、`*.keystore`）、`local.properties`、`keystore.properties`、`.env` 或任何 Token/金鑰。

---

## 本機開發環境設定

### 基礎環境需求
- **JDK**：Java 17
- **Android SDK**：`platforms;android-37.0` 與 `build-tools;37.0.0`（AGP `8.13.2`、Kotlin `2.0.21`、Gradle `8.13`）
- **Python 3**：用於執行 `scripts/` 下的本機驗證腳本
- **Node.js** *（選用）*：修改 `websize/js/app.js` 時用於本機語法檢查

### 關於 `gradle.properties` 的建置說明
專案根目錄 [gradle.properties](gradle.properties) 中為適配 Ubuntu ARM64 環境設定了 `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2`。在 x86_64 Linux、macOS 或 Windows 開發機上建置時，建議透過命令列參數覆蓋為本機 SDK 的 `aapt2` 路徑，避免將本機路徑修改提交到倉庫：

```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
```

---

## 測試與驗證清單

提交 Pull Request 前，請依修改範圍執行以下驗證：

```bash
# 1. 驗證六語 strings.xml 的鍵名與格式預留位置是否一致
python3 -B scripts/verify_i18n.py

# 2. 執行 JVM 單元測試（包含樂理引擎與音訊合成測試）
./gradlew :core:theory:test testDebugUnitTest

# 3. 驗證單元測試產生的 WAV 音訊輸出（位於 core/audio/build/test-audio）
python3 -B scripts/verify_audio.py

# 4. 執行 Android Lint 靜態檢查並建置 Debug APK
./gradlew :app:lintDebug assembleDebug
```

如需執行實機/模擬器整合驗收（需事先連線 `adb` 裝置，`FRETLOGIC_DEVICE` 預設值為 `127.0.0.1:33445`）：

```bash
./gradlew assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

若修改涉及靜態官網 `websize/`：
- 使用 `node --check websize/js/app.js` 檢查腳本語法。
- 確保 `websize/js/app.js` 與 `websize/index.html` 中 `zh-CN`、`zh-TW`、`en`、`ja`、`es`、`ko` 六語詞條鍵一致。
- 若頁面文案新增了漢字字元，請同步更新 `websize/fonts/` 下的字型子集並保留 `websize/fonts/OFL.txt`。
- 非必要請勿手動修改 `websize/latest.json` 中的發佈雜湊；正式發版時由 CI 自動產生並回寫。

---

## Pull Request 與提交規範

1. **分支管理**：Fork 本倉庫後從 `main` 建立功能或修復分支。
2. **提交訊息（Commit Message）**：建議遵循 Conventional Commits 風格，與倉庫歷史保持一致：
   - 如 `feat:`、`fix:`、`docs:`、`refactor:`、`test:`、`chore:`（可加上作用域，例如 `chore(web): ...`）。
3. **保持修改聚焦**：功能/修復 PR 中避免混入無關格式整理或大範圍順手改寫。
4. **註明驗證情況**：在 PR 描述中說明修改涉及的模組以及實際執行並通過的指令。
5. **版本發佈說明**：正式發佈由維護者推送 `<versionCode>-<versionName>`（如 `1-1.0.0`）格式 Tag 觸發 `.github/workflows/build-release.yml` 自動完成，一般 PR 無需自行修改版本號或建立 Tag。

---

## 開源授權與聯絡方式

向弦理（FretLogic）提交的所有貢獻均視為依 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 授權條款釋出。

- 官方網站：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- 備用鏡像：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 問題回報：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 聯絡信箱：`hujiayucc@qq.com`
