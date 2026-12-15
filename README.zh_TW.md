<div align="center">
  <img src="docs/assets/fretlogic-preview.webp" width="100%" alt="弦理 FretLogic" />
  <h1>弦理（FretLogic）</h1>
  <p>一款離線優先的 Android 吉他工作台，內建 <strong>100% 本機離線聽曲扒譜（Audio-to-TAB，端側 ONNX Basic Pitch + 選用 HTDemucs 吉他分軌）</strong>，整合和弦指法查詢、五度圈和聲分析、移調與移調夾建議、和弦進行練習及互動式六線譜／簡譜編輯。</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="官網" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5.0" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 授權條款" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <a href="README.zh_CN.md">简体中文</a> | <strong>繁體中文</strong> | <a href="README.ja.md">日本語</a> | <a href="README.es.md">Español</a> | <a href="README.ko.md">한국어</a>
  </p>

  <p>
    <strong><a href="https://github.com/hujiayucc/FretLogic/releases/latest">⬇ 下載最新 APK（GitHub Releases）</a></strong> · <a href="https://fretlogic.hujiayucc.cn/">官網直連鏡像</a><br />
    <sub>主流 64 位元裝置推薦安裝 <code>app-release-arm64-v8a.apk</code>，或下載 <code>app-release-universal.apk</code> 通用包。</sub>
  </p>
</div>

---

## 介面預覽

<p><strong>流螢（液態玻璃）</strong> 主題深色模式實機擷圖（同步展示於 <a href="https://fretlogic.hujiayucc.cn/">官方網站</a> / <a href="websize/">websize/</a>）：</p>

<table>
  <tr>
    <td align="center"><img src="websize/assets/images/chords-dark.webp" width="190" alt="和弦探索（深色）" /><br /><sub>和弦探索</sub></td>
    <td align="center"><img src="websize/assets/images/harmony-dark.webp" width="190" alt="和聲與五度圈（深色）" /><br /><sub>和聲與五度圈</sub></td>
    <td align="center"><img src="websize/assets/images/tab-dark.webp" width="190" alt="六線譜與簡譜編輯（深色）" /><br /><sub>六線譜與簡譜</sub></td>
    <td align="center"><img src="docs/assets/audio-to-tab-demo.webp" width="190" alt="離線聽曲扒譜雙軌同步實機演示（深色）" /><br /><sub>聽曲扒譜雙軌演示</sub></td>
  </tr>
</table>

<p align="center">
  <sub>▶ 觀看 69 秒完整有聲實機演示（原曲 + 吉他合成雙軌同步）：<a href="https://fretlogic.hujiayucc.cn/#demo">官網線上試聽</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-dark.mp4">深色 MP4</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-light.mp4">淺色 MP4</a></sub>
</p>

<details>
  <summary>檢視更多深色頁面與淺色模式擷圖</summary>
  <br />
  <p><strong>更多深色模式頁面</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/transpose-dark.webp" width="200" alt="移調與移調夾（深色）" /><br /><sub>移調與移調夾</sub></td>
      <td align="center"><img src="websize/assets/images/progression-dark.webp" width="200" alt="進行與譜面實驗室（深色）" /><br /><sub>進行與譜面實驗室</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-dark.webp" width="200" alt="離線聽曲扒譜與波形雙軌同步（深色）" /><br /><sub>離線聽曲扒譜</sub></td>
    </tr>
  </table>
  <p><strong>淺色模式完整預覽</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/chords-light.webp" width="200" alt="和弦探索（淺色）" /><br /><sub>和弦探索</sub></td>
      <td align="center"><img src="websize/assets/images/harmony-light.webp" width="200" alt="和聲與五度圈（淺色）" /><br /><sub>和聲與五度圈</sub></td>
      <td align="center"><img src="websize/assets/images/transpose-light.webp" width="200" alt="移調與移調夾（淺色）" /><br /><sub>移調與移調夾</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/assets/images/progression-light.webp" width="200" alt="進行與譜面實驗室（淺色）" /><br /><sub>進行與譜面實驗室</sub></td>
      <td align="center"><img src="websize/assets/images/tab-light.webp" width="200" alt="六線譜與簡譜編輯（淺色）" /><br /><sub>六線譜與簡譜</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-light.webp" width="200" alt="離線聽曲扒譜與波形雙軌同步（淺色）" /><br /><sub>離線聽曲扒譜</sub></td>
    </tr>
  </table>
</details>

---

## 核心功能

