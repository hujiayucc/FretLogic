<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="128" height="128" alt="FretLogic" />
  <h1>FretLogic</h1>
  <p>코드 운지 탐색, 화성 분석, 이조 및 카포 추천, 코드 진행 연습, 대화형 타브 악보 편집을 한곳에 담은 오프라인 우선 Android 기타 워크벤치입니다.</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="공식 사이트" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 라이선스" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <a href="README.zh_CN.md">简体中文</a> | <a href="README.zh_TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.es.md">Español</a> | <strong>한국어</strong>
  </p>
</div>

---

## 스크린샷

<p><strong>반딧불이(Fireflies)</strong> 테마의 실기기 스크린샷이며 라이트 및 다크 모드를 지원합니다(정적 공식 사이트 <a href="websize/">websize/</a>에서도 확인 가능):</p>

<table>
  <tr>
    <td align="center"><img src="websize/images/chords-light.webp" width="220" alt="코드 탐색 (라이트)" /><br /><sub>코드 탐색</sub></td>
    <td align="center"><img src="websize/images/harmony-light.webp" width="220" alt="화성 및 5도권 (라이트)" /><br /><sub>화성 및 5도권</sub></td>
    <td align="center"><img src="websize/images/transpose-light.webp" width="220" alt="이조 및 카포 (라이트)" /><br /><sub>이조 및 카포</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="websize/images/progression-light.webp" width="220" alt="진행 및 타브 랩 (라이트)" /><br /><sub>진행 및 타브 랩</sub></td>
    <td align="center"><img src="websize/images/tab-light.webp" width="220" alt="대화형 타브 편집기 (라이트)" /><br /><sub>대화형 타브 편집기</sub></td>
    <td align="center"><img src="websize/images/settings-light.webp" width="220" alt="디자인 및 설정 (라이트)" /><br /><sub>디자인 및 설정</sub></td>
  </tr>
</table>

<details>
  <summary>다크 모드 스크린샷 보기</summary>
  <br />
  <table>
    <tr>
      <td align="center"><img src="websize/images/chords-dark.webp" width="220" alt="코드 탐색 (다크)" /><br /><sub>코드 탐색</sub></td>
      <td align="center"><img src="websize/images/harmony-dark.webp" width="220" alt="화성 및 5도권 (다크)" /><br /><sub>화성 및 5도권</sub></td>
      <td align="center"><img src="websize/images/transpose-dark.webp" width="220" alt="이조 및 카포 (다크)" /><br /><sub>이조 및 카포</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/images/progression-dark.webp" width="220" alt="진행 및 타브 랩 (다크)" /><br /><sub>진행 및 타브 랩</sub></td>
      <td align="center"><img src="websize/images/tab-dark.webp" width="220" alt="대화형 타브 편집기 (다크)" /><br /><sub>대화형 타브 편집기</sub></td>
      <td align="center"><img src="websize/images/settings-dark.webp" width="220" alt="디자인 및 설정 (다크)" /><br /><sub>디자인 및 설정</sub></td>
    </tr>
  </table>
</details>

---

## 주요 기능

### 1. 코드 탐색
- **실시간 보이싱 생성**: 스탠다드, 변칙 튜닝 및 사용자 지정 튜닝과 카포(운지 유지 / 실제 음 유지)를 반영해 인체공학적으로 편한 순위대로 운지를 생성합니다.
- **다중 뷰 지원**: 위치별로 스와이프 가능한 코드 다이어그램, 스케일 겹쳐 보기가 가능한 15프렛 전체 지판 뷰, 리듬 TAB 뷰를 제공합니다.
- **지판 코드 역검색**: 지판 위 여러 줄의 프렛을 탭해 코드 이름과 음정 구성을 실시간으로 찾아냅니다.
- **사용자 지정 코드·스케일**: 필수 음과 선택 음으로 나만의 코드 유형과 스케일을 만들고 즐겨찾기에 저장할 수 있습니다.

