<div align="center">
  <img src="docs/assets/fretlogic-preview.webp" width="100%" alt="FretLogic" />
  <h1>FretLogic</h1>
  <p><strong>100% 기기 내 오프라인 오디오 채보(Audio-to-TAB: 온디바이스 ONNX Basic Pitch + 선택형 HTDemucs 기타 분리)</strong>를 탑재하고, 코드 운지 탐색, 5도권 화성 분석, 이조 및 카포 추천, 코드 진행 연습, 대화형 6선 타브·숫자보 편집을 한곳에 담은 Android 기타 워크벤치입니다.</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="공식 사이트" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5.0" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="GNU GPLv3 라이선스" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <a href="README.zh_CN.md">简体中文</a> | <a href="README.zh_TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.es.md">Español</a> | <strong>한국어</strong>
  </p>

  <p>
    <strong><a href="https://github.com/hujiayucc/FretLogic/releases/latest">⬇ 최신 APK 다운로드 (GitHub Releases)</a></strong> · <a href="https://fretlogic.hujiayucc.cn/">공식 사이트 직통 미러</a><br />
    <sub>최신 64비트 Android 기기는 <code>app-release-arm64-v8a.apk</code>(권장), 범용 호환이 필요하면 <code>app-release-universal.apk</code>를 설치하세요.</sub>
  </p>
</div>

---

## 스크린샷

<p><strong>반딧불이(Fireflies / Liquid Glass)</strong> 다크 모드 실기기 스크린샷(<a href="https://fretlogic.hujiayucc.cn/">공식 사이트</a> / <a href="websize/">websize/</a>에서도 확인 가능):</p>

<table>
  <tr>
    <td align="center"><img src="websize/assets/images/chords-dark.webp" width="190" alt="코드 탐색 (다크)" /><br /><sub>코드 탐색</sub></td>
    <td align="center"><img src="websize/assets/images/harmony-dark.webp" width="190" alt="화성 및 5도권 (다크)" /><br /><sub>화성 및 5도권</sub></td>
    <td align="center"><img src="websize/assets/images/tab-dark.webp" width="190" alt="타브 및 숫자보 편집기 (다크)" /><br /><sub>타브 및 숫자보</sub></td>
    <td align="center"><img src="docs/assets/audio-to-tab-demo.webp" width="190" alt="오프라인 Audio-to-TAB 듀얼 트랙 동기 재생 데모 (다크)" /><br /><sub>Audio-to-TAB 동기 데모</sub></td>
  </tr>
</table>

<p align="center">
  <sub>▶ 69초 오디오 포함 전체 데모 보기(원곡 + 기타 합성 듀얼 트랙 동기): <a href="https://fretlogic.hujiayucc.cn/#demo">공식 사이트 플레이어</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-dark.mp4">다크 MP4</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-light.mp4">라이트 MP4</a></sub>
</p>

<details>
  <summary>추가 다크 화면 및 라이트 모드 갤러리 보기</summary>
  <br />
  <p><strong>추가 다크 모드 화면</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/transpose-dark.webp" width="200" alt="이조 및 카포 (다크)" /><br /><sub>이조 및 카포</sub></td>
      <td align="center"><img src="websize/assets/images/progression-dark.webp" width="200" alt="진행 및 타브 랩 (다크)" /><br /><sub>진행 및 타브 랩</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-dark.webp" width="200" alt="오프라인 Audio-to-TAB 파형 듀얼 트랙 동기 (다크)" /><br /><sub>오프라인 Audio-to-TAB</sub></td>
    </tr>
  </table>
  <p><strong>라이트 모드 전체 갤러리</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/chords-light.webp" width="200" alt="코드 탐색 (라이트)" /><br /><sub>코드 탐색</sub></td>
      <td align="center"><img src="websize/assets/images/harmony-light.webp" width="200" alt="화성 및 5도권 (라이트)" /><br /><sub>화성 및 5도권</sub></td>
      <td align="center"><img src="websize/assets/images/transpose-light.webp" width="200" alt="이조 및 카포 (라이트)" /><br /><sub>이조 및 카포</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/assets/images/progression-light.webp" width="200" alt="진행 및 타브 랩 (라이트)" /><br /><sub>진행 및 타브 랩</sub></td>
      <td align="center"><img src="websize/assets/images/tab-light.webp" width="200" alt="타브 및 숫자보 편집기 (라이트)" /><br /><sub>타브 및 숫자보</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-light.webp" width="200" alt="오프라인 Audio-to-TAB 파형 듀얼 트랙 동기 (라이트)" /><br /><sub>오프라인 Audio-to-TAB</sub></td>
    </tr>
  </table>