### 為什麼選擇弦理？
- **100% 離線、零廣告零追蹤**：無帳號、無廣告、無使用統計、無雲端綁定，所有曲譜、錄音與模型皆留在本機裝置。
- **端側離線聽曲扒譜與吉他分軌**：內建 Basic Pitch（ONNX）本機扒譜與選用 HTDemucs 六軌吉他分離，支援原曲／譜面雙軌波形同步核對。
- **即時指法與五度圈和聲引擎**：任意調弦／移調夾下產生順手把位，聯動互動式五度圈、轉調路徑分析與聲部進行最佳化。
- **六線譜、簡譜與和弦譜一體編輯**：支援六線譜、完整簡譜（`1=C`）、節奏譜與純和弦譜切換，支援本機 ML Kit OCR 辨識與選用自備 Key（BYOK）AI 識譜。
- **Hi-Fi 吉他音訊合成、USB DAC 獨佔與多格式匯出**：即時 Karplus-Strong 合成最高支援 `768 kHz`（`16/24/32 位元` 整數與 `32 位元` 浮點），支援 USB DAC 獨佔與本機無損播放，以及 WAV/RF64、MP3、MIDI、MusicXML 4.0 與曲譜工程包匯出。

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

### 5. 互動式曲譜、離線聽曲扒譜與多記譜編輯
- **離線聽曲扒譜（Audio-to-TAB）**：100% 本機將音訊檔案或即時麥克風錄音轉為可編輯六線譜草稿，內建 Basic Pitch（ONNX）+ SpeexDSP 抗混疊重取樣，並可選用 HTDemucs 六軌吉他分離。
- **雙軌同步覆核、低信心度核對與分段循環提速**：同步播放原曲與合成譜面，支援保調變速（`0.50x`–`1.00x`）、A-B 循環與混音平衡；支援低信心度候選小節逐條聽辨覆核、選定小節分段循環漸進提速練習（合成器與雙軌皆支援）、來源音訊斷鏈保留／重新連結，以及免重跑 AI 的即時 BPM、第一拍偏移、網格、調弦／移調夾與同音換弦重算。
- **六線譜、簡譜與和弦譜多模式**：無縫切換六線譜、完整**簡譜**（`1=調號` 譜頭、高低音點、增減時線、倚音、連音、力度與反覆記號）、節奏譜與純和弦譜；支援譜圖（本機 ML Kit OCR）、文字／ChordPro、JSON 與選用自備 Key（BYOK）AI 匯入。
- **移調夾指型參照（`X`）、技法與分層樂器**：單小節支援多和弦標記與 `X` 自動依移調夾指型發聲，點按琴弦快速輸入並聯動掃弦／琶音箭頭，支援跨小節吉他演奏技法算繪與編輯、分小節指定樂器與多層樂器同時播放、多選小節批次編輯與多步復原。
- **多格式匯出與曲譜工程包**：支援高規格 **WAV / RF64**（最高 `768 kHz`、`16/24/32 位元` 整數與 `32 位元` 浮點）、**MP3**（`48 kHz / 192 kbps`）、**MIDI**、**MusicXML 4.0**（含匯出相容性檢查）、自動儲存的 **曲譜工程包（ZIP，可選打包裁剪後音訊片段）** 與結構化 **JSON**。

<details>
  <summary>檢視支援的音訊格式、即時重算參數與選用 AI 協定詳情</summary>

- **音訊輸入與分軌方式**：支援 `WAV` / `MP3` / `M4A` / `FLAC` / `OGG`（含選段裁剪與 10 分鐘保護上限）及即時麥克風錄音；選用 HTDemucs 支援應用程式內一鍵官方預選模型、本機 `.onnx` 匯入或自訂 HTTPS 下載 + SHA-256 校驗。
- **雙軌、分段練習與免重跑即時重算參數**：基於 Media3 ExoPlayer 提供保調變速（`0.50x` / `0.75x` / `1.00x`）、A-B 循環、選定小節分段循環漸進提速、低信心度小節覆核佇列與原聲／譜面混音平衡；`< 100 ms` 即時重算 BPM（自動 / `0.5x` / `2x` / Tap Tempo）、第一拍偏移（波形拖曳 + `±10 ms` 微調）、網格粒度（`1/16`、`1/8`、`1/8T`）、拍號、調弦／移調夾、起音靈敏度、小節和弦偵測與一鍵同音換弦。
- **選用自備 Key（BYOK）AI 協定與續傳**：支援可續傳 AI 檢查點、Markdown 即時串流預覽、OpenAI Chat、OpenAI Responses、Anthropic Claude、Google Gemini、內建廠商預設與個人方案（Poe、NanoGPT、Mistral、MiniMax、Ollama Cloud、Hugging Face、OpenRouter、ChatGPT OAuth）、選用本機 USB GitHub Copilot 橋接（[scripts/copilot/README.md](scripts/copilot/README.md)）及各類相容中轉站。

