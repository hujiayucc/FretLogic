<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="128" height="128" alt="弦理 FretLogic" />
  <h1>弦理（FretLogic）</h1>
  <p>一款離線優先的 Android 吉他工作台，整合和弦指法查詢、和聲探索、移調與移調夾建議、和弦進行練習與互動式六線譜編輯。</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="官網" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 授權條款" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <a href="README.zh_CN.md">简体中文</a> | <strong>繁體中文</strong> | <a href="README.ja.md">日本語</a> | <a href="README.es.md">Español</a> | <a href="README.ko.md">한국어</a>
  </p>
</div>

---

## 介面預覽

<p><strong>流螢</strong> 主題實機擷圖，支援淺色與深色雙模式（同步展示於專案靜態官網 <a href="websize/">websize/</a>）：</p>

<table>
  <tr>
    <td align="center"><img src="websize/images/chords-light.webp" width="220" alt="和弦探索（淺色）" /><br /><sub>和弦探索</sub></td>
    <td align="center"><img src="websize/images/harmony-light.webp" width="220" alt="和聲與五度圈（淺色）" /><br /><sub>和聲與五度圈</sub></td>
    <td align="center"><img src="websize/images/transpose-light.webp" width="220" alt="移調與移調夾（淺色）" /><br /><sub>移調與移調夾</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="websize/images/progression-light.webp" width="220" alt="進行與譜面實驗室（淺色）" /><br /><sub>進行與譜面實驗室</sub></td>
    <td align="center"><img src="websize/images/tab-light.webp" width="220" alt="互動式六線譜編輯（淺色）" /><br /><sub>互動式六線譜編輯</sub></td>
    <td align="center"><img src="websize/images/settings-light.webp" width="220" alt="外觀與設定（淺色）" /><br /><sub>外觀與設定</sub></td>
  </tr>
</table>

<details>
  <summary>檢視深色模式擷圖</summary>
  <br />
  <table>
    <tr>
      <td align="center"><img src="websize/images/chords-dark.webp" width="220" alt="和弦探索（深色）" /><br /><sub>和弦探索</sub></td>
      <td align="center"><img src="websize/images/harmony-dark.webp" width="220" alt="和聲與五度圈（深色）" /><br /><sub>和聲與五度圈</sub></td>
      <td align="center"><img src="websize/images/transpose-dark.webp" width="220" alt="移調與移調夾（深色）" /><br /><sub>移調與移調夾</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/images/progression-dark.webp" width="220" alt="進行與譜面實驗室（深色）" /><br /><sub>進行與譜面實驗室</sub></td>
      <td align="center"><img src="websize/images/tab-dark.webp" width="220" alt="互動式六線譜編輯（深色）" /><br /><sub>互動式六線譜編輯</sub></td>
      <td align="center"><img src="websize/images/settings-dark.webp" width="220" alt="外觀與設定（深色）" /><br /><sub>外觀與設定</sub></td>
    </tr>
  </table>
</details>

---

## 核心功能

### 1. 和弦探索
- **即時指法產生**：支援標準調弦、降 D、開放 G、DADGAD、降半音及自訂調弦，完整支援移調夾（保持指型 / 保持實音雙模式），依人體工學自動排序把位。
- **多視圖聯動**：支援可左右滑動切換把位的互動式和弦圖、含音階疊加的 15 品全指板視圖，以及節奏六線譜視圖。
- **指板反查和弦**：在全指板上點選多條琴弦的品位，即時辨識和弦名稱與音程組成。
- **自訂擴充**：支援依必選/可選音程建立自訂和弦類型與自訂音階，並可收藏常用和弦。

### 2. 和聲關係與五度圈
- **互動式五度圈**：點按或拖曳切換主調與調式（大調、自然小調、和聲小調、多利亞、混合利底亞），長按 `F#/Gb` 切換等音拼寫。
- **順階與離調分析**：檢視三和弦/七和弦、和聲功能（主 `T` / 下屬 `S` / 屬 `D`）、副屬和弦、借用和弦、三全音替代與共同音。
- **轉調路徑分析**：開啟轉調目標後自動分析中介和弦、屬橋和弦及等音轉調路徑。

### 3. 移調與移調夾建議
- **多調指法比較**：支援內建進行範本或自訂羅馬數字級數公式，在基準調與目標調之間同畫面比較指法與把位。
- **智慧移調夾推薦**：依開放和弦數量與封閉和弦減少量自動推薦移調夾品位，一鍵套用調號、移調夾與和弦進行。

