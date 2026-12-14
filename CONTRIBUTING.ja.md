<div align="center">
  <h1>FretLogic への貢献ガイド</h1>
  <p>FretLogic の開発・改善にご関心をお寄せいただきありがとうございます。</p>
  <p>
    <a href="CONTRIBUTING.md">English</a> | <a href="CONTRIBUTING.zh_CN.md">简体中文</a> | <a href="CONTRIBUTING.zh_TW.md">繁體中文</a> | <strong>日本語</strong> | <a href="CONTRIBUTING.es.md">Español</a> | <a href="CONTRIBUTING.ko.md">한국어</a>
  </p>
</div>

---

## 貢献の方法

- **バグ報告**：[GitHub Issues](https://github.com/hujiayucc/FretLogic/issues) にて、端末モデル、Android バージョン、アプリバージョン／Tag、再現手順、期待される動作と実際の動作をお知らせください。任意機能の AI 文字起こし・修復に関する問題では、利用しているプロトコル／プロバイダ種別のみ記載し、**個人の API キーや秘匿エンドポイントは貼り付けないでください**。
- **機能改善の提案**：コード押弦アルゴリズム、和声分析、チューニング、奏法・音色、タブ譜編集 UX、アクセシビリティに関するご提案を歓迎します。
- **Pull Request の提出**：バグ修正、楽理・オーディオユニットテスト追加、Compose UI 改善、多言語翻訳の充実、静的公式サイト（`websize/`）のブラッシュアップなどを歓迎します。

---

## プロジェクト構成と開発方針

コードを変更する前に、各モジュールの責務と基本方針をご確認ください：

```text
FretLogic/
├── app/            # Android UI（Jetpack Compose + Material 3）、画面遷移、設定、DataStore 永続化
├── core/
│   ├── theory/     # 純 Kotlin/JVM 楽理エンジンおよび MIDI / MusicXML 4.0 書き出し（Android フレームワーク依存の追加禁止）
│   ├── audio/      # リアルタイムギター合成、小節別レイヤー楽器、Hi-Fi PCM/WAV/RF64・MP3 書き出し、USB DAC 排他出力・ロスレス再生用 NDK/CMake エンジン（libusb + libFLAC）
│   ├── score/      # 楽譜コーデック（TAB/ChordPro/JSON）、任意設定の AI クライアント、再開可能な AI チェックポイント＆プロバイダプラン／ブリッジ
│   └── transcribe/ # オフライン音声→TAB譜変換パイプライン（Basic Pitch ONNX、NDK/CMake C++ DSP、任意 HTDemucs 分離）
├── docs/
│   ├── releases/   # 任意の 6 言語リリースノート JSON（Android Release CI が自動読み込み）
│   └── verification/ # Hi-Fi USB DAC・記譜書き出し・Profile 検証ガイド
├── scripts/        # 自動化・検証スクリプト（verify_i18n.py、verify_audio_licenses.py、verify_web_fonts.py、subset_web_fonts.py、test_asset_checks.py、verify_audio.py、verify_debug_apks.py、verify_hifi.sh、verify_score_exports.py、prepare_guitarset.py、verify_device.sh、profile_release.sh、generate_release_notes.py、copilot/）
└── websize/        # 静的サイト（zh-CN / zh-TW / en / ja / es / ko 6 言語、サブセット化 WOFF2 フォント、latest.json）
```

### 厳守事項
1. **オフライン優先＆ゼロトラッキング**：アカウント、広告、アナリティクス、バックグラウンド通信は一切設けません。外部通信はユーザーが明示的に操作した場合のみ許可されます（`:core:score` の AI リクエスト、`:core:transcribe` の任意プリセット分離モデルダウンロード、手動のアップデート確認など）。
2. **`:core:theory` の純粋性維持**：`:core:theory` は `org.jetbrains.kotlin.jvm` プラグインでビルドされます。Android SDK への依存を追加しないでください。
3. **6 言語リソースの厳密な同期**：ユーザー向け Android 文字列リソースを追加・更新する際は、`app/src/main/res/` と `core/score/src/main/res/` の両方にある以下 6 ファイルを同時に更新し、`python3 -B scripts/verify_i18n.py` を通過させてください：
   - `values/strings.xml`（English）
   - `values-b+zh+Hans/strings.xml`（简体中文）
   - `values-b+zh+Hant/strings.xml`（繁體中文）
   - `values-ja/strings.xml`（日本語）
   - `values-es/strings.xml`（Español）
   - `values-ko/strings.xml`（한국어）
4. **秘密鍵・ローカル設定のコミット禁止**：署名用キーストア（`*.jks`、`*.keystore`）、`local.properties`、`keystore.properties`、`.env`、API トークン等は絶対にコミットしないでください。

---

## ローカル開発環境の準備

### 前提要件
- **JDK**：Java 17（CI では Temurin 17 を使用）
- **Android SDK**：`platforms;android-37.2`、`build-tools;37.0.0`、`ndk;27.0.12077973`、`cmake;3.22.1`（AGP `9.5.3`、Kotlin `2.5.0`、Gradle `9.9.3`、バージョン定義は `gradle/libs.versions.toml` に一元化）
- **Python 3**：`scripts/` 配下の検証およびリリースノート生成スクリプト実行に使用
- **Node.js** *（任意、`scripts/copilot/` 利用時は `22.12+`）*：`websize/js/app.js` 編集時の構文チェックおよび `scripts/copilot/` の個人用 GitHub Copilot USB ブリッジ検証に使用
- **ホスト向けネイティブ・書き出し検証ツール** *（Linux）*：Linux で `:core:transcribe:testDebugUnitTest`（`buildHostTestResampler` によるホスト向け SpeexDSP JNI ビルド）を実行するには `clang` と `clang++` が必要です。任意で `scripts/verify_hifi.sh` 用に `libusb`・`ffmpeg`、`scripts/verify_score_exports.py` 用に Python パッケージ `mido`・`lxml`・`verovio` を導入できます

### `gradle.properties` に関するビルド補足
ルートディレクトリの [gradle.properties](gradle.properties) には、Ubuntu ARM64 ビルド環境向けに `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2` が設定されています。x86_64 Linux、macOS、Windows 環境でビルドする場合は、`gradle.properties` 自体を変更してコミットするのではなく、コマンドライン引数でローカル SDK の `aapt2` パスを上書きしてください：

```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
```

---

## 検証・テスト手順

Pull Request を作成する前に、変更範囲に応じたチェックを実行してください：

```bash
# 1. 6 言語の strings.xml 一致性と同梱音声ライセンス一覧・本文を検証
python3 -B scripts/verify_i18n.py
python3 -B scripts/verify_audio_licenses.py

# 2. JVM ユニットテストを実行（楽理エンジン・オーディオ合成テストを含む）
./gradlew :core:theory:test testDebugUnitTest

# 3. ユニットテストが出力した WAV ファイルを検証（core/audio/build/test-audio 配下）
python3 -B scripts/verify_audio.py

# 4. 全 Android モジュールの Android Lint を実行し Debug APK をビルド
./gradlew :app:lintDebug :core:audio:lintDebug :core:score:lintDebug :core:transcribe:lintDebug assembleDebug

# 5. 全 5 種の Debug APK について同梱音声ライセンス・ネイティブ ABI・16 KB ELF アライメントを検証
python3 -B scripts/verify_debug_apks.py --allow-existing-mlkit
```

実機・エミュレータでの結合テストを実行する場合（`adb` 接続が必要、`FRETLOGIC_DEVICE` の既定値は `127.0.0.1:33445`）：

```bash
./gradlew assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

任意の Hi-Fi・記譜書き出し・Profile 検証（詳細は `docs/verification/README.md` および `docs/verification/HiFi.md` を参照）：

```bash
# ホスト環境での Hi-Fi ネイティブ＆FLAC/DSD/USB 検証（Linux）
bash scripts/verify_hifi.sh

# MIDI ＆ MusicXML 4.0 書き出し検証
./gradlew :core:theory:test --tests '*EcosystemExportTest'
python3 -B scripts/verify_score_exports.py /path/to/musicxml-4.0-schema

# 性能計測向け Profile ビルド
./gradlew :app:assembleProfile
```

`websize/` を変更する場合：
- `node --check websize/js/app.js` で JS 構文エラーがないことを確認してください。
- `websize/js/app.js` と `websize/index.html` の `zh-CN` / `zh-TW` / `en` / `ja` / `es` / `ko` 全言語キー整合性を維持してください。
- 表示文言に新たな CJK 文字を追加した場合は、`scripts/web_fonts_requirements.txt` を導入のうえ `python3 -B scripts/subset_web_fonts.py` で `websize/assets/fonts/` のサブセットフォントを再生成し、`python3 -B scripts/verify_web_fonts.py` でグリフ網羅を検証し、`websize/assets/fonts/OFL.txt` を保持してください。
- リリースマニフェストのハッシュ等を修正する場合を除き、`websize/latest.json` を手動編集しないでください（通常はタグリリース CI が自動更新します）。

---

## GitHub Actions とリリースワークフロー

FretLogic は `.github/workflows/` 配下の 3 つのワークフローで品質チェック・リリース・公式サイト配信を自動化しています：

### 1. Android quality（[quality.yml](.github/workflows/quality.yml)）
- **トリガー**：Pull Request、`main` へのプッシュ、手動 `workflow_dispatch`。
- **検証内容**：`verify_i18n.py`、`node --check websize/js/app.js`、`verify_audio_licenses.py`、`verify_web_fonts.py`、`test_asset_checks.py` を実行し、全 5 モジュールの JVM ユニットテスト、4 モジュールの `lintDebug`（指摘 0 件必須）、Debug／テスト APK ビルドを実行（Kotlin コンパイラ警告が出た場合は失敗）。さらに合成 WAV 検証（`verify_audio.py`）、全 5 種 Debug APK の同梱音声ライセンスと 16 KB ELF アライメント検証（`verify_debug_apks.py --allow-existing-mlkit`）、GuitarSet 回帰指標レポートを確認します。

### 2. Android Release（[build-release.yml](.github/workflows/build-release.yml)）
- **トリガー**：`^([1-9][0-9]*)-([0-9]+\.[0-9]+\.[0-9]+)$` 形式のタグのプッシュ（例：`2-1.0.1` → `versionCode=2`、`versionName=1.0.1`、リリースタイトル `v1.0.1`）、または `tag` 入力を指定した手動 `workflow_dispatch`。
- **ビルドと検証**：`ubuntu-latest` 上で Temurin JDK 17 を用意し、`platforms;android-37.2`、`build-tools;37.0.0`、`ndk;27.0.12077973`、`cmake;3.22.1` を導入して `./gradlew :app:assembleRelease`（`-Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"`、`-PreleaseVersionCode`、`-PreleaseVersionName`）を実行します。続いて 5 種の APK（`arm64-v8a`、`universal`、`armeabi-v7a`、`x86_64`、`x86`）に含まれる同梱音声ライセンス（`verify_audio_licenses.py`）・`.so` ABI・`apksigner` による v2/v3 署名を検証し、`SHA256SUMS.txt` と `latest.json` を生成します。
- **多言語リリースノート**：`python3 -B scripts/generate_release_notes.py` を実行し、直前のアプリバージョンタグとの差分を抽出します（非アプリタグおよび `chore(web): update release manifest` は除外）。`docs/releases/<tag>.json`（または `docs/releases/v<version>.json`）が存在する場合は 6 言語ノート（`en` を展開、`zh-Hans` / `zh-Hant` / `ja` / `es` / `ko` を折りたたみ）を生成して `latest.json` に `releaseNotes` と `releaseNotesI18n` を書き込み、存在しない場合は英語 Conventional Commits から自動分類します（annotated tag や `CHANGELOG.md` のハイライトにも対応）。メンテナはタグ作成前に次のコマンドで 6 言語テンプレートを出力できます：
  ```bash
  python3 -B scripts/generate_release_notes.py --tag <tag> --repo hujiayucc/FretLogic --dump-template docs/releases/<tag>.json --out-body /tmp/release-notes.md
  ```
- **公開とシークレット**：5 種の APK、`SHA256SUMS.txt`、`latest.json` を GitHub Releases に公開します。署名には `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`（または `ANDROID_*` エイリアス）が必要です。`OSS_ACCESS_KEY_ID`、`OSS_ACCESS_KEY_SECRET`、`OSS_BUCKET`、`OSS_ENDPOINT`（任意で `OSS_PREFIX`、`OSS_PUBLIC_BASE_URL`）が設定されている場合は Aliyun OSS へも自動アップロードされ、最後に `websize/latest.json` を `main` へ同期して `pages.yml` を起動します。

### 3. Deploy Pages（[pages.yml](.github/workflows/pages.yml)）
- **トリガー**：`websize/**` または `.github/workflows/pages.yml` を変更した `main` へのプッシュ、手動 `workflow_dispatch`、または `build-release.yml` による `websize/latest.json` 同期後の自動ディスパッチ。
- **処理内容**：`verify_web_fonts.py` を実行したうえで、`websize/` を Pages アーティファクトとしてアップロードし、GitHub Pages へデプロイします。

---

## Pull Request とコミット規約

1. **ブランチ運用**：リポジトリを Fork し、`main` ブランチから作業用ブランチを作成してください。
2. **コミットメッセージ**：リポジトリ履歴に合わせて Conventional Commits 形式を推奨します（リリース時に `scripts/generate_release_notes.py` が自動分類に利用します）：
   - 例：`feat:`、`fix:`、`perf:`、`refactor:`、`docs:`、`test:`、`ci:`、`chore:`（任意で `chore(web): ...` のようにスコープ付与可、破壊的変更は `!` を付与）。
3. **変更を最小限に保つ**：機能追加・修正 PR に無関係な整形や大規模リファクタリングを混在させないでください。
4. **確認内容を明記する**：PR 本文に変更対象モジュールとローカルで実行・通過したテストコマンドを記載してください。
5. **リリースについて**：正式リリースはメンテナが `<versionCode>-<versionName>`（例：`2-1.0.1`）形式のタグをプッシュして `.github/workflows/build-release.yml` 経由で公開します（詳細は上記「GitHub Actions とリリースワークフロー」を参照）。機能・修正 PR でバージョン番号やタグを編集する必要はありません。

---

## ライセンスと連絡先

FretLogic へのすべての貢献は、**[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** の下でライセンス提供されるものとみなします。

- 公式サイト：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- 予備ミラー：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- Issue 報告：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 連絡先：`hujiayucc@qq.com`
