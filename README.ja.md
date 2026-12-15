<div align="center">
  <img src="docs/assets/fretlogic-preview.webp" width="100%" alt="FretLogic" />
  <h1>FretLogic</h1>
  <p><strong>100% 端末内オフライン音声採譜（Audio-to-TAB：オンデバイス ONNX Basic Pitch + 選択式 HTDemucs ギター分離）</strong>を搭載し、コード押弦探索、五度圏・和声分析、移調・カポ提案、コード進行練習、対話型 6 線 TAB 譜・数字譜編集をひとつにまとめた Android ギターワークベンチ。</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="公式サイト" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5.0" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 ライセンス" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <a href="README.zh_CN.md">简体中文</a> | <a href="README.zh_TW.md">繁體中文</a> | <strong>日本語</strong> | <a href="README.es.md">Español</a> | <a href="README.ko.md">한국어</a>
  </p>

  <p>
    <strong><a href="https://github.com/hujiayucc/FretLogic/releases/latest">⬇ 最新 APK をダウンロード（GitHub Releases）</a></strong> · <a href="https://fretlogic.hujiayucc.cn/">公式サイト直結ミラー</a><br />
    <sub>一般的な 64-bit Android 端末には <code>app-release-arm64-v8a.apk</code>、互換性重視の場合は <code>app-release-universal.apk</code> をインストールしてください。</sub>
  </p>
</div>

---

## スクリーンショット

<p><strong>ホタル（Fireflies / リキッドガラス）</strong> テーマのダークモード実機スクリーンショット（<a href="https://fretlogic.hujiayucc.cn/">公式サイト</a> / <a href="websize/">websize/</a> でも公開中）：</p>

<table>
  <tr>
    <td align="center"><img src="websize/assets/images/chords-dark.webp" width="190" alt="コード探索（ダーク）" /><br /><sub>コード探索</sub></td>
    <td align="center"><img src="websize/assets/images/harmony-dark.webp" width="190" alt="和声・五度圏（ダーク）" /><br /><sub>和声・五度圏</sub></td>
    <td align="center"><img src="websize/assets/images/tab-dark.webp" width="190" alt="タブ譜・数字譜エディタ（ダーク）" /><br /><sub>タブ譜・数字譜</sub></td>
    <td align="center"><img src="docs/assets/audio-to-tab-demo.webp" width="190" alt="オフライン Audio-to-TAB 同期再生デモ（ダーク）" /><br /><sub>Audio-to-TAB 同期デモ</sub></td>
  </tr>
</table>

<p align="center">
  <sub>▶ 音声付きフルデモ（69秒・原曲＋ギター合成デュアルトラック同期）：<a href="https://fretlogic.hujiayucc.cn/#demo">公式サイトで再生</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-dark.mp4">ダーク MP4</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-light.mp4">ライト MP4</a></sub>
</p>

<details>
  <summary>その他のダーク画面・ライトモード一覧を見る</summary>
  <br />
  <p><strong>その他のダークモード画面</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/transpose-dark.webp" width="200" alt="移調・カポ（ダーク）" /><br /><sub>移調・カポ</sub></td>
      <td align="center"><img src="websize/assets/images/progression-dark.webp" width="200" alt="進行・タブ譜ラボ（ダーク）" /><br /><sub>進行・タブ譜ラボ</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-dark.webp" width="200" alt="オフライン Audio-to-TAB デュアルトラック同期（ダーク）" /><br /><sub>オフライン Audio-to-TAB</sub></td>
    </tr>
  </table>
  <p><strong>ライトモード一覧</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/chords-light.webp" width="200" alt="コード探索（ライト）" /><br /><sub>コード探索</sub></td>
      <td align="center"><img src="websize/assets/images/harmony-light.webp" width="200" alt="和声・五度圏（ライト）" /><br /><sub>和声・五度圏</sub></td>
      <td align="center"><img src="websize/assets/images/transpose-light.webp" width="200" alt="移調・カポ（ライト）" /><br /><sub>移調・カポ</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/assets/images/progression-light.webp" width="200" alt="進行・タブ譜ラボ（ライト）" /><br /><sub>進行・タブ譜ラボ</sub></td>
      <td align="center"><img src="websize/assets/images/tab-light.webp" width="200" alt="タブ譜・数字譜エディタ（ライト）" /><br /><sub>タブ譜・数字譜</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-light.webp" width="200" alt="オフライン Audio-to-TAB デュアルトラック同期（ライト）" /><br /><sub>オフライン Audio-to-TAB</sub></td>
    </tr>
  </table>