</details>

---

## 주요 기능

### 왜 FretLogic인가요?
- **100% 오프라인·무광고·제로 트래킹**: 계정, 광고, 통계 수집, 클라우드 종속 없이 모든 악보·녹음·모델이 기기에만 저장됩니다.
- **온디바이스 Audio-to-TAB 및 기타 분리**: 로컬 Basic Pitch(ONNX) 채보와 선택형 HTDemucs 6-스템 기타 분리, 듀얼 트랙 파형 동기화 검토를 지원합니다.
- **인체공학적 운지 및 화성학 엔진**: 모든 튜닝/카포에서 연주하기 편한 보이싱 생성, 대화형 5도권, 전조 분석, 성부 진행 최적화를 제공합니다.
- **6선 타브·숫자보·코드 악보 통합 편집**: 6선 타브, 숫자보(`1=C`), 리듬·코드 악보를 자유롭게 전환하며 온디바이스 ML Kit OCR과 선택형 BYOK AI 가져오기를 지원합니다.
- **내장 기타 합성 엔진, Hi-Fi 출력 및 다중 형식 내보내기**: Karplus-Strong 기반 5가지 기타/베이스 음색 실시간 재생, 최대 `768 kHz / 32비트` PCM·부동소수점 출력, USB DAC 단독 출력, 로컬 무손실 재생(`WAV` / `FLAC` / `DSD`), `WAV` / `RF64`, `MP3`, `MIDI`, `MusicXML`, ZIP 악보 프로젝트 내보내기를 지원합니다.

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

### 5. 대화형 악보, 오프라인 오디오 채보 및 멀티 기보 편집기
- **오프라인 오디오 채보(Audio-to-TAB)**: 로컬 오디오 파일이나 실시간 마이크 녹음을 Basic Pitch(ONNX) + SpeexDSP 리샘플링으로 100% 기기 내에서 편집 가능한 타브 초안으로 변환하며, 선택형 HTDemucs 6-스템 기타 분리를 지원합니다.
- **듀얼 트랙 동기화 검토, 구간 연습 및 즉시 재계산**: 원곡과 합성 타브를 음정 유지 배속(`0.50x`–`1.00x`), A-B 반복, 구간 반복 점진 가속 연습, 믹스 조절과 함께 동기 재생하며, 저신뢰도 마디 검토와 원본 오디오 링크 유지/재연결을 지원하고 AI 재추론 없이 BPM·1박 파형 오프셋·그리드·튜닝/카포·동음 이현 전환을 즉시 반영합니다.
- **6선 타브·숫자보·코드 악보 모드**: 6선 타브, 완전한 **숫자보**(`1=조성` 헤더, 옥타브 점, 증·감시선, 꾸밈음, 잇단음표, 셈여림·도돌이표), 리듬 악보, 코드 악보를 자유롭게 전환하고 이미지(온디바이스 ML Kit OCR), 텍스트/ChordPro, JSON, 선택형 BYOK 클라우드 AI에서 불러옵니다.
- **카포 연동 코드 참조(`X`), 주법 및 마디별 레이어 악기**: 마디별 다중 코드와 카포 기준 `X` 자동 연주, 줄 탭 인라인 입력 및 연결된 스트럼/아르페지오 화살표, 마디를 넘나드는 기타 연주 주법 렌더링·편집, 마디별 악기 지정 및 다중 악기 레이어 재생, 다중 마디 일괄 편집과 실행 취소를 지원합니다.
- **프로젝트 관리 및 내보내기**: 자동 저장·SHA-256 매니페스트·사용자 승인 시 트리밍 오디오 클립을 포함할 수 있는 ZIP 악보 프로젝트와 함께 스테레오 `WAV` / `RF64`(최대 `768 kHz`, `16`/`24`/`32비트` PCM 및 `32비트` 부동소수점, 자동 기본값 `48 kHz / 24비트`), `MP3`(`48 kHz / 192 kbps`), `MIDI`, `MusicXML 4.0`(호환성 검사 포함), 구조화된 `JSON` 악보 문서를 내보낼 수 있습니다.

