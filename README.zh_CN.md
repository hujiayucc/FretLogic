<div align="center">
  <img src="docs/assets/fretlogic-preview.webp" width="100%" alt="弦理 FretLogic" />
  <h1>弦理（FretLogic）</h1>
  <p>一款离线优先的 Android 吉他工作台，内置 <strong>100% 本地离线听曲扒谱（Audio-to-TAB，端侧 ONNX Basic Pitch + 可选 HTDemucs 吉他分轨）</strong>，集和弦指法查询、五度圈和声分析、移调与变调夹建议、和弦进行练习及交互式六线谱/简谱编辑于一体。</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="官网" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5.0" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 许可证" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <strong>简体中文</strong> | <a href="README.zh_TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.es.md">Español</a> | <a href="README.ko.md">한국어</a>
  </p>

  <p>
    <strong><a href="https://github.com/hujiayucc/FretLogic/releases/latest">⬇ 下载最新 APK（GitHub Releases）</a></strong> · <a href="https://fretlogic.hujiayucc.cn/">官网直连镜像</a><br />
    <sub>主流 64 位设备推荐安装 <code>app-release-arm64-v8a.apk</code>，或下载 <code>app-release-universal.apk</code> 通用包。</sub>
  </p>
</div>

---

## 界面预览

<p><strong>流萤（液态玻璃）</strong> 主题深色模式真机实拍截图（同步展示于 <a href="https://fretlogic.hujiayucc.cn/">官方网站</a> / <a href="websize/">websize/</a>）：</p>

<table>
  <tr>
    <td align="center"><img src="websize/assets/images/chords-dark.webp" width="190" alt="和弦探索（深色）" /><br /><sub>和弦探索</sub></td>
    <td align="center"><img src="websize/assets/images/harmony-dark.webp" width="190" alt="和声与五度圈（深色）" /><br /><sub>和声与五度圈</sub></td>
    <td align="center"><img src="websize/assets/images/tab-dark.webp" width="190" alt="六线谱与简谱编辑（深色）" /><br /><sub>六线谱与简谱</sub></td>
    <td align="center"><img src="docs/assets/audio-to-tab-demo.webp" width="190" alt="离线听曲扒谱双轨同步实机演示（深色）" /><br /><sub>听曲扒谱双轨演示</sub></td>
  </tr>
</table>

<p align="center">
  <sub>▶ 观看 69 秒完整有声实机演示（原曲 + 吉他合成双轨同步）：<a href="https://fretlogic.hujiayucc.cn/#demo">官网在线试听</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-dark.mp4">深色 MP4</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-light.mp4">浅色 MP4</a></sub>
</p>

<details>
  <summary>查看更多深色页面与浅色模式截图</summary>
  <br />
  <p><strong>更多深色模式页面</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/transpose-dark.webp" width="200" alt="移调与变调夹（深色）" /><br /><sub>移调与变调夹</sub></td>
      <td align="center"><img src="websize/assets/images/progression-dark.webp" width="200" alt="进行与谱面实验室（深色）" /><br /><sub>进行与谱面实验室</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-dark.webp" width="200" alt="离线听曲扒谱与波形双轨同步（深色）" /><br /><sub>离线听曲扒谱</sub></td>
    </tr>
  </table>
  <p><strong>浅色模式完整预览</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/chords-light.webp" width="200" alt="和弦探索（浅色）" /><br /><sub>和弦探索</sub></td>
      <td align="center"><img src="websize/assets/images/harmony-light.webp" width="200" alt="和声与五度圈（浅色）" /><br /><sub>和声与五度圈</sub></td>
      <td align="center"><img src="websize/assets/images/transpose-light.webp" width="200" alt="移调与变调夹（浅色）" /><br /><sub>移调与变调夹</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/assets/images/progression-light.webp" width="200" alt="进行与谱面实验室（浅色）" /><br /><sub>进行与谱面实验室</sub></td>
      <td align="center"><img src="websize/assets/images/tab-light.webp" width="200" alt="六线谱与简谱编辑（浅色）" /><br /><sub>六线谱与简谱</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-light.webp" width="200" alt="离线听曲扒谱与波形双轨同步（浅色）" /><br /><sub>离线听曲扒谱</sub></td>
    </tr>
  </table>