</details>

---

## 主な機能

### FretLogic の特徴
- **100% オフライン・ゼロトラッキング**：アカウント・広告・解析・クラウド同期は一切なし。楽譜・録音・モデルはすべて端末内に完結します。
- **端末内 Audio-to-TAB ＆ ギター分離**：オンデバイス Basic Pitch（ONNX）採譜＋選択式 HTDemucs 6 ステム分離とデュアルトラック波形同期レビューを搭載。
- **人間工学ベースの押弦＆和声エンジン**：あらゆるチューニング／カポで弾きやすいボイシングを生成し、対話型五度圏・転調分析・ボイスリーディング最適化と連携。
- **6 線 TAB 譜・数字譜・コード譜に対応**：6 線 TAB 譜・数字譜（`1=C`）・リズム譜・コード譜をシームレスに切替可能。端末内 ML Kit OCR や任意 BYOK AI 取込にも対応。
- **内蔵ギター音源・Hi-Fi 出力＆マルチ形式書き出し**：Karplus-Strong 合成による 5 種類のギター／ベース音色再生、最大 `768 kHz / 32-bit` PCM・Float 出力、USB DAC 排他出力、ローカルロスレス再生（`WAV` / `FLAC` / `DSD`）、さらに `WAV` / `RF64`、`MP3`、`MIDI`、`MusicXML`、ZIP スコアプロジェクト書き出しに対応。

### 1. コード探索
- **リアルタイム押弦生成**：スタンダード、ドロップ D、オープン G、DADGAD、半音下げ、カスタムチューニングに対応。カポ（フォーム維持 / 実音維持の 2 モード）を踏まえ、人間工学に基づき弾きやすい順にボイシングを自動ランキングします。
- **マルチビュー連携**：スワイプでポジション切り替えできる対話型コードダイアグラム、スケールを重ね表示できる 15 フレット全指板ビュー、リズム TAB ビューを備えています。
- **指板からのコード逆引き**：指板上の複数弦のフレットをタップすると、リアルタイムでコード名と度数構成を特定します。
- **カスタム拡張**：必須音・任意音を指定してカスタムコード種別やカスタムスケールを作成でき、お気に入りコードも保存できます。

### 2. 和声関係・五度圏
- **対話型五度圏**：タップまたはドラッグでキーと旋法（メジャー、ナチュラルマイナー、ハーモニックマイナー、ドリアン、ミクソリディアン）を切り替え、`F#/Gb` 長押しで異名同音表記を切り替えられます。
- **ダイアトニック＆クロマチック分析**：三和音・七和音、和声機能（`T` / `S` / `D`）、セカンダリードミナント、モーダルインターチェンジ（借用和音）、トライトーン代理（裏コード）、共通音を確認できます。
- **転調ルート分析**：転調先キーを選択すると、ピボットコード、ドミナントブリッジ、異名同音転調ルートを自動表示します。

### 3. 移調・カポ提案
- **並列比較ビュー**：プリセット進行やカスタムのローマ数字度数式を元のキーと移調先キーで並べて比較でき、コンパクトなコード図で確認できます。
- **おすすめカポ計算**：開放弦コード数とセーハ削減数で最適なカポ位置を自動ランキングし、ワンタップでキー・カポ・コード進行へ適用します。

### 4. コード進行・タブ譜ラボ
- **自由な進行編集**：コード記号またはローマ数字（例：`ii7`、`V7`、`Imaj7`）で小節を追加・編集でき、定番プリセットやカスタム進行の保存に対応します。
- **ボイスリーディング最適化**：ギター演奏性優先 / 厳格な和声の 2 方針で移動量や連続 5 度・8 度を分析・レポートします。
- **練習プレイヤー**：BPM 調整、各種ストローク / アルペジオパターン、ループ、メトロノーム、カウントイン、演奏テクニック試聴ライブラリを備えています。