### 4. 和弦進行與譜面實驗室
- **自由編排進行**：支援透過和弦名稱或羅馬數字級數（如 `ii7`、`V7`、`Imaj7`）新增、編輯或移除小節，內建經典進行範本並可儲存自訂進行。
- **聲部進行最佳化**：提供吉他手感優先與嚴格和聲兩種最佳化策略，顯示把位移動距離與平行五八度檢查報告。
- **跟隨練習**：支援調速（BPM）、多種掃弦/分解節奏型、循環、節拍器、預備拍與演奏技法試聽庫。

### 5. 互動式曲譜、離線聽曲扒譜與六線譜編輯
- **離線聽曲扒譜**：100% 本機從音訊檔案（`WAV` / `MP3` / `M4A` / `FLAC` / `OGG`，支援選段裁剪與 10 分鐘保護上限）或即時麥克風錄音產生可編輯六線譜草稿；內建端側 Basic Pitch（ONNX）+ SpeexDSP 抗混疊重取樣，並支援依需求啟用 HTDemucs 六軌吉他分離（本機 `.onnx` 匯入、應用程式內一鍵官方預選模型或自訂 HTTPS 網址下載 + SHA-256 校驗）。
- **雙軌同步覆核與免重跑即時重算**：透過 Media3 ExoPlayer 同步播放原曲與合成六線譜，支援保調變速（`0.50x` / `0.75x` / `1.00x`）、A-B 循環與原聲/譜面混音平衡；無需重新執行 AI 推論即可直接調整 BPM（自動 / `0.5x` / `2x` / Tap Tempo）、第一拍偏移（波形拖曳 + ±10 ms 微調）、網格粒度（`1/16`、`1/8`、`1/8T`）、拍號、調弦/移調夾、起音靈敏度、小節和弦偵測與一鍵同音換弦。
- **六線譜與純和弦譜雙模式**：支援從空白譜建立，或從譜圖（本機 ML Kit OCR 辨識）、文字/ChordPro、JSON 匯入，亦可依需求設定 AI 轉寫與草稿修補（支援 OpenAI Chat、OpenAI Responses、Anthropic Claude、Google Gemini、內建常見廠商預設與各類中轉站）。
- **移調夾指型和弦參照（`X`）**：支援單一小節設定多個和弦標記，在六線譜上輸入 `X` 即可依目前移調夾指型自動發聲。
- **高效編輯與多選操作**：點按琴弦行內快速輸入品位/`X`，支援多弦同拍連貫掃弦/琶音箭頭、長按或按鈕進入多選小節（複製、剪下、插入/覆蓋貼上、清空、刪除）與多步復原。
- **多格式匯出**：支援匯出立體聲 16-bit WAV 音訊與結構化 JSON 曲譜檔案。

### 音色、主題與資料庫管理
- **本機吉他合成音訊引擎**：內建鋼弦木吉他、尼龍古典、電吉他清音、電吉他破音與指彈貝斯，支援多檔取樣率與音質切換（`22.05 kHz` / `44.1 kHz` / `96 kHz` / 自動）。
- **主題與外觀客製**：支援流螢（液態玻璃）、經典木吉他、賽博霓虹、工業單色、莫內動態取色；支援深淺模式、固定/懸浮/緊湊導覽列與左手鏡像模式。
- **自訂資料庫與備份**：支援在設定中集中重新命名或刪除自訂調弦、和弦類型、音階與進行；支援透過系統檔案選擇器、剪貼簿或分享匯入匯出 JSON 備份。

---

## 模組結構

```text
FretLogic/
├── app/            # Android 介面層（Jetpack Compose + Material 3）、導覽、設定與本機儲存
├── core/
│   ├── theory/     # 純 Kotlin 樂理引擎（和弦解析、指法產生、和聲分析、聲部進行、六線譜編解碼）
│   ├── audio/      # 即時吉他音訊合成引擎、PCM 離線渲染與 WAV 匯出
│   ├── score/      # 選用多協定 AI 轉譜/修補用戶端（OpenAI Chat/Responses、Anthropic Claude、Google Gemini、中轉站）與加密設定儲存
│   └── transcribe/ # 離線聽曲扒譜管線（MediaCodec/麥克風解碼、SpeexDSP JNI 重取樣、Basic Pitch ONNX、選用 HTDemucs、節奏量化與 Viterbi 吉他指法對應）
├── scripts/        # 自動化驗證與模型腳本（多語系一致性、音訊驗證、Basic Pitch / HTDemucs ONNX 匯出與 Golden 對齊）
└── websize/        # 靜態官網頁面（六語切換、明暗連動、Web Audio 互動指板展示與實機擷圖）
```

---

## 技術堆疊與環境需求