### 2. 화성 관계 및 5도권
- **대화형 5도권**: 탭하거나 드래그해 조성과 선법(메이저, 내추럴 마이너, 하모닉 마이너, 도리안, 믹솔리디안)을 전환하고 `F#/Gb`을 길게 눌러 이명동음 표기를 바꿀 수 있습니다.
- **다이아토닉 및 반음계 관계**: 3화음/7화음, 화성 기능(`T` / `S` / `D`), 세컨더리 도미넌트, 모달 인터체인지, 트라이톤 대리 및 공통음을 확인합니다.
- **전조 경로 분석**: 전조 목표 키를 선택하면 피벗 코드, 도미넌트 브리지, 이명동음 전조 경로를 분석해 보여줍니다.

### 3. 이조 및 카포 계산기
- **나란히 비교 보기**: 내장 진행 템플릿이나 로마 숫자 공식을 원래 키와 목표 키로 나란히 비교하며 간결한 코드 다이어그램으로 확인합니다.
- **스마트 카포 추천**: 개방현 수와 바레 감소량을 기준으로 카포 위치를 자동 추천하고, 탭 한 번으로 조성·카포·진행에 반영합니다.

### 4. 코드 진행 및 타브 랩
- **진행 빌더**: 코드 이름이나 로마 숫자(예: `ii7`, `V7`, `Imaj7`)로 마디를 편집하고 프리셋을 고르거나 사용자 진행을 저장합니다.
- **성부 진행 최적화**: 기타 연주성 우선 또는 엄격한 화성 프로필로 프렛 이동과 병행 5·8도를 줄이고 단계별 리포트를 제공합니다.
- **연습 재생**: BPM 조절, 다양한 리듬 패턴, 반복, 메트로놈, 카운트 인, 연주 주법 미리 듣기 라이브러리를 제공합니다.

### 5. 대화형 악보, 오프라인 오디오 채보 및 타브 편집기
- **오프라인 오디오 채보(Audio-to-TAB)**: 로컬 오디오 파일(`WAV` / `MP3` / `M4A` / `FLAC` / `OGG`, 구간 자르기 및 10분 보호 상한 지원) 또는 실시간 마이크 녹음에서 100% 기기 내에서 편집 가능한 타브 초안을 생성합니다. 온디바이스 Basic Pitch(ONNX) + SpeexDSP 안티앨리어싱 리샘플링을 탑재하며, 필요 시 HTDemucs 6-스템 기타 분리(로컬 `.onnx` 가져오기, 앱 내 원탭 공식 프리셋 또는 사용자 지정 HTTPS 다운로드 + SHA-256 검증)도 지원합니다.
- **듀얼 트랙 동기화 검토 및 재추론 없는 실시간 재계산**: Media3 ExoPlayer로 원곡과 합성 타브를 동기 재생하며 음정 유지 배속(`0.50x` / `0.75x` / `1.00x`), A-B 구간 반복, 원곡/타브 믹스 조절을 제공합니다. AI 추론을 다시 실행하지 않고 BPM(자동 / `0.5x` / `2x` / Tap Tempo), 1박 오프셋(파형 드래그 + ±10 ms 미세 조정), 그리드(`1/16`, `1/8`, `1/8T`), 박자, 튜닝/카포, 어택 감도, 마디 코드 감지, 원탭 동음 이현 전환을 즉시 반영할 수 있습니다.
- **6선 타브 & 코드 악보 모드**: 빈 악보 작성은 물론 이미지(온디바이스 ML Kit OCR), 텍스트/ChordPro, JSON 불러오기와 선택형 AI 전사/보정(OpenAI Chat, OpenAI Responses, Anthropic Claude, Google Gemini, 주요 프리셋 및 호환 중계 서버 지원)을 이용할 수 있습니다.
- **카포 연동 코드 참조(`X`)**: 한 마디에 여러 코드를 배치하고 줄에 `X`를 입력하면 현재 카포 기준 코드 폼대로 자동 연주됩니다.
- **빠른 편집 및 다중 선택**: 줄을 탭해 프렛/`X`를 입력하고, 연결된 스트럼/아르페지오 화살표와 다중 마디 선택(복사·잘라내기·붙여넣기·비우기·삭제), 실행 취소를 지원합니다.
- **내보내기**: 16비트 스테레오 WAV 오디오 또는 구조화된 JSON 악보 문서를 내보낼 수 있습니다.

