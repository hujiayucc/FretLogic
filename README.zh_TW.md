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

### 5. 互動式曲譜與六線譜編輯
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
│   └── score/      # 選用多協定 AI 轉譜/修補用戶端（OpenAI Chat/Responses、Anthropic Claude、Google Gemini、中轉站）與加密設定儲存
├── scripts/        # 自動化驗證腳本（多語系一致性、音訊驗證、實機驗證）
└── websize/        # 靜態官網頁面（六語切換、明暗連動、Web Audio 互動指板展示與實機擷圖）
```

---

## 技術堆疊與環境需求

- **Android**：最低支援 Android 8.0（API 26），Target / Compile SDK 37
- **語言**：Kotlin `2.0.21`（JVM Target 17）
- **UI 框架**：Jetpack Compose（BOM `2024.10.01`）、Material 3
- **資料儲存**：AndroidX Preferences DataStore `1.1.1`、`kotlinx-serialization-json` `1.7.3`
- **本機辨識**：Google ML Kit Latin Text Recognition `16.0.1`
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

---

## 隱私與離線說明

弦理預設完全離線運作，**無帳號、無廣告、無使用統計、無雲端同步**，所有偏好設定、收藏與自訂資料庫皆儲存在本機裝置。僅當你主動觸發 AI 轉寫/修補，或手動透過「官網 / GitHub」偵測應用程式更新時，才會發起網路請求。

---

## 參與貢獻

歡迎參與問題回報、功能建議、多語系文案、文件改進或 Pull Request 提交。提交前請閱讀 [CONTRIBUTING.zh_TW.md](CONTRIBUTING.zh_TW.md)，了解模組邊界、本機驗證指令與提交規範。

---

## 開源授權

Copyright (C) 2026 胡佳宇 (HUJIAYUCC)

本專案依 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 授權釋出。

- 官方網站：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)（原始碼：[websize/](websize/)）
- 備用鏡像：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 專案倉庫：[https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- 版本下載：[https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases)（國內高速下載請前往官網）
- 問題回報：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 聯絡信箱：`hujiayucc@qq.com`