### 5. 対話型スコア・オフライン音声採譜・マルチ記譜エディタ
- **オフライン音声採譜（Audio-to-TAB）**：ローカル音声ファイルまたはマイク録音から、100% 端末内で編集可能な TAB ドラフトを生成。Basic Pitch（ONNX）+ SpeexDSP リサンプリングと選択式 HTDemucs 6 ステム・ギター分離に対応します。
- **デュアルトラック同期レビュー・区間練習＆即時再計算**：原曲と合成 TAB をピッチ維持変速（`0.50x`–`1.00x`）・A-B ループ・区間ループ加速練習・ミックス調整付きで同期再生。低信頼度小節レビューと元音声リンク保持／再紐付けを備え、AI 再推論なしで BPM・1 拍目波形オフセット・グリッド・チューニング／カポ・同音異弦切替を即時反映できます。
- **6 線 TAB 譜・数字譜・コード譜モード**：6 線 TAB 譜、フル**数字譜**（`1=キー` ヘッダ、オクターブ点、増減時線、装飾音、連符、強弱・反復記号）、リズム譜、コード譜を切替可能。楽譜画像（端末内 ML Kit OCR）、テキスト／ChordPro、JSON、任意 BYOK クラウド AI から取り込めます。
- **カポ連動コード参照（`X`）・奏法＆レイヤー楽器**：1 小節に複数コードを配置してカポ連動の `X` フォームで自動発音。弦タップでの高速入力、連続ストローク／アルペジオ矢印、小節をまたぐギター奏法の描画・編集、小節ごとの楽器割り当てによるマルチ楽器レイヤー再生、複数小節の一括編集とアンドゥに対応します。
- **プロジェクト管理＆書き出し**：自動保存・SHA-256 マニフェスト・任意でユーザー承認済みトリミング音声を同梱できる ZIP スコアプロジェクトに加え、ステレオ `WAV` / `RF64`（最大 `768 kHz`、`16`/`24`/`32-bit` PCM ＆ `32-bit` Float、自動時は `48 kHz / 24-bit`）、`MP3`（`48 kHz / 192 kbps`）、`MIDI`、`MusicXML 4.0`（互換性チェック付き）、構造化 `JSON` スコアの書き出しに対応します。

<details>
  <summary>対応音声形式・即時再計算パラメータ・任意 AI プロトコル詳細</summary>

- **音声入力＆ステム分離**：`WAV` / `MP3` / `M4A` / `FLAC` / `OGG`（区間トリミング＆10 分上限ガード付き）およびマイク録音に対応。選択式 HTDemucs はアプリ内ワンタップ公式プリセット、ローカル `.onnx` インポート、またはカスタム HTTPS ダウンロード＋SHA-256 検証に対応します。
- **デュアルトラック・練習＆即時再計算コントロール**：Media3 ExoPlayer によるピッチ維持速度変更（`0.50x` / `0.75x` / `1.00x`）、A-B ループ、区間ループ加速練習、低信頼度小節レビュー、原曲／TAB ミックス調整に対応。BPM（自動 / `0.5x` / `2x` / Tap Tempo）、1 拍目オフセット（波形ドラッグ＋`±10 ms` 微調整）、グリッド（`1/16`、`1/8`、`1/8T`）、拍子、チューニング／カポ、オンセット感度、小節コード検出、ワンタップ同音異弦切替を `< 100 ms` で即時再計算します。
- **任意 BYOK AI 文字起こし・修復＆再開**：再開可能な AI チェックポイント、Markdown リアルタイムストリーム表示、OpenAI Chat、OpenAI Responses、Anthropic Claude、Google Gemini、主要プロバイダプリセット＆個人プラン（Poe、NanoGPT、Mistral、MiniMax、Ollama Cloud、Hugging Face、OpenRouter、ChatGPT OAuth）、任意のローカル USB GitHub Copilot ブリッジ（[scripts/copilot/README.md](scripts/copilot/README.md)）、および互換中継エンドポイントに対応します。

</details>

### 音源・テーマ・ライブラリ管理
- **オンデバイス合成ギター・Hi-Fi USB DAC ＆ ワイヤレス音声**：アコースティック（スチール弦）、クラシック（ナイロン弦）、エレキ（クリーン）、エレキ（オーバードライブ）、フィンガーピッキングベースを内蔵。音質設定は自動および `22.05 kHz`–`768 kHz`（`16`/`24`/`32-bit` 整数 PCM・`32-bit` Float）に対応し、USB DAC 排他出力（UAC1/UAC2）、ローカルロスレス再生（ステレオ `WAV` / `FLAC` および実験的 `DSF` / 非圧縮 `DFF` の Native DSD / DoP 出力）、ワイヤレス音声プリセット＆出力経路表示、システムメディア通知／Music Island 連携および任意の**バックグラウンド再生**（`mediaPlayback` フォアグラウンドサービス、既定オフ）対応の Android **`MediaSession`** 制御を備えています。
- **テーマ・外観カスタマイズ**：ホタル（リキッドガラス）、クラシックスタジオ、サイバーネオン、インダストリアル、Material You（ダイナミック）に加え、ライト / ダーク / システム連動、固定 / フローティング / コンパクトナビゲーションバー、レフティ表示に対応します。
- **カスタムライブラリ＆バックアップ**：保存済みのカスタムチューニング、コード種別、スケール、進行の名前変更や削除ができ、SAF やクリップボード経由で JSON バックアップをエクスポート / インポート / 共有できます。