### 오디오, 테마 및 라이브러리
- **기기 내 기타 합성 엔진**: 스틸 어쿠스틱, 나일론 클래식, 클린 일렉, 오버드라이브, 핑거스타일 베이스를 지원하며 음질(`22.05 kHz` / `44.1 kHz` / `96 kHz` / 자동)을 선택할 수 있습니다.
- **테마 및 내비게이션**: 반딧불이(Liquid Glass), 클래식 스튜디오, 사이버 네온, 인더스트리얼 모노, Material You 테마와 라이트/다크/시스템 모드, 고정/플로팅/컴팩트 하단 바, 왼손잡이 미러링을 지원합니다.
- **사용자 라이브러리 및 백업**: 저장한 튜닝·코드 유형·스케일·진행의 이름 변경 및 삭제와 SAF·클립보드 JSON 백업 내보내기/가져오기/공유를 제공합니다.

---

## 프로젝트 구조

```text
FretLogic/
├── app/            # Android UI (Jetpack Compose + Material 3), 내비게이션, 설정, 로컬 저장소
├── core/
│   ├── theory/     # 순수 Kotlin 화성학 엔진 (코드 파서, 보이싱, 화성 분석, 성부 진행, TAB 코덱)
│   ├── audio/      # 실시간 물리/합성 기타 오디오 엔진, PCM 렌더러, WAV 내보내기
│   ├── score/      # 선택형 멀티 프로토콜 AI 클라이언트 (OpenAI Chat/Responses, Claude, Gemini, 중계 서버) 및 암호화 설정 저장소
│   └── transcribe/ # 오프라인 Audio-to-TAB 파이프라인 (MediaCodec/마이크 디코딩, SpeexDSP JNI 리샘플러, Basic Pitch ONNX, 선택형 HTDemucs, 리듬 양자화 및 Viterbi TAB 매핑)
├── scripts/        # 자동 검증 및 모델 스크립트 (다국어 일치 확인, 오디오 검사, Basic Pitch / HTDemucs ONNX 내보내기 및 Golden 대조)
└── websize/        # 정적 공식 웹사이트 (en / zh-CN / zh-TW / ja / es / ko, 다크/라이트 연동, Web Audio 데모, 스크린샷)
```

---

## 기술 스택 및 요구 사항

- **Android**: Min SDK 26 (Android 8.0+), Target / Compile SDK 37
- **언어**: Kotlin `2.0.21` (JVM Target 17)
- **UI**: Jetpack Compose (BOM `2024.10.01`), Material 3
- **저장소**: AndroidX Preferences DataStore `1.1.1`, `kotlinx-serialization-json` `1.7.3`
- **온디바이스 OCR**: Google ML Kit Latin Text Recognition `16.0.1`
- **온디바이스 오디오 채보**: ONNX Runtime Mobile `1.22.0`(16 KB 페이지 정렬), Spotify Basic Pitch(`Apache-2.0`), SpeexDSP(`BSD-3-Clause`), AndroidX WorkManager `2.10.0`, Media3 ExoPlayer `1.5.1`(선택형 온디맨드 HTDemucs `MIT` 스템 분리)
- **네이티브 빌드**: Android NDK `27.0.12077973`, CMake `3.22.1`(`:core:transcribe` JNI 리샘플러용)
- **빌드 시스템**: Gradle `8.13` / Android Gradle Plugin `8.13.2`

---

## 빌드 및 테스트

```bash
# 모든 JVM 단위 테스트 실행
./gradlew :core:theory:test testDebugUnitTest

# Android Lint 실행
./gradlew :app:lintDebug

# 디버그 APK 빌드 (ABI 분할 + 통합 APK)
./gradlew assembleDebug

# 계측 테스트 APK 빌드
./gradlew assembleDebugAndroidTest
```