- **Android**：最低支援 Android 8.0（API 26），Target / Compile SDK 37
- **語言**：Kotlin `2.0.21`（JVM Target 17）
- **UI 框架**：Jetpack Compose（BOM `2024.10.01`）、Material 3
- **資料儲存**：AndroidX Preferences DataStore `1.1.1`、`kotlinx-serialization-json` `1.7.3`
- **本機辨識**：Google ML Kit Latin Text Recognition `16.0.1`
- **端側聽曲扒譜**：ONNX Runtime Mobile `1.22.0`（16 KB 頁對齊）、Spotify Basic Pitch（`Apache-2.0`）、SpeexDSP（`BSD-3-Clause`）、AndroidX WorkManager `2.10.0`、Media3 ExoPlayer `1.5.1`（選用按需 HTDemucs `MIT` 分軌模型）
- **原生建置**：Android NDK `27.0.12077973`、CMake `3.22.1`（用於 `:core:transcribe` JNI 重取樣器）
- **建置工具**：Gradle `8.13` / Android Gradle Plugin `8.13.2`

---

## 建置與測試

```bash
# 執行全部 JVM 單元測試
./gradlew :core:theory:test testDebugUnitTest

# 執行 Android Lint 靜態檢查
./gradlew :app:lintDebug

# 建置 Debug APK（分架構包 + 通用包）
./gradlew assembleDebug

# 建置儀器測試 APK
./gradlew assembleDebugAndroidTest
```

如需建置簽章版 Release APK，請設定環境變數 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`（或對應的 `ANDROID_KEYSTORE_PATH` 與 `ANDROID_*` 變數），再執行：

```bash
./gradlew assembleRelease
```

### 選用吉他分軌模型（`htdemucs_6s`）

如需在聽曲扒譜前先分離吉他音軌，可在應用程式內一鍵選擇官方預建置 INT8 ONNX 預設（`GitHub 發布源` / `阿里雲 OSS 鏡像`），或匯入本機 `.onnx` / 填寫相容的自訂 HTTPS 網址：

- **官方預選模型**：`htdemucs_6s_qint8.onnx`（`190.8 MB`，MIT 授權，基於 Meta `facebookresearch/demucs` `htdemucs_6s` 匯出，採用純實數 STFT/iSTFT 適配 Android ONNX Runtime Mobile）
- **GitHub 發布源**：`https://github.com/hujiayucc/FretLogic/releases/download/models-htdemucs-v1/htdemucs_6s_qint8.onnx`
- **阿里雲 OSS 鏡像**：`https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/htdemucs_6s_qint8.onnx`
- **SHA-256**：`7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c`
- **本機自匯出與自訂 `.onnx` 規範**：執行 `python3 scripts/export_htdemucs_onnx.py` 即可產生。自訂模型須滿足單 `float32` 輸入 `[1, 2, 343980]`（44.1 kHz 立體聲，不含 `complex64` 算子）及單輸出 `[1, 2, 343980]`（僅吉他軌）或 `[1, 6, 2, 343980]`（六軌，索引 `4` 為吉他）。

---

## 隱私與離線說明

弦理預設完全離線運作，**無帳號、無廣告、無使用統計、無雲端同步**，所有偏好設定、收藏、音訊扒譜、麥克風錄音與自訂資料庫皆儲存在本機裝置。僅當你主動觸發選用雲端 AI 轉寫/修補、手動透過「官網 / GitHub」偵測應用程式更新，或主動點擊下載選用分軌模型（官方預設或自備 HTTPS 網址）時，才會發起網路請求。

---

## 參與貢獻

歡迎參與問題回報、功能建議、多語系文案、文件改進或 Pull Request 提交。提交前請閱讀 [CONTRIBUTING.zh_TW.md](CONTRIBUTING.zh_TW.md)，了解模組邊界、本機驗證指令與提交規範。

---

## 開源授權

Copyright (C) 2026 胡佳宇 (HUJIAYUCC)

本專案依 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 授權釋出。

內建的離線聽曲扒譜元件（Spotify Basic Pitch `Apache-2.0`、ONNX Runtime `MIT`、SpeexDSP `BSD-3-Clause`、AndroidX WorkManager 與 Media3 `Apache-2.0`）皆與 GPL-3.0 相容；完整開源授權聲明已打包至 APK 內，可於應用程式內「第三方 SDK 與元件清單」→「檢視開源授權全文」檢視。

- 官方網站：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)（原始碼：[websize/](websize/)）
- 備用鏡像：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 專案倉庫：[https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- 版本下載：[https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases)（國內高速下載請前往官網）
- 問題回報：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 聯絡信箱：`hujiayucc@qq.com`