---

## モジュール構成

```text
FretLogic/
├── app/            # Android UI（Jetpack Compose + Material 3）、画面遷移、設定、ローカル永続化
├── core/
│   ├── theory/     # 純 Kotlin 楽理エンジン（コード解析、押弦生成、和声分析、ボイスリーディング、TAB・数字譜コーデック、MIDI / MusicXML 4.0 書き出し）
│   ├── audio/      # リアルタイムギター合成エンジン、小節別レイヤー再生、Hi-Fi PCM・WAV/RF64・MP3 書き出し、USB DAC 排他出力・ロスレス再生用 NDK/CMake エンジン（libusb + libFLAC）
│   ├── score/      # 選択式マルチプロトコル AI クライアント（OpenAI Chat/Responses、Anthropic Claude、Google Gemini、プロバイダプラン、ChatGPT OAuth、互換中継）、再開可能なチェックポイントと暗号化設定ストア
│   └── transcribe/ # オフライン音声採譜パイプライン（MediaCodec/マイクデコード、SpeexDSP JNI リサンプラ、Basic Pitch ONNX、選択式 HTDemucs、リズム量子化・Viterbi TAB マッピング・信頼度レビュー）
├── docs/
│   ├── releases/   # 6 言語リリースノート JSON（任意）
│   └── verification/ # Hi-Fi USB DAC・記譜書き出し・Profile 検証ドキュメント
├── scripts/        # 自動検証・モデルスクリプト（多言語整合性、音声・Hi-Fi・記譜書き出し・APK ELF 検証、Profile 計測、Basic Pitch / HTDemucs ONNX エクスポート、Golden 照合、個人用 Copilot USB ブリッジ）
└── websize/        # 静的公式サイト（6 言語切替、明暗テーマ連動、Web Audio インタラクティブ指板デモ、実機画像）
```

---

## 技術スタック・動作要件

- **Android**：Min SDK 26（Android 8.0+）、Target / Compile SDK 37
- **言語**：Kotlin `2.5.0`（JVM Target 17）
- **UI フレームワーク**：Jetpack Compose（BOM `2026.12.00`）、Material 3
- **データ永続化**：AndroidX Preferences DataStore `1.3.0`、`kotlinx-serialization-json` `1.13.0`
- **端末内 OCR**：Google ML Kit Latin Text Recognition `16.0.1`
- **端末内音声採譜**：ONNX Runtime Mobile `1.32.0`（16 KB ページアライン対応）、Spotify Basic Pitch（`Apache-2.0`）、SpeexDSP（`BSD-3-Clause`）、AndroidX WorkManager `2.12.0`、Media3 ExoPlayer `1.11.1`（選択式オンデマンド HTDemucs `MIT` ステム分離）
- **Hi-Fi 音声・書き出し**：`libusb 1.0.30`（`LGPL-2.1+`、`libfretlogic_usb.so` として動的リンク）、`libFLAC 1.5.0`（`BSD-3-Clause`）、`jump3r 1.0.5`（`LGPL-2.1+`、MP3 エンコーダ）
- **ネイティブビルド**：Android NDK `27.0.12077973`、CMake `3.22.1`（`:core:transcribe` JNI リサンプラおよび `:core:audio` ネイティブ USB / Hi-Fi エンジン用、すべて 16 KB ページアライン対応）
- **ビルドシステム**：Gradle `9.9.4` / Android Gradle Plugin `9.5.3`

---

## ビルドとテスト

```bash
# 全 JVM ユニットテストを実行
./gradlew :core:theory:test testDebugUnitTest

# Android Lint を実行
./gradlew :app:lintDebug

# Debug APK（ABI 分割版 + ユニバーサル版）をビルド
./gradlew assembleDebug

# Instrumentation テスト APK をビルド
./gradlew assembleDebugAndroidTest
```