</details>

---

## 核心功能

### 为什么选择弦理？
- **100% 离线、零广告零统计**：无账号、无广告、无数据埋点、无云端绑定，所有曲谱、录音与模型完全留在本地设备。
- **端侧离线听曲扒谱与吉他分轨**：内置 Basic Pitch（ONNX）本地扒谱与可选 HTDemucs 六轨吉他分离，支持原曲/谱面双轨波形同步核对。
- **实时指法与五度圈和声引擎**：任意调弦/变调夹下生成顺手把位，联动交互式五度圈、转调路径分析与声部进行优化。
- **六线谱、简谱与和弦谱一体编辑**：支持六线谱、完整简谱（`1=C`）、节奏谱与纯和弦谱切换，支持本机 ML Kit OCR 识谱与可选自备 Key（BYOK）AI 识谱。
- **Hi-Fi 吉他音频合成、USB DAC 独占与多格式导出**：实时 Karplus-Strong 合成最高支持 `768 kHz`（`16/24/32 位` 整数与 `32 位` 浮点），支持 USB DAC 独占与本地无损播放，以及 WAV/RF64、MP3、MIDI、MusicXML 4.0 与曲谱工程包导出。

### 1. 和弦探索
- **实时指法生成**：支持标准调弦、降 D、开放 G、DADGAD、降半音及自定义调弦，完整支持变调夹（保持指型 / 保持实音双模式），按人体工学自动排序把位。
- **多视图联动**：支持可左右滑动切把位的交互式和弦图、带音阶叠加的 15 品全指板视图以及节奏六线谱视图。
- **指板反查和弦**：在全指板上点选多根琴弦的品位，实时识别和弦名称与音程构成。
- **自定义扩展**：支持按必选/可选音程创建自定义和弦类型与自定义音阶，并支持收藏常用和弦。

### 2. 和声关系与五度圈
- **交互式五度圈**：点按或拖拽切换主调与调式（大调、自然小调、和声小调、多利亚、混合利底亚），长按 `F#/Gb` 切换等音拼写。
- **顺阶与离调分析**：查看三和弦/七和弦、和声功能（主 `T` / 下属 `S` / 属 `D`）、副属和弦、借用和弦、三全音替代与共同音。
- **转调路径分析**：开启转调目标后自动分析中介和弦、属桥和弦及等音转调路径。

### 3. 移调与变调夹建议
- **多调指法对比**：支持内置进行模板或自定义罗马数字级数公式，在基准调与目标调之间同屏对比指法与把位。
- **智能变调夹推荐**：按开放和弦数量与横按减少量自动推荐变调夹品位，一键应用调号、变调夹与和弦进行。

### 4. 和弦进行与谱面实验室
- **自由编排进行**：支持通过和弦名或罗马数字级数（如 `ii7`、`V7`、`Imaj7`）增删改小节，内置经典进行模板并支持保存自定义进行。
- **声部进行优化**：提供吉他手感优先与严格和声两种优化策略，展示把位移动距离与平行五八度检查报告。
- **跟随练习**：支持调速（BPM）、多种扫弦/分解节奏型、循环、节拍器、预备拍及演奏技法试听库。

