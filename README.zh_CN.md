<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="128" height="128" alt="弦理 FretLogic" />
  <h1>弦理（FretLogic）</h1>
  <p>一款离线优先的 Android 吉他工作台，集和弦指法查询、和声探索、移调与变调夹建议、和弦进行练习及交互式六线谱编辑于一体。</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="官网" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 许可证" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <strong>简体中文</strong> | <a href="README.zh_TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.es.md">Español</a> | <a href="README.ko.md">한국어</a>
  </p>
</div>

---

## 界面预览

<p><strong>流萤</strong> 主题真机实拍截图，支持浅色与深色双模式（同步展示于项目静态官网 <a href="websize/">websize/</a>）：</p>

<table>
  <tr>
    <td align="center"><img src="websize/images/chords-light.webp" width="220" alt="和弦探索（浅色）" /><br /><sub>和弦探索</sub></td>
    <td align="center"><img src="websize/images/harmony-light.webp" width="220" alt="和声与五度圈（浅色）" /><br /><sub>和声与五度圈</sub></td>
    <td align="center"><img src="websize/images/transpose-light.webp" width="220" alt="移调与变调夹（浅色）" /><br /><sub>移调与变调夹</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="websize/images/progression-light.webp" width="220" alt="进行与谱面实验室（浅色）" /><br /><sub>进行与谱面实验室</sub></td>
    <td align="center"><img src="websize/images/tab-light.webp" width="220" alt="交互式六线谱编辑（浅色）" /><br /><sub>交互式六线谱编辑</sub></td>
    <td align="center"><img src="websize/images/settings-light.webp" width="220" alt="外观与设置（浅色）" /><br /><sub>外观与设置</sub></td>
  </tr>
</table>

<details>
  <summary>查看深色模式截图</summary>
  <br />
  <table>
    <tr>
      <td align="center"><img src="websize/images/chords-dark.webp" width="220" alt="和弦探索（深色）" /><br /><sub>和弦探索</sub></td>
      <td align="center"><img src="websize/images/harmony-dark.webp" width="220" alt="和声与五度圈（深色）" /><br /><sub>和声与五度圈</sub></td>
      <td align="center"><img src="websize/images/transpose-dark.webp" width="220" alt="移调与变调夹（深色）" /><br /><sub>移调与变调夹</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/images/progression-dark.webp" width="220" alt="进行与谱面实验室（深色）" /><br /><sub>进行与谱面实验室</sub></td>
      <td align="center"><img src="websize/images/tab-dark.webp" width="220" alt="交互式六线谱编辑（深色）" /><br /><sub>交互式六线谱编辑</sub></td>
      <td align="center"><img src="websize/images/settings-dark.webp" width="220" alt="外观与设置（深色）" /><br /><sub>外观与设置</sub></td>
    </tr>
  </table>
</details>

---

## 核心功能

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

### 5. 交互式曲谱与六线谱编辑
- **六线谱与纯和弦谱双模式**：支持从空白谱新建，或从谱图（本机 ML Kit OCR 识谱）、文本/ChordPro、JSON 导入，也可按需配置 AI 转写与草稿修补（支持 OpenAI Chat、OpenAI Responses、Anthropic Claude、Google Gemini、内置常见厂商预设与各类中转站）。
- **变调夹指型和弦引用（`X`）**：支持单小节设置多个和弦标记，在六线谱上输入 `X` 即可按当前变调夹指型自动发声。
- **高效编辑与多选操作**：点按琴弦行内快速输入品位/`X`，支持多弦同拍连贯扫弦/琶音箭头、长按或按钮进入多选小节（复制、剪切、插入/覆盖粘贴、清空、删除）以及多步撤销。
- **多格式导出**：支持导出立体声 16-bit WAV 音频与结构化 JSON 曲谱文件。

### 音色、主题与资料库管理
- **本地吉他合成音频引擎**：内置钢弦木吉他、尼龙古典、电吉他清音、电吉他失真与指弹贝斯，支持多档采样率与音质切换（`22.05 kHz` / `44.1 kHz` / `96 kHz` / 自动）。
- **主题与外观定制**：支持流萤（液态玻璃）、经典木吉他、赛博霓虹、工业单色、莫奈动态取色；支持深浅模式、固定/悬浮/紧凑导航栏与左手镜像模式。
- **自定义资料库与备份**：支持在设置中集中重命名或删除自定义调弦、和弦类型、音阶与进行；支持通过系统文件选择器、剪贴板或分享导入导出 JSON 备份。

---

## 模块结构

```text
FretLogic/
├── app/            # Android 界面层（Jetpack Compose + Material 3）、导航、设置与本地持久化
├── core/
│   ├── theory/     # 纯 Kotlin 乐理引擎（和弦解析、指法生成、和声分析、声部进行、六线谱编解码）
│   ├── audio/      # 实时吉他音频合成引擎、PCM 离线渲染与 WAV 导出
│   └── score/      # 可选多协议 AI 转谱/修补客户端（OpenAI Chat/Responses、Anthropic Claude、Google Gemini、中转站）与加密配置存储
├── scripts/        # 自动化校验脚本（多语言一致性、音频校验、真机验证）
└── websize/        # 静态官网页面（六语切换、明暗联动、Web Audio 交互指板演示与实机截图）
```

---

## 技术栈与环境要求

- **Android**：最低支持 Android 8.0（API 26），Target / Compile SDK 37
- **语言**：Kotlin `2.0.21`（JVM Target 17）
- **UI 框架**：Jetpack Compose（BOM `2024.10.01`）、Material 3
- **数据存储**：AndroidX Preferences DataStore `1.1.1`、`kotlinx-serialization-json` `1.7.3`
- **本机识谱**：Google ML Kit Latin Text Recognition `16.0.1`
- **构建工具**：Gradle `8.13` / Android Gradle Plugin `8.13.2`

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

---

## 隐私与离线说明

弦理默认完全离线运行，**无账号、无广告、无数据统计、无云同步**，所有偏好设置、收藏与自定义资料库均保存在本地设备。仅当你主动触发 AI 转写/修补，或手动通过「官网 / GitHub」检测应用更新时，才会发起网络请求。

---

## 参与贡献

欢迎参与问题反馈、功能建议、多语言文案、文档改进或 Pull Request 提交。提交前请阅读 [CONTRIBUTING.zh_CN.md](CONTRIBUTING.zh_CN.md)，了解模块边界、本地校验命令与提交规范。

---

## 开源协议

Copyright (C) 2026 胡佳宇 (HUJIAYUCC)

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 开源。

- 官方网站：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)（源码：[websize/](websize/)）
- 备用镜像：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 项目仓库：[https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- 版本下载：[https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases)（国内直连下载请访问官网）
- 问题反馈：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 联系邮箱：`hujiayucc@qq.com`