<details>
  <summary>지원 오디오 형식, 실시간 재계산 옵션 및 선택형 AI 프로토콜 상세</summary>

- **오디오 입력 및 스템 분리**: `WAV` / `MP3` / `M4A` / `FLAC` / `OGG`(구간 자르기 및 10분 보호 상한 지원)와 실시간 마이크 녹음을 지원합니다. 선택형 HTDemucs는 앱 내 원탭 공식 프리셋, 로컬 `.onnx` 가져오기, 또는 사용자 지정 HTTPS 다운로드 + SHA-256 검증을 지원합니다.
- **듀얼 트랙, 연습 및 실시간 재계산 제어**: Media3 ExoPlayer 기반 음정 유지 배속(`0.50x` / `0.75x` / `1.00x`), A-B 구간 반복, 구간 반복 점진 가속 연습, 저신뢰도 마디 검토, 원곡/타브 믹스 조절을 제공하며 BPM(자동 / `0.5x` / `2x` / Tap Tempo), 1박 오프셋(파형 드래그 + `±10 ms`), 그리드(`1/16`, `1/8`, `1/8T`), 박자, 튜닝/카포, 어택 감도, 마디 코드 감지, 원탭 동음 이현 전환을 `< 100 ms` 내에 재계산합니다.
- **선택형 BYOK AI 전사/보정 및 이어받기**: 재개 가능한 AI 체크포인트, Markdown 실시간 스트림 미리보기, OpenAI Chat, OpenAI Responses, Anthropic Claude, Google Gemini, 내장 공급자 프리셋 및 개인 플랜(Poe, NanoGPT, Mistral, MiniMax, Ollama Cloud, Hugging Face, OpenRouter, ChatGPT OAuth), 선택형 로컬 USB GitHub Copilot 브리지([scripts/copilot/README.md](scripts/copilot/README.md)) 및 호환 중계 서버를 지원합니다.

</details>

### 오디오, 테마 및 라이브러리
- **기기 내 기타 합성, Hi-Fi USB DAC 및 무선 오디오**: 스틸 어쿠스틱, 나일론 클래식, 클린 일렉, 오버드라이브, 핑거스타일 베이스를 지원하며 음질(자동 및 `22.05 kHz`–`768 kHz`, `16`/`24`/`32비트` 정수 PCM·`32비트` 부동소수점), USB DAC 단독 출력(UAC1/UAC2), 로컬 무손실 재생(스테레오 `WAV` / `FLAC` 및 실험적 `DSF` / 비압축 `DFF`의 Native DSD·DoP 출력), 무선 오디오 프리셋 및 실시간 출력 경로 표시, 시스템 미디어 알림/Music Island 연동과 선택형 **백그라운드 재생**(`mediaPlayback` 포그라운드 서비스, 기본 꺼짐)을 지원하는 Android **`MediaSession`** 제어를 제공합니다.
- **테마 및 내비게이션**: 반딧불이(Liquid Glass), 클래식 스튜디오, 사이버 네온, 인더스트리얼 모노, Material You 테마와 라이트/다크/시스템 모드, 고정/플로팅/컴팩트 하단 바, 왼손잡이 미러링을 지원합니다.
- **사용자 라이브러리 및 백업**: 저장한 튜닝·코드 유형·스케일·진행의 이름 변경 및 삭제와 SAF·클립보드 JSON 백업 내보내기/가져오기/공유를 제공합니다.