### 5. 交互式曲谱、离线听曲扒谱与多记谱编辑
- **离线听曲扒谱（Audio-to-TAB）**：100% 本地将音频文件或实时麦克风录音转为可编辑六线谱草稿，内置 Basic Pitch（ONNX）+ SpeexDSP 抗混叠重采样，并可选开启 HTDemucs 六轨吉他分离。
- **双轨同步复核、低置信度核对与分段循环提速**：同步播放原曲与合成谱面，支持保调变速（`0.50x`–`1.00x`）、A-B 循环与混音平衡；支持低置信度候选小节逐条听辨复核、选定小节分段循环渐进提速练习（合成器与双轨均支持）、源音频断链保留/重新链接，以及免重跑 AI 的实时 BPM、第一拍偏移、网格、调弦/变调夹与同音换弦重算。
- **六线谱、简谱与和弦谱多模式**：无缝切换六线谱、完整**简谱**（`1=调号` 谱头、高低音点、增减时线、倚音、连音、力度与反复记号）、节奏谱与纯和弦谱；支持谱图（本机 ML Kit OCR）、文本/ChordPro、JSON 与可选自备 Key（BYOK）AI 导入。
- **变调夹指型引用（`X`）、技法与分层乐器**：单小节支持多和弦标记与 `X` 自动按变调夹指型发声，点按琴弦快速输入并联动扫弦/琶音箭头，支持跨小节吉他演奏技法渲染与编辑、分小节指定乐器与多层乐器同时播放、多选小节批量编辑与多步撤销。
- **多格式导出与曲谱工程包**：支持高规格 **WAV / RF64**（最高 `768 kHz`、`16/24/32 位` 整数与 `32 位` 浮点）、**MP3**（`48 kHz / 192 kbps`）、**MIDI**、**MusicXML 4.0**（含导出兼容性检查）、自动保存的 **曲谱工程包（ZIP，可选打包裁剪后音频片段）** 与结构化 **JSON**。

<details>
  <summary>查看支持的音频格式、实时重算参数与可选 AI 协议详情</summary>

- **音频输入与分轨方式**：支持 `WAV` / `MP3` / `M4A` / `FLAC` / `OGG`（含选段裁剪与 10 分钟保护上限）及实时麦克风录音；可选 HTDemucs 支持应用内一键官方预选模型、本地 `.onnx` 导入或自定义 HTTPS 下载 + SHA-256 校验。
- **双轨、分段练习与免重跑实时重算参数**：基于 Media3 ExoPlayer 提供保调变速（`0.50x` / `0.75x` / `1.00x`）、A-B 循环、选定小节分段循环渐进提速、低置信度小节复核队列与原声/谱面混音平衡；`< 100 ms` 实时重算 BPM（自动 / `0.5x` / `2x` / Tap Tempo）、第一拍偏移（波形拖动 + `±10 ms` 微调）、网格粒度（`1/16`、`1/8`、`1/8T`）、拍号、调弦/变调夹、起音灵敏度、小节和弦检测与一键同音换弦。
- **可选自备 Key（BYOK）AI 协议与续传**：支持可续传 AI 检查点、Markdown 实时流式预览、OpenAI Chat、OpenAI Responses、Anthropic Claude、Google Gemini、内置厂商预设与个人套餐（Poe、NanoGPT、Mistral、MiniMax、Ollama Cloud、Hugging Face、OpenRouter、ChatGPT OAuth）、可选本机 USB GitHub Copilot 桥接（[scripts/copilot/README.md](scripts/copilot/README.md)）及各类兼容中转站。

</details>

### 音色、主题与资料库管理
- **Hi-Fi 本地吉他合成引擎、USB DAC 与无损播放**：内置钢弦木吉他、尼龙古典、电吉他清音、电吉他失真与指弹贝斯，支持 `自动` 与 `22.05 kHz`–`768 kHz` 采样率及 `16/24/32 位` 整数与 `32 位` 浮点位深，提供无线音频预设与实时输出路由展示、**USB DAC 独占输出（UAC1/UAC2）**、**本地无损播放**（立体声 WAV/FLAC 及实验性 DSF/未压缩 DFF 的 Native DSD 与 DoP），以及支持系统媒体通知/音乐岛与可选**后台播放**（`mediaPlayback` 前台服务，默认关闭）的 Android **`MediaSession`** 媒体会话控制。
- **主题与外观定制**：支持流萤（液态玻璃）、经典木吉他、赛博霓虹、极简工业、动态莫奈（Material You）；支持深浅模式、固定/悬浮/紧凑导航栏与左手镜像模式。
- **自定义资料库与备份**：支持在设置中集中重命名或删除自定义调弦、和弦类型、音阶与进行；支持通过系统文件选择器、剪贴板或分享导入导出 JSON 备份。