署名付き Release APK をビルドする場合は、`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`（または対応する `ANDROID_KEYSTORE_PATH` と `ANDROID_*` 環境変数）を設定した上で以下を実行してください：

```bash
./gradlew assembleRelease
```

### 選択式ギターパート分離モデル（`htdemucs_6s`）

音声採譜の前にギターパートを分離したい場合、アプリ内で公式ビルド済み INT8 モデル（`htdemucs_6s_qint8.onnx`、`190.8 MB`、MIT ライセンス、`GitHub Release` / `Aliyun OSS ミラー`）をワンタップでダウンロードするか、ローカルの `.onnx` ファイル読み込み／互換 HTTPS URL 入力を利用できます。

<details>
  <summary>ローカルエクスポート・ダウンロードミラー・SHA-256・カスタム ONNX 仕様</summary>

- **公式ビルド済みモデル**：`htdemucs_6s_qint8.onnx`（`190.8 MB`、MIT ライセンス、Meta `facebookresearch/demucs` の `htdemucs_6s` を Android ONNX Runtime Mobile 向け実数 STFT/iSTFT でエクスポート）
- **GitHub Release**：`https://github.com/hujiayucc/FretLogic/releases/download/models-htdemucs-v1/htdemucs_6s_qint8.onnx`
- **Aliyun OSS ミラー**：`https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/htdemucs_6s_qint8.onnx`
- **SHA-256**：`7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c`
- **ローカルエクスポート／カスタム `.onnx` 仕様**：`python3 scripts/export_htdemucs_onnx.py` で生成可能。カスタムモデルは単一 `float32` 入力 `[1, 2, 343980]`（44.1 kHz ステレオ、`complex64` 演算なし）および単一出力 `[1, 2, 343980]`（ギター単体）または `[1, 6, 2, 343980]`（6 ステム、ギターはインデックス `4`）を満たす必要があります。

</details>

---

## プライバシーとオフライン設計

FretLogic は完全にオフラインで動作するよう設計されており、**アカウント登録、広告、利用状況の収集、クラウド同期は一切行いません**。すべての設定、お気に入り、スコアプロジェクトアーカイブ、ローカルロスレス音声、音声採譜データ、マイク録音、カスタム音楽データは端末内にのみ保存されます。任意機能のクラウド AI 文字起こし・修復、手動のアプリ更新確認（公式サイト / GitHub ノード）、または任意ステム分離モデルのダウンロード（公式プリセットまたはユーザー指定 HTTPS URL）を実行するときに限り通信を行います。

---

## 貢献について

バグ報告、機能提案、多言語翻訳、ドキュメント整備、Pull Request などの貢献を歓迎します。提出前に [CONTRIBUTING.ja.md](CONTRIBUTING.ja.md) をご確認のうえ、モジュール境界、ローカル検証コマンド、およびコミット / PR ガイドラインに従ってください。

---

## ライセンスと連絡先

Copyright (C) 2026 HUJIAYUCC

本プロジェクトは [GNU General Public License v3.0 (GPL-3.0)](LICENSE) の下で公開されています。

同梱のオフライン音声採譜・Hi-Fi 音声コンポーネント（Spotify Basic Pitch `Apache-2.0`、ONNX Runtime `MIT`、SpeexDSP `BSD-3-Clause`、AndroidX WorkManager・Media3 `Apache-2.0`、`libusb 1.0.30` `LGPL-2.1+`（`libfretlogic_usb.so` として動的リンク）、`libFLAC 1.5.0` `BSD-3-Clause`、`jump3r 1.0.5` `LGPL-2.1+`）はいずれも GPL-3.0 互換であり、完全なライセンス全文は APK 内に同梱され（`assets/audio_licenses.json`、`assets/licenses/`、`assets/models/BASIC_PITCH_LICENSE.txt`）、すべてアプリ内の「利用 SDK・コンポーネント一覧」→「オープンソースライセンスを表示」からオフラインで確認できます。

- 公式サイト：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)（ソース：[websize/](websize/)）
- 予備ミラー：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- リポジトリ：[https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- リリース：[https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases)（高速ダウンロード向けミラーは公式サイトより利用可能）
- Issue 報告：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 連絡先：`hujiayucc@qq.com`