</details>

### 音色、主題與資料庫管理
- **Hi-Fi 本機吉他合成引擎、USB DAC 與無損播放**：內建鋼弦木吉他、尼龍古典、電吉他清音、電吉他破音與指彈貝斯，支援 `自動` 與 `22.05 kHz`–`768 kHz` 取樣率及 `16/24/32 位元` 整數與 `32 位元` 浮點位元深度，提供無線音訊預設與即時輸出路由顯示、**USB DAC 獨佔輸出（UAC1/UAC2）**、**本機無損播放**（立體聲 WAV/FLAC 及實驗性 DSF/未壓縮 DFF 的 Native DSD 與 DoP），以及支援系統媒體通知／音樂島與選用**背景播放**（`mediaPlayback` 前景服務，預設關閉）的 Android **`MediaSession`** 媒體工作階段控制。
- **主題與外觀客製**：支援流螢（液態玻璃）、經典木吉他、賽博霓虹、極簡工業、動態莫奈（Material You）；支援深淺模式、固定／懸浮／緊湊導覽列與左手鏡像模式。
- **自訂資料庫與備份**：支援在設定中集中重新命名或刪除自訂調弦、和弦類型、音階與進行；支援透過系統檔案選擇器、剪貼簿或分享匯入匯出 JSON 備份。

---

## 模組結構

```text
FretLogic/
├── app/            # Android 介面層（Jetpack Compose + Material 3）、導覽、設定與本機儲存
├── core/
│   ├── theory/     # 純 Kotlin 樂理引擎（和弦解析、指法產生、和聲分析、聲部進行、六線譜／簡譜編解碼、MIDI 與 MusicXML 4.0 匯出）
│   ├── audio/      # 即時吉他合成、分小節多層播放、Hi-Fi PCM/WAV/RF64 與 MP3 匯出、NDK/CMake libusb/libFLAC 原生函式庫、USB DAC 獨佔與無損播放、分段提速練習
│   ├── score/      # 選用多協定 AI 轉譜/修補用戶端（OpenAI Chat/Responses、Anthropic Claude、Google Gemini、廠商方案、ChatGPT OAuth、中轉站）、可續傳檢查點與加密設定儲存
│   └── transcribe/ # 離線聽曲扒譜管線（MediaCodec/麥克風解碼與選段裁剪、SpeexDSP JNI 重取樣、Basic Pitch ONNX、選用 HTDemucs、節奏量化、Viterbi 指法對應與低信心度覆核分析）
├── docs/
│   ├── releases/   # 選用 6 語言版本更新日誌 JSON（供發佈 CI 讀取）
│   └── verification/ # 效能取樣、MIDI/MusicXML 匯出、覆核與 Hi-Fi 驗收紀錄
├── scripts/        # 自動化驗證、效能與模型腳本（多語系一致性、音訊/Hi-Fi/匯出/APK ELF 驗證、Profile 取樣、Basic Pitch / HTDemucs ONNX 匯出、Golden 對齊與個人 Copilot USB 橋接）
└── websize/        # 靜態官網頁面（六語切換、明暗連動、Web Audio 互動指板展示與實機擷圖）
```

---

## 技術堆疊與環境需求

- **Android**：最低支援 Android 8.0（API 26），Target / Compile SDK 37
- **語言**：Kotlin `2.5.0`（JVM Target 17）
- **UI 框架**：Jetpack Compose（BOM `2026.12.00`）、Material 3
- **資料儲存**：AndroidX Preferences DataStore `1.3.0`、`kotlinx-serialization-json` `1.13.0`
- **本機辨識**：Google ML Kit Latin Text Recognition `16.0.1`
- **端側聽曲扒譜**：ONNX Runtime Mobile `1.32.0`（16 KB 頁對齊）、Spotify Basic Pitch（`Apache-2.0`）、SpeexDSP（`BSD-3-Clause`）、AndroidX WorkManager `2.12.0`、Media3 ExoPlayer `1.11.1`（選用按需 HTDemucs `MIT` 分軌模型）
- **Hi-Fi 音訊與匯出**：`libusb 1.0.30`（`LGPL-2.1+`，動態連結為 `libfretlogic_usb.so`）、`libFLAC 1.5.0`（`BSD-3-Clause`）、`jump3r 1.0.5`（`LGPL-2.1+` MP3 編碼）、選用 USB Host（`android.hardware.usb.host`）
- **原生建置**：Android NDK `27.0.12077973`、CMake `3.22.1`（用於 `:core:transcribe` SpeexDSP JNI 重取樣器與 `:core:audio` `libusb` / `libFLAC` Hi-Fi 原生函式庫，全數 16 KB 頁對齊）
- **建置工具**：Gradle `9.9.4` / Android Gradle Plugin `9.5.3`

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