---

## 프로젝트 구조

```text
FretLogic/
├── app/            # Android UI (Jetpack Compose + Material 3), 내비게이션, 설정, 로컬 저장소
├── core/
│   ├── theory/     # 순수 Kotlin 화성학 엔진 (코드 파서, 보이싱, 화성 분석, 성부 진행, TAB·숫자보 코덱, MIDI / MusicXML 4.0 내보내기)
│   ├── audio/      # 실시간 기타 합성 엔진, 마디별 다중 악기 레이어 재생, Hi-Fi PCM·WAV/RF64·MP3 내보내기, USB DAC 단독 출력·무손실 재생용 NDK/CMake 엔진 (libusb + libFLAC)
│   ├── score/      # 선택형 멀티 프로토콜 AI 클라이언트 (OpenAI Chat/Responses, Claude, Gemini, 공급자 플랜, ChatGPT OAuth, 중계 서버), 재개 가능한 체크포인트 및 암호화 설정 저장소
│   └── transcribe/ # 오프라인 Audio-to-TAB 파이프라인 (MediaCodec/마이크 디코딩, SpeexDSP JNI 리샘플러, Basic Pitch ONNX, 선택형 HTDemucs, 리듬 양자화, Viterbi TAB 매핑 및 신뢰도 검토)
├── docs/
│   ├── releases/   # 6개 언어 릴리스 노트 JSON (선택 사항)
│   └── verification/ # Hi-Fi USB DAC, 악보 내보내기, Profile 검증 문서
├── scripts/        # 자동 검증 및 모델 스크립트 (다국어 일치 확인, 오디오·Hi-Fi·악보 내보내기·APK ELF 검증, Profile 측정, Basic Pitch / HTDemucs ONNX 내보내기, Golden 대조, 개인용 Copilot USB 브리지)
└── websize/        # 정적 공식 웹사이트 (en / zh-CN / zh-TW / ja / es / ko, 다크/라이트 연동, Web Audio 데모, 스크린샷)
```

---

## 기술 스택 및 요구 사항

- **Android**: Min SDK 26 (Android 8.0+), Target / Compile SDK 37
- **언어**: Kotlin `2.5.0` (JVM Target 17)
- **UI**: Jetpack Compose (BOM `2026.12.00`), Material 3
- **저장소**: AndroidX Preferences DataStore `1.3.0`, `kotlinx-serialization-json` `1.13.0`
- **온디바이스 OCR**: Google ML Kit Latin Text Recognition `16.0.1`
- **온디바이스 오디오 채보**: ONNX Runtime Mobile `1.32.0`(16 KB 페이지 정렬), Spotify Basic Pitch(`Apache-2.0`), SpeexDSP(`BSD-3-Clause`), AndroidX WorkManager `2.12.0`, Media3 ExoPlayer `1.11.1`(선택형 온디맨드 HTDemucs `MIT` 스템 분리)
- **Hi-Fi 오디오 및 내보내기**: `libusb 1.0.30`(`LGPL-2.1+`, `libfretlogic_usb.so`로 동적 링크), `libFLAC 1.5.0`(`BSD-3-Clause`), `jump3r 1.0.5`(`LGPL-2.1+`, MP3 인코더)
- **네이티브 빌드**: Android NDK `27.0.12077973`, CMake `3.22.1`(`:core:transcribe` JNI 리샘플러 및 `:core:audio` 네이티브 USB/Hi-Fi 엔진용, 모두 16 KB 페이지 정렬)
- **빌드 시스템**: Gradle `9.9.3` / Android Gradle Plugin `9.5.3`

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

오디오 채보 전 기타 트랙을 먼저 분리하려면 앱 내에서 공식 사전 빌드 INT8 모델(`htdemucs_6s_qint8.onnx`, `190.8 MB`, MIT 라이선스, `GitHub 릴리스` / `Aliyun OSS 미러`)을 한 번의 탭으로 다운로드하거나, 로컬 `.onnx` 가져오기 또는 호환 HTTPS URL을 입력할 수 있습니다.