---

## 模块结构

```text
FretLogic/
├── app/            # Android 界面层（Jetpack Compose + Material 3）、导航、设置与本地持久化
├── core/
│   ├── theory/     # 纯 Kotlin 乐理引擎（和弦解析、指法生成、和声分析、声部进行、六线谱/简谱编解码、MIDI 与 MusicXML 4.0 导出）
│   ├── audio/      # 实时吉他合成、分小节多层播放、Hi-Fi PCM/WAV/RF64 与 MP3 导出、NDK/CMake libusb/libFLAC 原生库、USB DAC 独占与无损播放、分段提速练习
│   ├── score/      # 可选多协议 AI 转谱/修补客户端（OpenAI Chat/Responses、Anthropic Claude、Google Gemini、厂商套餐、ChatGPT OAuth、中转站）、可续传检查点与加密配置存储
│   └── transcribe/ # 离线听曲扒谱管线（MediaCodec/麦克风解码与选段裁剪、SpeexDSP JNI 重采样、Basic Pitch ONNX、可选 HTDemucs、节奏量化、Viterbi 指法映射与低置信度复核分析）
├── docs/
│   ├── releases/   # 可选 6 语言版本更新日志 JSON（供发版 CI 读取）
│   └── verification/ # 性能采样、MIDI/MusicXML 导出、复核与 Hi-Fi 验收记录
├── scripts/        # 自动化校验、性能与模型脚本（多语言一致性、音频/Hi-Fi/导出/APK ELF 校验、Profile 采样、Basic Pitch / HTDemucs ONNX 导出、Golden 对齐与个人 Copilot USB 桥接）
└── websize/        # 静态官网页面（六语切换、明暗联动、Web Audio 交互指板演示与实机截图）
```

---

## 技术栈与环境要求

- **Android**：最低支持 Android 8.0（API 26），Target / Compile SDK 37
- **语言**：Kotlin `2.5.0`（JVM Target 17）
- **UI 框架**：Jetpack Compose（BOM `2026.12.00`）、Material 3
- **数据存储**：AndroidX Preferences DataStore `1.3.0`、`kotlinx-serialization-json` `1.13.0`
- **本机识谱**：Google ML Kit Latin Text Recognition `16.0.1`
- **端侧听曲扒谱**：ONNX Runtime Mobile `1.32.0`（16 KB 页对齐）、Spotify Basic Pitch（`Apache-2.0`）、SpeexDSP（`BSD-3-Clause`）、AndroidX WorkManager `2.12.0`、Media3 ExoPlayer `1.11.1`（可选按需 HTDemucs `MIT` 分轨模型）
- **Hi-Fi 音频与导出**：`libusb 1.0.30`（`LGPL-2.1+`，动态链接为 `libfretlogic_usb.so`）、`libFLAC 1.5.0`（`BSD-3-Clause`）、`jump3r 1.0.5`（`LGPL-2.1+` MP3 编码）、可选 USB Host（`android.hardware.usb.host`）
- **原生构建**：Android NDK `27.0.12077973`、CMake `3.22.1`（用于 `:core:transcribe` SpeexDSP JNI 重采样器与 `:core:audio` `libusb` / `libFLAC` Hi-Fi 原生库，全部 16 KB 页对齐）
- **构建工具**：Gradle `9.9.3` / Android Gradle Plugin `9.5.3`

---

## 构建与测试

```bash
# 运行全部 JVM 单元测试
./gradlew :core:theory:test testDebugUnitTest

# 运行 Android Lint 静态检查
./gradlew :app:lintDebug

# 编译 Debug APK（分架构包 + 通用包）
./gradlew assembleDebug

# 编译仪器测试 APK
./gradlew assembleDebugAndroidTest
```