如需在聽曲扒譜前先分離吉他音軌，可在應用程式內一鍵下載官方預建置 INT8 模型（`htdemucs_6s_qint8.onnx`，`190.8 MB`，MIT 授權，支援 `GitHub 發布源` / `阿里雲 OSS 鏡像`），或匯入本機 `.onnx` / 填寫相容的自訂 HTTPS 網址。

<details>
  <summary>本機自匯出、鏡像直連、SHA-256 與自訂 ONNX 規範</summary>

- **官方預選模型**：`htdemucs_6s_qint8.onnx`（`190.8 MB`，MIT 授權，基於 Meta `facebookresearch/demucs` `htdemucs_6s` 匯出，採用純實數 STFT/iSTFT 適配 Android ONNX Runtime Mobile）
- **GitHub 發布源**：`https://github.com/hujiayucc/FretLogic/releases/download/models-htdemucs-v1/htdemucs_6s_qint8.onnx`
- **阿里雲 OSS 鏡像**：`https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/htdemucs_6s_qint8.onnx`
- **SHA-256**：`7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c`
- **本機自匯出與自訂 `.onnx` 規範**：執行 `python3 scripts/export_htdemucs_onnx.py` 即可產生。自訂模型須滿足單 `float32` 輸入 `[1, 2, 343980]`（44.1 kHz 立體聲，不含 `complex64` 算子）及單輸出 `[1, 2, 343980]`（僅吉他軌）或 `[1, 6, 2, 343980]`（六軌，索引 `4` 為吉他）。

</details>

---

## 隱私與離線說明

弦理預設完全離線運作，**無帳號、無廣告、無使用統計、無雲端同步**，所有偏好設定、收藏、最新曲譜草稿、音訊扒譜、麥克風錄音、匯入工程音訊與自訂資料庫皆儲存在本機私有空間直至取代或清除；匯出工程包時僅在你確認後包含所選音訊片段。僅當你主動觸發選用雲端 AI 轉寫/修補、手動透過「官網 / GitHub」偵測應用程式更新，或主動點擊下載選用分軌模型（官方預設或自備 HTTPS 網址）時，才會發起網路請求。

---

## 參與貢獻

歡迎參與問題回報、功能建議、多語系文案、文件改進或 Pull Request 提交。提交前請閱讀 [CONTRIBUTING.zh_TW.md](CONTRIBUTING.zh_TW.md)，了解模組邊界、本機驗證指令與提交規範。

---

## 開源授權

Copyright (C) 2026 胡佳宇 (HUJIAYUCC)

本專案依 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 授權釋出。

內建的離線聽曲扒譜與音訊/Hi-Fi 元件（Spotify Basic Pitch `Apache-2.0`、ONNX Runtime `MIT`、SpeexDSP `BSD-3-Clause`、AndroidX WorkManager 與 Media3 `Apache-2.0`、`libusb 1.0.30` `LGPL-2.1+` 動態連結為 `libfretlogic_usb.so`、`libFLAC 1.5.0` `BSD-3-Clause`、`jump3r 1.0.5` `LGPL-2.1+`）皆與 GPL-3.0 相容；完整開源授權聲明已打包至 APK 內（`assets/audio_licenses.json`、`assets/licenses/` 與 `assets/models/BASIC_PITCH_LICENSE.txt`），皆可於應用程式內「第三方 SDK 與元件清單」→「檢視開源授權全文」離線檢視。

- 官方網站：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)（原始碼：[websize/](websize/)）
- 備用鏡像：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 專案倉庫：[https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- 版本下載：[https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases)（國內高速下載請前往官網）
- 問題回報：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 聯絡信箱：`hujiayucc@qq.com`
