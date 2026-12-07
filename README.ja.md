<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="128" height="128" alt="FretLogic" />
  <h1>FretLogic</h1>
  <p>コード押弦探索、和声分析、移調・カポ提案、コード進行練習、対話型タブ譜編集をひとつにまとめた完全オフライン Android ギターワークベンチ。</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="公式サイト" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 ライセンス" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <a href="README.zh_CN.md">简体中文</a> | <a href="README.zh_TW.md">繁體中文</a> | <strong>日本語</strong> | <a href="README.es.md">Español</a> | <a href="README.ko.md">한국어</a>
  </p>
</div>

---

## スクリーンショット

<p><strong>ホタル（Fireflies）</strong> テーマによる実機スクリーンショット（ライト / ダーク両対応、静的公式サイト <a href="websize/">websize/</a> でも公開中）：</p>

<table>
  <tr>
    <td align="center"><img src="websize/images/chords-light.webp" width="220" alt="コード探索（ライト）" /><br /><sub>コード探索</sub></td>
    <td align="center"><img src="websize/images/harmony-light.webp" width="220" alt="和声・五度圏（ライト）" /><br /><sub>和声・五度圏</sub></td>
    <td align="center"><img src="websize/images/transpose-light.webp" width="220" alt="移調・カポ（ライト）" /><br /><sub>移調・カポ</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="websize/images/progression-light.webp" width="220" alt="進行・タブ譜ラボ（ライト）" /><br /><sub>進行・タブ譜ラボ</sub></td>
    <td align="center"><img src="websize/images/tab-light.webp" width="220" alt="対話型タブ譜エディタ（ライト）" /><br /><sub>対話型タブ譜エディタ</sub></td>
    <td align="center"><img src="websize/images/settings-light.webp" width="220" alt="外観と設定（ライト）" /><br /><sub>外観と設定</sub></td>
  </tr>
</table>

<details>
  <summary>ダークモードのスクリーンショットを見る</summary>
  <br />
  <table>
    <tr>
      <td align="center"><img src="websize/images/chords-dark.webp" width="220" alt="コード探索（ダーク）" /><br /><sub>コード探索</sub></td>
      <td align="center"><img src="websize/images/harmony-dark.webp" width="220" alt="和声・五度圏（ダーク）" /><br /><sub>和声・五度圏</sub></td>
      <td align="center"><img src="websize/images/transpose-dark.webp" width="220" alt="移調・カポ（ダーク）" /><br /><sub>移調・カポ</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/images/progression-dark.webp" width="220" alt="進行・タブ譜ラボ（ダーク）" /><br /><sub>進行・タブ譜ラボ</sub></td>
      <td align="center"><img src="websize/images/tab-dark.webp" width="220" alt="対話型タブ譜エディタ（ダーク）" /><br /><sub>対話型タブ譜エディタ</sub></td>
      <td align="center"><img src="websize/images/settings-dark.webp" width="220" alt="外観と設定（ダーク）" /><br /><sub>外観と設定</sub></td>
    </tr>
  </table>
</details>

---

## 主な機能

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

### 5. 対話型スコア・TAB エディタ
- **6 線 TAB 譜＆コード譜モード**：白紙からの作成に加え、楽譜画像（端末内 ML Kit OCR）、テキスト / ChordPro、JSON からの読み込みに対応。必要に応じてユーザーが設定した AI 文字起こし・ドラフト修復（OpenAI Chat、OpenAI Responses、Anthropic Claude、Google Gemini、主要プロバイダプリセット・互換中継エンドポイント）も利用できます。
- **カポ連動コード参照（`X`）**：1 小節に複数のコード記号を配置でき、TAB 上の文字列に `X` を入力すると有効カポ位置のフォーム通り自動発音します。
- **高効率な編集＆複数小節操作**：弦ラインをタップしてフレットや `X` を素早く入力でき、同一拍の連続ストローク／アルペジオ矢印編集、複数小節選択によるコピー / 切り取り / 挿入・上書き貼り付け / 消去 / 削除、複数段階のアンドゥに対応します。
- **書き出し機能**：ステレオ 16-bit WAV 音声および構造化 JSON スコアファイルを書き出せます。

