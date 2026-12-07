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
│   ├── theory/     # 純 Kotlin/JVM 楽理エンジン（Android フレームワーク依存の追加禁止）
│   ├── audio/      # リアルタイムギター合成およびオフライン PCM/WAV レンダリング
│   └── score/      # 楽譜コーデック（TAB/ChordPro/JSON）と任意設定の AI クライアント
├── scripts/        # 自動検証スクリプト（verify_i18n.py、verify_audio.py、verify_device.sh）
└── websize/        # 静的サイト（zh-CN / zh-TW / en / ja / es / ko 6 言語、サブセット化 WOFF2 フォント、latest.json）
```

### 厳守事項
1. **オフライン優先＆ゼロトラッキング**：アカウント、広告、アナリティクス、バックグラウンド通信は一切設けません。外部通信はユーザーが明示的に操作した場合のみ許可されます（`:core:score` の AI リクエストや手動のアップデート確認など）。
2. **`:core:theory` の純粋性維持**：`:core:theory` は `org.jetbrains.kotlin.jvm` プラグインでビルドされます。Android SDK への依存を追加しないでください。
3. **6 言語リソースの厳密な同期**：ユーザー向け Android 文字列リソースを追加・更新する際は、必ず以下の 6 ファイルを同時に更新し、検証を通してください：
   - `app/src/main/res/values/strings.xml`（English）
   - `app/src/main/res/values-b+zh+Hans/strings.xml`（简体中文）
   - `app/src/main/res/values-b+zh+Hant/strings.xml`（繁體中文）
   - `app/src/main/res/values-ja/strings.xml`（日本語）
   - `app/src/main/res/values-es/strings.xml`（Español）
   - `app/src/main/res/values-ko/strings.xml`（한국어）
4. **秘密鍵・ローカル設定のコミット禁止**：署名用キーストア（`*.jks`、`*.keystore`）、`local.properties`、`keystore.properties`、`.env`、API トークン等は絶対にコミットしないでください。

---

## ローカル開発環境の準備

### 前提要件
- **JDK**：Java 17
- **Android SDK**：`platforms;android-37.0` および `build-tools;37.0.0`（AGP `8.13.2`、Kotlin `2.0.21`、Gradle `8.13`）
- **Python 3**：`scripts/` 配下の検証スクリプト実行に使用
- **Node.js** *（任意）*：`websize/js/app.js` 編集時の構文チェックに使用

### `gradle.properties` に関するビルド補足
ルートディレクトリの [gradle.properties](gradle.properties) には、Ubuntu ARM64 ビルド環境向けに `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2` が設定されています。x86_64 Linux、macOS、Windows 環境でビルドする場合は、`gradle.properties` 自体を変更してコミットするのではなく、コマンドライン引数でローカル SDK の `aapt2` パスを上書きしてください：

```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
```

---

## 検証・テスト手順

Pull Request を作成する前に、変更範囲に応じたチェックを実行してください：

```bash
# 1. en / zh-Hans / zh-Hant / ja / es / ko 間で strings.xml のキーとフォーマット指定子の一致を検証
python3 -B scripts/verify_i18n.py

# 2. JVM ユニットテストを実行（楽理エンジン・オーディオ合成テストを含む）
./gradlew :core:theory:test testDebugUnitTest

# 3. ユニットテストが出力した WAV ファイルを検証（core/audio/build/test-audio 配下）
python3 -B scripts/verify_audio.py

# 4. Android Lint を実行し Debug APK をビルド
./gradlew :app:lintDebug assembleDebug
```

実機・エミュレータでの結合テストを実行する場合（`adb` 接続が必要、`FRETLOGIC_DEVICE` の既定値は `127.0.0.1:33445`）：

```bash
./gradlew assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

`websize/` を変更する場合：
- `node --check websize/js/app.js` で JS 構文エラーがないことを確認してください。
- `websize/js/app.js` と `websize/index.html` の `zh-CN` / `zh-TW` / `en` / `ja` / `es` / `ko` 全言語キー整合性を維持してください。
- 表示文言に新たな漢字等を追加した場合は、`websize/fonts/` のサブセットフォントを更新し、`websize/fonts/OFL.txt` を保持してください。
- リリースマニフェストのハッシュ等を修正する場合を除き、`websize/latest.json` を手動編集しないでください（通常はタグリリース CI が自動更新します）。

---

## Pull Request とコミット規約

1. **ブランチ運用**：リポジトリを Fork し、`main` ブランチから作業用ブランチを作成してください。
2. **コミットメッセージ**：リポジトリ履歴に合わせて Conventional Commits 形式を推奨します：
   - 例：`feat:`、`fix:`、`docs:`、`refactor:`、`test:`、`chore:`（任意で `chore(web): ...` のようにスコープ付与可）。
3. **変更を最小限に保つ**：機能追加・修正 PR に無関係な整形や大規模リファクタリングを混在させないでください。
4. **確認内容を明記する**：PR 本文に変更対象モジュールとローカルで実行・通過したテストコマンドを記載してください。
5. **リリースについて**：正式リリースはメンテナが `<versionCode>-<versionName>`（例：`1-1.0.0`）形式のタグをプッシュして `.github/workflows/build-release.yml` 経由で公開します。機能・修正 PR でバージョン番号やタグを編集する必要はありません。

---

## ライセンスと連絡先

FretLogic へのすべての貢献は、**[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** の下でライセンス提供されるものとみなします。

- 公式サイト：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- 予備ミラー：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- Issue 報告：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 連絡先：`hujiayucc@qq.com`