<details>
  <summary>직접 내보내기, 다운로드 미러, SHA-256 및 사용자 ONNX 규격</summary>

- **공식 사전 빌드 모델**: `htdemucs_6s_qint8.onnx` (`190.8 MB`, MIT 라이선스, Meta `facebookresearch/demucs` `htdemucs_6s`를 Android ONNX Runtime Mobile용 실수 STFT/iSTFT로 내보냄)
- **GitHub 릴리스**: `https://github.com/hujiayucc/FretLogic/releases/download/models-htdemucs-v1/htdemucs_6s_qint8.onnx`
- **Aliyun OSS 미러**: `https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/htdemucs_6s_qint8.onnx`
- **SHA-256**: `7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c`
- **직접 내보내기 / 사용자 `.onnx` 규격**: `python3 scripts/export_htdemucs_onnx.py`로 생성할 수 있습니다. 사용자 모델은 단일 `float32` 입력 `[1, 2, 343980]`(44.1 kHz 스테레오, `complex64` 연산 미포함)과 단일 출력 `[1, 2, 343980]`(기타 단독) 또는 `[1, 6, 2, 343980]`(6-스템, 기타 인덱스 `4`)을 지원해야 합니다.

</details>

---

## 개인정보 보호 및 오프라인 설계

FretLogic은 **계정, 광고, 사용 통계, 클라우드 동기화 없이** 완전히 오프라인으로 동작하도록 설계되었습니다. 모든 환경설정, 즐겨찾기, 악보 프로젝트 아카이브, 로컬 무손실 오디오, 오디오 채보 결과, 마이크 녹음, 사용자 음악 데이터는 기기에만 보관됩니다. 선택형 클라우드 AI 악보 전사/보정, 수동 업데이트 확인(`공식 사이트` 또는 `GitHub`), 또는 선택형 스템 분리 모델 다운로드(공식 프리셋 또는 사용자 지정 HTTPS URL)를 실행할 때만 네트워크 요청을 보냅니다.

---

## 기여하기

버그 제보, 기능 제안, 번역 개선, 문서 보완, Pull Request 등 모든 기여를 환영합니다. 제출 전 [CONTRIBUTING.ko.md](CONTRIBUTING.ko.md)를 읽어 모듈 경계, 로컬 검증 명령어, 커밋 및 PR 규칙을 확인해 주세요.

---

## 라이선스 및 문의

Copyright (C) 2026 HUJIAYUCC

본 프로젝트는 [GNU General Public License v3.0 (GPL-3.0)](LICENSE)에 따라 배포됩니다.

내장된 오프라인 오디오 채보 및 Hi-Fi 오디오 구성 요소(Spotify Basic Pitch `Apache-2.0`, ONNX Runtime `MIT`, SpeexDSP `BSD-3-Clause`, AndroidX WorkManager 및 Media3 `Apache-2.0`, `libusb 1.0.30` `LGPL-2.1+`(`libfretlogic_usb.so`로 동적 링크), `libFLAC 1.5.0` `BSD-3-Clause`, `jump3r 1.0.5` `LGPL-2.1+`)는 모두 GPL-3.0과 호환되며, 전체 라이선스 전문은 APK 내에 포함되어(`assets/audio_licenses.json`, `assets/licenses/`, `assets/models/BASIC_PITCH_LICENSE.txt`) 앱의 **제3자 SDK 및 구성 요소 목록** → **오픈소스 라이선스 보기**에서 모두 오프라인으로 확인할 수 있습니다.

- 공식 사이트: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/) ([websize/](websize/))
- 웹사이트 미러: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 저장소: [https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- 릴리스: [https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases) (공식 사이트에서 직접 미러 다운로드 가능)
- 이슈 제보: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 연락처: `hujiayucc@qq.com`