### 音源・テーマ・ライブラリ管理
- **オンデバイス合成ギターエンジン**：アコースティック（スチール弦）、クラシック（ナイロン弦）、エレキ（クリーン）、エレキ（オーバードライブ）、フィンガーピッキングベースを内蔵。音質設定（`22.05 kHz` / `44.1 kHz` / `96 kHz` / 自動）に対応します。
- **テーマ・外観カスタマイズ**：ホタル（リキッドガラス）、クラシックスタジオ、サイバーネオン、インダストリアル、Material You（ダイナミック）に加え、ライト / ダーク / システム連動、固定 / フローティング / コンパクトナビゲーションバー、レフティ表示に対応します。
- **カスタムライブラリ＆バックアップ**：保存済みのカスタムチューニング、コード種別、スケール、進行の名前変更や削除ができ、SAF やクリップボード経由で JSON バックアップをエクスポート / インポート / 共有できます。

---

## モジュール構成

```text
FretLogic/
├── app/            # Android UI（Jetpack Compose + Material 3）、画面遷移、設定、ローカル永続化
├── core/
│   ├── theory/     # 純 Kotlin 楽理エンジン（コード解析、押弦生成、和声分析、ボイスリーディング、TAB コーデック）
│   ├── audio/      # リアルタイムギター音色合成エンジン、PCM オフラインレンダリング、WAV 書き出し
│   └── score/      # 選択式マルチプロトコル AI クライアント（OpenAI Chat/Responses、Anthropic Claude、Google Gemini、互換中継）と暗号化設定ストア
├── scripts/        # 自動検証スクリプト（多言語整合性、音声チェック、実機検証）
└── websize/        # 静的公式サイト（6 言語切替、明暗テーマ連動、Web Audio インタラクティブ指板デモ、実機画像）
```

---

## 技術スタック・動作要件

- **Android**：Min SDK 26（Android 8.0+）、Target / Compile SDK 37
- **言語**：Kotlin `2.0.21`（JVM Target 17）
- **UI フレームワーク**：Jetpack Compose（BOM `2024.10.01`）、Material 3
- **データ永続化**：AndroidX Preferences DataStore `1.1.1`、`kotlinx-serialization-json` `1.7.3`
- **端末内 OCR**：Google ML Kit Latin Text Recognition `16.0.1`
- **ビルドシステム**：Gradle `8.13` / Android Gradle Plugin `8.13.2`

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

---

## プライバシーとオフライン設計

FretLogic は完全にオフラインで動作するよう設計されており、**アカウント登録、広告、利用状況の収集、クラウド同期は一切行いません**。すべての設定、お気に入り、カスタム音楽データは端末内にのみ保存されます。任意機能の AI 文字起こし・修復や、手動のアプリ更新確認（公式サイト / GitHub ノード）を利用する場合も、ユーザーが明示的に操作したときに限り通信を行います。

---

## 貢献について

バグ報告、機能提案、多言語翻訳、ドキュメント整備、Pull Request などの貢献を歓迎します。提出前に [CONTRIBUTING.ja.md](CONTRIBUTING.ja.md) をご確認のうえ、モジュール境界、ローカル検証コマンド、およびコミット / PR ガイドラインに従ってください。

---

## ライセンスと連絡先

Copyright (C) 2026 HUJIAYUCC

本プロジェクトは [GNU General Public License v3.0 (GPL-3.0)](LICENSE) の下で公開されています。

- 公式サイト：[https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)（ソース：[websize/](websize/)）
- 予備ミラー：[https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- リポジトリ：[https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- リリース：[https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases)（高速ダウンロード向けミラーは公式サイトより利用可能）
- Issue 報告：[https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 連絡先：`hujiayucc@qq.com`