如需构建签名版 Release APK，请配置环境变量 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`（或对应的 `ANDROID_KEYSTORE_PATH` 与 `ANDROID_*` 变量），然后执行：

```bash
./gradlew assembleRelease
```

### 可选吉他分轨模型（`htdemucs_6s`）

如需在听曲扒谱前先分离吉他音轨，可在应用内一键下载官方预构建 INT8 模型（`htdemucs_6s_qint8.onnx`，`190.8 MB`，MIT 协议，支持 `GitHub 发布源` / `阿里云 OSS 镜像`），或导入本地 `.onnx` / 填写兼容的自定义 HTTPS 地址。

<details>
  <summary>本地自导出、镜像直链、SHA-256 与自定义 ONNX 规范</summary>

- **官方预选模型**：`htdemucs_6s_qint8.onnx`（`190.8 MB`，MIT 协议，基于 Meta `facebookresearch/demucs` `htdemucs_6s` 导出，采用纯实数 STFT/iSTFT 适配 Android ONNX Runtime Mobile）
- **GitHub 发布源**：`https://github.com/hujiayucc/FretLogic/releases/download/models-htdemucs-v1/htdemucs_6s_qint8.onnx`
- **阿里云 OSS 镜像**：`https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/htdemucs_6s_qint8.onnx`
- **SHA-256**：`7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c`
- **本地自导出与自定义 `.onnx` 规范**：运行 `python3 scripts/export_htdemucs_onnx.py` 即可生成。自定义模型须满足单 `float32` 输入 `[1, 2, 343980]`（44.1 kHz 立体声，不含 `complex64` 算子）及单输出 `[1, 2, 343980]`（仅吉他轨）或 `[1, 6, 2, 343980]`（六轨，索引 `4` 为吉他）。

</details>

---

## 隐私与离线说明

弦理默认完全离线运行，**无账号、无广告、无数据统计、无云同步**，所有偏好设置、收藏、最新曲谱草稿、音频扒谱、麦克风录音、导入工程音频与自定义资料库均保存在本地私有存储中直至替换或清除；导出工程包时仅在你确认后包含所选音频片段。仅当你主动触发可选云端 AI 转写/修补、手动通过「官网 / GitHub」检测应用更新，或主动点击下载可选分轨模型（官方预设或自备 HTTPS 地址）时，才会发起网络请求。

---

## 参与贡献

欢迎参与问题反馈、功能建议、多语言文案、文档改进或 Pull Request 提交。提交前请阅读 [CONTRIBUTING.zh_CN.md](CONTRIBUTING.zh_CN.md)，了解模块边界、本地校验命令与提交规范。

---

## 开源协议

Copyright (C) 2026 胡佳宇 (HUJIAYUCC)

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 开源。

内置的离线听曲扒谱与音频/Hi-Fi 组件（Spotify Basic Pitch `Apache-2.0`、ONNX Runtime `MIT`、SpeexDSP `BSD-3-Clause`、AndroidX WorkManager 与 Media3 `Apache-2.0`、`libusb 1.0.30` `LGPL-2.1+` 动态链接为 `libfretlogic_usb.so`、`libFLAC 1.5.0` `BSD-3-Clause`、`jump3r 1.0.5` `LGPL-2.1+`）均与 GPL-3.0 兼容；完整开源许可声明已打包至 APK 内（`assets/audio_licenses.json`、`assets/licenses/` 与 `assets/models/BASIC_PITCH_LICENSE.txt`），均可在应用内「第三方 SDK 与组件清单」→「查看开源协议全文」离线查看。

- 官方网站：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)（源码：[websize/](websize/)）
- 备用镜像：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 项目仓库：[https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- 版本下载：[https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases)（国内直连下载请访问官网）
- 问题反馈：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 联系邮箱：`hujiayucc@qq.com`
