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
│   ├── theory/     # 纯 Kotlin/JVM 乐理引擎（严禁引入 Android Framework 依赖）
│   ├── audio/      # 实时吉他音频合成引擎与离线 PCM/WAV 渲染导出
│   └── score/      # 曲谱编解码（TAB/ChordPro/JSON）与可选用户自配 AI 客户端
├── scripts/        # 自动化校验脚本（verify_i18n.py、verify_audio.py、verify_device.sh）
└── websize/        # 静态官网页面（zh-CN / zh-TW / en / ja / es / ko 六语、子集化 WOFF2 字体、latest.json）
```

### 核心红线
1. **离线优先与零隐私采集**：应用无账号、无广告、无数据统计、无后台遥测；外部网络请求仅允许在用户主动触发对应功能时发起（例如 `:core:score` 中的 AI 请求或用户手动触发的更新检测）。
2. **保持 `:core:theory` 纯净**：`:core:theory` 使用 `org.jetbrains.kotlin.jvm` 插件构建，请勿引入 Android SDK 相关依赖。
3. **六语资源严格同步**：新增或修改应用文案时，必须同步更新以下六个目录并在合并前通过校验：
   - `app/src/main/res/values/strings.xml`（English）
   - `app/src/main/res/values-b+zh+Hans/strings.xml`（简体中文）
   - `app/src/main/res/values-b+zh+Hant/strings.xml`（繁體中文）
   - `app/src/main/res/values-ja/strings.xml`（日本語）
   - `app/src/main/res/values-es/strings.xml`（Español）
   - `app/src/main/res/values-ko/strings.xml`（한국어）
4. **严禁提交敏感信息与本机配置**：切勿提交签名证书（`*.jks`、`*.keystore`）、`local.properties`、`keystore.properties`、`.env` 或任何 Token/密钥。

---

## 本地开发环境配置

### 基础环境要求
- **JDK**：Java 17
- **Android SDK**：`platforms;android-37.0` 与 `build-tools;37.0.0`（AGP `8.13.2`、Kotlin `2.0.21`、Gradle `8.13`）
- **Python 3**：用于运行 `scripts/` 下的本地校验脚本
- **Node.js** *（可选）*：修改 `websize/js/app.js` 时用于本地语法检查

### 关于 `gradle.properties` 的构建提示
仓库根目录 [gradle.properties](gradle.properties) 中为适配 Ubuntu ARM64 环境配置了 `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2`。在 x86_64 Linux、macOS 或 Windows 开发机上构建时，建议通过命令行参数覆盖为本机 SDK 的 `aapt2` 路径，避免把本机路径改动提交到仓库：

```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
```

---

## 测试与验证清单

提交 Pull Request 前，请按改动范围运行以下校验：

```bash
# 1. 校验六语 strings.xml 的键名与格式化占位符是否一致
python3 -B scripts/verify_i18n.py

# 2. 运行 JVM 单元测试（包含乐理引擎与音频合成测试）
./gradlew :core:theory:test testDebugUnitTest

# 3. 校验单元测试生成的 WAV 音频输出（位于 core/audio/build/test-audio）
python3 -B scripts/verify_audio.py

# 4. 运行 Android Lint 静态检查并编译 Debug APK
./gradlew :app:lintDebug assembleDebug
```

如需运行真机/模拟器集成验收（需提前连接 `adb` 设备，`FRETLOGIC_DEVICE` 默认值为 `127.0.0.1:33445`）：

```bash
./gradlew assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

若改动涉及静态官网 `websize/`：
- 使用 `node --check websize/js/app.js` 检查脚本语法。
- 确保 `websize/js/app.js` 与 `websize/index.html` 中 `zh-CN`、`zh-TW`、`en`、`ja`、`es`、`ko` 六语词条键一致。
- 若页面文案新增了中文字符，请同步更新 `websize/fonts/` 下的字体子集并保留 `websize/fonts/OFL.txt`。
- 非必要请勿手动改动 `websize/latest.json` 中的发布哈希；正式发版时由 CI 自动生成并回写。

---

## Pull Request 与提交规范

1. **分支管理**：Fork 本仓库后从 `main` 拉取功能或修复分支。
2. **提交信息（Commit Message）**：建议遵循 Conventional Commits 风格，与仓库历史保持一致：
   - 如 `feat:`、`fix:`、`docs:`、`refactor:`、`test:`、`chore:`（可加作用域，例如 `chore(web): ...`）。
3. **保持改动聚焦**：功能/修复 PR 中避免混入无关格式整理或大范围顺手改写。
4. **注明验证情况**：在 PR 描述中说明改动涉及的模块以及实际执行并通过的命令。
5. **版本发布说明**：正式发布由维护者推送 `<versionCode>-<versionName>`（如 `1-1.0.0`）格式 Tag 触发 `.github/workflows/build-release.yml` 自动完成，常规 PR 无需自行修改版本号或创建 Tag。

---

## 开源协议与联系方式

向弦理（FretLogic）提交的所有贡献均视为基于 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 协议授权。

- 官方网站：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- 备用镜像：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 问题反馈：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 联系邮箱：`hujiayucc@qq.com`
