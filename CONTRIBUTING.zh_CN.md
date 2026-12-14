<div align="center">
  <h1>为弦理（FretLogic）做出贡献</h1>
  <p>感谢你关注并愿意参与弦理（FretLogic）的开发与改进。</p>
  <p>
    <a href="CONTRIBUTING.md">English</a> | <strong>简体中文</strong> | <a href="CONTRIBUTING.zh_TW.md">繁體中文</a> | <a href="CONTRIBUTING.ja.md">日本語</a> | <a href="CONTRIBUTING.es.md">Español</a> | <a href="CONTRIBUTING.ko.md">한국어</a>
  </p>
</div>

---

## 参与贡献的方式

- **反馈问题（Bug）**：前往 [GitHub Issues](https://github.com/hujiayucc/FretLogic/issues) 提交问题，请尽量附带设备型号、Android 系统版本、应用版本号/Tag、复现步骤以及预期与实际表现。若涉及可选的 AI 转谱/修补功能，请说明所选协议或服务商类型，**切勿粘贴个人 API Key 或敏感接口凭据**。
- **提出功能建议**：欢迎交流和弦指法算法、和声分析、调弦预设、演奏技法音色、六线谱编辑体验或无障碍改进建议。
- **提交代码与文档（PR）**：欢迎提交 Bug 修复、乐理/音频单元测试、Compose UI 优化、多语言文案完善或官网页面（`websize/`）改进。

---

## 项目架构与开发边界

修改代码前，请先了解模块划分与项目核心约束：

```text
FretLogic/
├── app/            # Android 界面层（Jetpack Compose + Material 3）、导航、设置与 DataStore 持久化
├── core/
│   ├── theory/     # 纯 Kotlin/JVM 乐理引擎与 MIDI / MusicXML 4.0 导出（严禁引入 Android Framework 依赖）
│   ├── audio/      # 实时吉他合成、分小节多层乐器、Hi-Fi PCM/WAV/RF64 与 MP3 导出、独占 USB DAC 与无损解码 NDK/CMake 引擎（libusb + libFLAC）
│   ├── score/      # 曲谱编解码（TAB/ChordPro/JSON）、可选用户自配 AI 客户端、可续传 AI 检查点与厂商套餐/桥接
│   └── transcribe/ # 离线音频转六线谱管线（Basic Pitch ONNX、NDK/CMake C++ DSP、可选 HTDemucs 分轨）
├── docs/
│   ├── releases/   # 可选 6 语言版本更新日志 JSON（供 Android Release CI 自动读取）
│   └── verification/ # Hi-Fi USB DAC、曲谱导出与 Profile 性能验证指南
├── scripts/        # 自动化与校验脚本（verify_i18n.py、verify_audio_licenses.py、verify_web_fonts.py、subset_web_fonts.py、test_asset_checks.py、verify_audio.py、verify_debug_apks.py、verify_hifi.sh、verify_score_exports.py、prepare_guitarset.py、verify_device.sh、profile_release.sh、generate_release_notes.py、copilot/）
└── websize/        # 静态官网页面（zh-CN / zh-TW / en / ja / es / ko 六语、子集化 WOFF2 字体、latest.json）
```

### 核心红线
1. **离线优先与零隐私采集**：应用无账号、无广告、无数据统计、无后台遥测；外部网络请求仅允许在用户主动触发对应功能时发起（例如 `:core:score` 中的 AI 请求、`:core:transcribe` 中的可选分轨模型下载，或用户手动触发的更新检测）。
2. **保持 `:core:theory` 纯净**：`:core:theory` 使用 `org.jetbrains.kotlin.jvm` 插件构建，请勿引入 Android SDK 相关依赖。
3. **六语资源严格同步**：新增或修改应用文案时，必须同步更新 `app/src/main/res/` 与 `core/score/src/main/res/` 下以下六个目录并在合并前通过 `python3 -B scripts/verify_i18n.py` 校验：
   - `values/strings.xml`（English）
   - `values-b+zh+Hans/strings.xml`（简体中文）
   - `values-b+zh+Hant/strings.xml`（繁體中文）
   - `values-ja/strings.xml`（日本語）
   - `values-es/strings.xml`（Español）
   - `values-ko/strings.xml`（한국어）
4. **严禁提交敏感信息与本机配置**：切勿提交签名证书（`*.jks`、`*.keystore`）、`local.properties`、`keystore.properties`、`.env` 或任何 Token/密钥。

---

## 本地开发环境配置

### 基础环境要求
- **JDK**：Java 17（CI 使用 Temurin 17）
- **Android SDK**：`platforms;android-37.2`、`build-tools;37.0.0`、`ndk;27.0.12077973` 与 `cmake;3.22.1`（AGP `9.5.3`、Kotlin `2.5.0`、Gradle `9.9.3`，依赖版本统一收口在 `gradle/libs.versions.toml`）
- **Python 3**：用于运行 `scripts/` 下的本地校验与发布日志生成脚本
- **Node.js** *（可选；使用 `scripts/copilot/` 需 `22.12+`）*：用于检查 `websize/js/app.js` 语法以及测试 `scripts/copilot/` 中的个人 GitHub Copilot USB 桥接
- **宿主机原生与导出校验工具** *（Linux）*：Linux 下运行 `:core:transcribe:testDebugUnitTest`（通过 `buildHostTestResampler` 编译宿主机 SpeexDSP JNI）需要 `clang` 与 `clang++`；可选安装 `libusb`、`ffmpeg` 以运行 `scripts/verify_hifi.sh`，以及 Python 依赖 `mido`、`lxml`、`verovio` 以运行 `scripts/verify_score_exports.py`

### 关于 `gradle.properties` 的构建提示
仓库根目录 [gradle.properties](gradle.properties) 中为适配 Ubuntu ARM64 环境配置了 `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2`。在 x86_64 Linux、macOS 或 Windows 开发机上构建时，建议通过命令行参数覆盖为本机 SDK 的 `aapt2` 路径，避免把本机路径改动提交到仓库：

```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
```

---

## 测试与验证清单

提交 Pull Request 前，请按改动范围运行以下校验：

```bash
# 1. 校验六语 strings.xml 一致性与内置音频许可清单/全文
python3 -B scripts/verify_i18n.py
python3 -B scripts/verify_audio_licenses.py

# 2. 运行 JVM 单元测试（包含乐理引擎与音频合成测试）
./gradlew :core:theory:test testDebugUnitTest

# 3. 校验单元测试生成的 WAV 音频输出（位于 core/audio/build/test-audio）
python3 -B scripts/verify_audio.py

# 4. 运行全部 Android 模块 Lint 静态检查并编译 Debug APK
./gradlew :app:lintDebug :core:audio:lintDebug :core:score:lintDebug :core:transcribe:lintDebug assembleDebug

# 5. 校验 5 个 Debug APK 的内置音频许可、原生 ABI 覆盖与 16 KB ELF 页对齐
python3 -B scripts/verify_debug_apks.py --allow-existing-mlkit
```

如需运行真机/模拟器集成验收（需提前连接 `adb` 设备，`FRETLOGIC_DEVICE` 默认值为 `127.0.0.1:33445`）：

```bash
./gradlew assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

可选的 Hi-Fi、曲谱导出与 Profile 性能验证（详见 `docs/verification/README.md` 与 `docs/verification/HiFi.md`）：

```bash
# 宿主机 Hi-Fi 原生引擎与 FLAC/DSD/USB 校验（Linux）
bash scripts/verify_hifi.sh

# MIDI 与 MusicXML 4.0 生态导出校验
./gradlew :core:theory:test --tests '*EcosystemExportTest'
python3 -B scripts/verify_score_exports.py /path/to/musicxml-4.0-schema

# 构建用于性能采样的 Profile 包
./gradlew :app:assembleProfile
```

若改动涉及静态官网 `websize/`：
- 使用 `node --check websize/js/app.js` 检查脚本语法。
- 确保 `websize/js/app.js` 与 `websize/index.html` 中 `zh-CN`、`zh-TW`、`en`、`ja`、`es`、`ko` 六语词条键一致。
- 若页面文案新增了 CJK 字符，请运行 `python3 -B scripts/subset_web_fonts.py` 重新生成 `websize/assets/fonts/` 字体子集，安装 `scripts/web_fonts_requirements.txt` 后运行 `python3 -B scripts/verify_web_fonts.py` 校验字形覆盖，并保留 `websize/assets/fonts/OFL.txt`。
- 非必要请勿手动改动 `websize/latest.json` 中的发布哈希；正式发版时由 CI 自动生成并回写。

---

## GitHub Actions 与自动发布流程

仓库通过 `.github/workflows/` 下的三个工作流自动完成质量门禁、发版与官网部署：

### 1. Android quality（[quality.yml](.github/workflows/quality.yml)）
- **触发条件**：Pull Request、推送至 `main` 以及手动 `workflow_dispatch`。
- **检查内容**：运行 `verify_i18n.py`、`node --check websize/js/app.js`、`verify_audio_licenses.py`、`verify_web_fonts.py` 与 `test_asset_checks.py`；执行全五模块 JVM 单元测试、四模块 `lintDebug`（要求 0 issue）并构建 Debug 与测试 APK，且任意 Kotlin 编译警告都会导致失败；随后校验合成 WAV（`verify_audio.py`）、5 个 Debug APK 的内置音频许可与 16 KB ELF 对齐（`verify_debug_apks.py --allow-existing-mlkit`）及 GuitarSet 回归指标报告。

### 2. Android Release（[build-release.yml](.github/workflows/build-release.yml)）
- **触发条件**：推送符合 `^([1-9][0-9]*)-([0-9]+\.[0-9]+\.[0-9]+)$` 格式的 Tag（例如 `2-1.0.1` 对应 `versionCode=2`、`versionName=1.0.1`、Release 标题 `v1.0.1`），或手动触发 `workflow_dispatch` 并传入 `tag`。
- **构建与签名校验**：在 `ubuntu-latest` + Temurin JDK 17 环境下安装 `platforms;android-37.2`、`build-tools;37.0.0`、`ndk;27.0.12077973`、`cmake;3.22.1`，执行 `./gradlew :app:assembleRelease`（传入 `-Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"`、`-PreleaseVersionCode`、`-PreleaseVersionName`）；随后校验 5 个架构 APK（`arm64-v8a`、`universal`、`armeabi-v7a`、`x86_64`、`x86`）内的内置音频许可（`verify_audio_licenses.py`）、`.so` ABI 是否精确匹配，并通过 `apksigner` 校验 v2/v3 签名，生成 `SHA256SUMS.txt` 与 `latest.json`。
- **多语言更新日志**：调用 `python3 -B scripts/generate_release_notes.py` 对比上一版本 App Tag（自动跳过非版本 Tag 与 `chore(web): update release manifest`）。若存在 `docs/releases/<tag>.json`（或 `docs/releases/v<version>.json`），则渲染 6 语言发布页（默认展开 `en`，折叠 `zh-Hans` / `zh-Hant` / `ja` / `es` / `ko`）并将 `releaseNotes` 与 `releaseNotesI18n` 写入 `latest.json`；否则自动按英文 Conventional Commits 分类生成（并支持 annotated tag 说明或 `CHANGELOG.md` 亮点）。维护者可在打 Tag 前生成 6 语模板：
  ```bash
  python3 -B scripts/generate_release_notes.py --tag <tag> --repo hujiayucc/FretLogic --dump-template docs/releases/<tag>.json --out-body /tmp/release-notes.md
  ```
- **发布与密钥配置**：将 5 个 APK、`SHA256SUMS.txt` 和 `latest.json` 发布到 GitHub Releases。签名需配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`（或对应的 `ANDROID_*` 别名）；若配置了 `OSS_ACCESS_KEY_ID`、`OSS_ACCESS_KEY_SECRET`、`OSS_BUCKET`、`OSS_ENDPOINT`（及可选 `OSS_PREFIX`、`OSS_PUBLIC_BASE_URL`），还会自动同步上传到阿里云 OSS。最后自动将最新的 `websize/latest.json` 回写至 `main` 分支并触发 `pages.yml`。

### 3. Deploy Pages（[pages.yml](.github/workflows/pages.yml)）
- **触发条件**：推送至 `main` 且改动了 `websize/**` 或 `.github/workflows/pages.yml`、手动 `workflow_dispatch`，或由 `build-release.yml` 回写 `websize/latest.json` 后自动触发。
- **执行动作**：运行 `verify_web_fonts.py` 校验字体子集，随后将 `websize/` 打包上传并直接部署到 GitHub Pages。

---

## Pull Request 与提交规范

1. **分支管理**：Fork 本仓库后从 `main` 拉取功能或修复分支。
2. **提交信息（Commit Message）**：建议遵循 Conventional Commits 风格，与仓库历史保持一致（发版时 `scripts/generate_release_notes.py` 会直接按类型归类）：
   - 如 `feat:`、`fix:`、`perf:`、`refactor:`、`docs:`、`test:`、`ci:`、`chore:`（可加作用域，例如 `chore(web): ...`，破坏性变更可加 `!`）。
3. **保持改动聚焦**：功能/修复 PR 中避免混入无关格式整理或大范围顺手改写。
4. **注明验证情况**：在 PR 描述中说明改动涉及的模块以及实际执行并通过的命令。
5. **版本发布说明**：正式发布由维护者推送 `<versionCode>-<versionName>`（如 `2-1.0.1`）格式 Tag 触发 `.github/workflows/build-release.yml` 自动完成（详见上文「GitHub Actions 与自动发布流程」），常规 PR 无需自行修改版本号或创建 Tag。

---

## 开源协议与联系方式

向弦理（FretLogic）提交的所有贡献均视为基于 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 协议授权。

- 官方网站：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- 备用镜像：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 问题反馈：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 联系邮箱：`hujiayucc@qq.com`