서명된 릴리스 APK를 빌드하려면 `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`(또는 `ANDROID_KEYSTORE_PATH` 및 해당 `ANDROID_*` 환경 변수)를 설정한 뒤 다음을 실행하세요:

```bash
./gradlew assembleRelease
```

### 선택형 기타 트랙 분리 모델 (`htdemucs_6s`)

오디오 채보 전 기타 트랙을 먼저 분리하려면 앱 내 공식 INT8 ONNX 프리셋(`GitHub 릴리스` / `OSS 미러`)을 한 번의 탭으로 채우거나, 로컬 `.onnx` 가져오기 또는 호환 HTTPS URL을 직접 입력할 수 있습니다:

- **공식 사전 빌드 모델**: `htdemucs_6s_qint8.onnx` (`190.8 MB`, MIT 라이선스, Meta `facebookresearch/demucs` `htdemucs_6s`를 Android ONNX Runtime Mobile용 실수 STFT/iSTFT로 내보냄)
- **GitHub 릴리스**: `https://github.com/hujiayucc/FretLogic/releases/download/models-htdemucs-v1/htdemucs_6s_qint8.onnx`
- **Aliyun OSS 미러**: `https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/htdemucs_6s_qint8.onnx`
- **SHA-256**: `7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c`
- **직접 내보내기 / 사용자 `.onnx` 규격**: `python3 scripts/export_htdemucs_onnx.py`로 생성할 수 있습니다. 사용자 모델은 단일 `float32` 입력 `[1, 2, 343980]`(44.1 kHz 스테레오, `complex64` 연산 미포함)과 단일 출력 `[1, 2, 343980]`(기타 단독) 또는 `[1, 6, 2, 343980]`(6-스템, 기타 인덱스 `4`)을 지원해야 합니다.

---

## 개인정보 보호 및 오프라인 설계

FretLogic은 **계정, 광고, 사용 통계, 클라우드 동기화 없이** 완전히 오프라인으로 동작하도록 설계되었습니다. 모든 환경설정, 즐겨찾기, 오디오 채보 결과, 마이크 녹음, 사용자 음악 데이터는 기기에만 보관됩니다. 선택형 클라우드 AI 악보 전사/보정, 수동 업데이트 확인(`공식 사이트` 또는 `GitHub`), 또는 선택형 스템 분리 모델 다운로드(공식 프리셋 또는 사용자 지정 HTTPS URL)를 실행할 때만 네트워크 요청을 보냅니다.

---

## 기여하기

버그 제보, 기능 제안, 번역 개선, 문서 보완, Pull Request 등 모든 기여를 환영합니다. 제출 전 [CONTRIBUTING.ko.md](CONTRIBUTING.ko.md)를 읽어 모듈 경계, 로컬 검증 명령어, 커밋 및 PR 규칙을 확인해 주세요.

---

## 라이선스 및 문의

Copyright (C) 2026 HUJIAYUCC

본 프로젝트는 [GNU General Public License v3.0 (GPL-3.0)](LICENSE)에 따라 배포됩니다.

내장된 오프라인 오디오 채보 구성 요소(Spotify Basic Pitch `Apache-2.0`, ONNX Runtime `MIT`, SpeexDSP `BSD-3-Clause`, AndroidX WorkManager 및 Media3 `Apache-2.0`)는 모두 GPL-3.0과 호환되며, 전체 라이선스 전문은 APK 내에 포함되어 앱의 **제3자 SDK 및 구성 요소 목록** → **오픈소스 라이선스 보기**에서 확인할 수 있습니다.

- 공식 사이트: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/) ([websize/](websize/))
- 웹사이트 미러: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 저장소: [https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- 릴리스: [https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases) (공식 사이트에서 직접 미러 다운로드 가능)
- 이슈 제보: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 연락처: `hujiayucc@qq.com`
