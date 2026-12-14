<div align="center">
  <h1>FretLogic 기여 안내</h1>
  <p>FretLogic의 개발과 개선에 관심을 갖고 참여해 주셔서 감사합니다.</p>
  <p>
    <a href="CONTRIBUTING.md">English</a> | <a href="CONTRIBUTING.zh_CN.md">简体中文</a> | <a href="CONTRIBUTING.zh_TW.md">繁體中文</a> | <a href="CONTRIBUTING.ja.md">日本語</a> | <a href="CONTRIBUTING.es.md">Español</a> | <strong>한국어</strong>
  </p>
</div>

---

## 기여 방법

- **버그 제보**: [GitHub Issues](https://github.com/hujiayucc/FretLogic/issues)에 기기 모델, Android 버전, 앱 버전/Tag, 재현 단계, 기대 동작과 실제 동작을 함께 남겨 주세요. 선택형 AI 악보 전사/보정 관련 오류일 때는 프로토콜/제공자 유형만 적고 **개인 API 키나 민감한 엔드포인트는 붙여넣지 마세요**.
- **기능 개선 제안**: 코드 보이싱 알고리즘, 화성 분석, 튜닝, 연주 주법 및 음색, 타브 편집 UX, 접근성 관련 제안을 환영합니다.
- **Pull Request 제출**: 버그 수정, 화성학·오디오 단위 테스트 추가, Compose UI 개선, 다국어 번역 보완, 정적 웹사이트(`websize/`) 개선을 환영합니다.

---

## 프로젝트 구조 및 개발 원칙

코드를 수정하기 전에 모듈 경계와 핵심 원칙을 확인해 주세요:

```text
FretLogic/
├── app/            # Android UI (Jetpack Compose + Material 3), 내비게이션, 설정, DataStore 저장소
├── core/
│   ├── theory/     # 순수 Kotlin/JVM 화성학 엔진 및 MIDI / MusicXML 4.0 내보내기 (Android 프레임워크 의존성 추가 금지)
│   ├── audio/      # 실시간 기타 합성, 마디별 다중 악기 레이어, Hi-Fi PCM/WAV/RF64 및 MP3 내보내기, USB DAC 단독 출력·무손실 디코딩용 C++ NDK/CMake 엔진 (libusb + libFLAC)
│   ├── score/      # 악보 코덱 (TAB/ChordPro/JSON), 선택형 사용자 설정 AI 클라이언트, 재개 가능한 AI 체크포인트 및 공급자 플랜/브리지
│   └── transcribe/ # 오프라인 오디오→타브 악보 파이프라인 (Basic Pitch ONNX, NDK/CMake C++ DSP, 선택형 HTDemucs 분리)
├── docs/
│   ├── releases/   # Android Release CI에서 읽어 들이는 선택형 6개 언어 릴리스 노트 JSON
│   └── verification/ # Hi-Fi USB DAC, 악보 내보내기, Profile 빌드 검증 가이드
├── scripts/        # 자동화 및 검증 스크립트 (verify_i18n.py, verify_audio_licenses.py, verify_web_fonts.py, subset_web_fonts.py, test_asset_checks.py, verify_audio.py, verify_debug_apks.py, verify_hifi.sh, verify_score_exports.py, prepare_guitarset.py, verify_device.sh, profile_release.sh, generate_release_notes.py, copilot/)
└── websize/        # 정적 공식 사이트 (en / zh-CN / zh-TW / ja / es / ko, 서브셋 WOFF2 글꼴, latest.json)
```

### 필수 준수 사항
1. **오프라인 우선 및 무추적 원칙**: 계정, 광고, 애널리틱스, 백그라운드 통신을 추가하지 않습니다. 외부 네트워크 요청은 사용자가 명시적으로 실행한 경우(`:core:score`의 AI 요청, `:core:transcribe`의 선택형 프리셋 스템 모델 다운로드, 수동 업데이트 확인 등)에만 허용됩니다.
2. **`:core:theory` 순수성 유지**: `:core:theory`는 `org.jetbrains.kotlin.jvm`으로 빌드되므로 Android SDK 의존성을 넣지 마세요.
3. **6개 언어 리소스 동기화**: 사용자에게 노출되는 Android 문자열을 추가/수정할 때는 반드시 `app/src/main/res/`와 `core/score/src/main/res/` 양쪽의 아래 6개 파일을 함께 갱신하고 `python3 -B scripts/verify_i18n.py` 검증을 통과해야 합니다:
   - `values/strings.xml` (English)
   - `values-b+zh+Hans/strings.xml` (简体中文)
   - `values-b+zh+Hant/strings.xml` (繁體中文)
   - `values-ja/strings.xml` (日本語)
   - `values-es/strings.xml` (Español)
   - `values-ko/strings.xml` (한국어)
4. **비밀키 및 로컬 설정 커밋 금지**: 서명 키스토어(`*.jks`, `*.keystore`), `local.properties`, `keystore.properties`, `.env`, API 토큰 등은 절대 커밋하지 마세요.

---

## 로컬 개발 환경 설정

### 사전 요구 사항
- **JDK**: Java 17 (CI는 Temurin 17 사용)
- **Android SDK**: `platforms;android-37.2`, `build-tools;37.0.0`, `ndk;27.0.12077973`, `cmake;3.22.1` (AGP `9.5.3`, Kotlin `2.5.0`, Gradle `9.9.3`, 버전은 `gradle/libs.versions.toml`에서 통합 관리)
- **Python 3**: `scripts/` 내 검증 및 릴리스 노트 생성 스크립트 실행에 사용
- **Node.js** *(선택; `scripts/copilot/` 사용 시 `22.12+`)*: `websize/js/app.js` 문법 검사 및 `scripts/copilot/`의 개인용 GitHub Copilot USB 브리지 테스트에 사용
- **호스트 네이티브 및 내보내기 검증 도구** *(Linux)*: Linux에서 `:core:transcribe:testDebugUnitTest`(`buildHostTestResampler`를 통한 호스트 SpeexDSP JNI 빌드)를 실행하려면 `clang`과 `clang++`가 필요합니다. 선택적으로 `scripts/verify_hifi.sh` 실행 시 `libusb`·`ffmpeg`, `scripts/verify_score_exports.py` 실행 시 Python 패키지 `mido`·`lxml`·`verovio`가 필요합니다

### `gradle.properties` 빌드 참고 사항
루트 [gradle.properties](gradle.properties)에는 Ubuntu ARM64 환경용 `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2`가 설정되어 있습니다. x86_64 Linux, macOS, Windows 환경에서 빌드할 때는 `gradle.properties`를 직접 고쳐 커밋하지 말고 명령행 옵션으로 로컬 `aapt2` 경로를 지정하세요:

```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
```

---

## 검증 및 테스트

Pull Request를 열기 전에 변경 범위에 맞는 검사를 실행하세요:

```bash
# 1. 6개 언어 strings.xml 일치성 및 내장 오디오 라이선스 목록·전문 검증
python3 -B scripts/verify_i18n.py
python3 -B scripts/verify_audio_licenses.py

# 2. JVM 단위 테스트 실행 (화성학 엔진 및 오디오 합성 테스트 포함)
./gradlew :core:theory:test testDebugUnitTest

# 3. 단위 테스트가 생성한 WAV 출력 검증 (core/audio/build/test-audio 경로)
python3 -B scripts/verify_audio.py

# 4. 전체 Android 모듈 Lint 실행 및 디버그 APK 빌드
./gradlew :app:lintDebug :core:audio:lintDebug :core:score:lintDebug :core:transcribe:lintDebug assembleDebug

# 5. 5종 디버그 APK의 내장 오디오 라이선스, 네이티브 ABI 및 16 KB ELF 정렬 검증
python3 -B scripts/verify_debug_apks.py --allow-existing-mlkit
```

실기기 또는 에뮬레이터 검증을 실행하는 경우(`adb` 연결 필요, 기본값 `FRETLOGIC_DEVICE=127.0.0.1:33445`):

```bash
./gradlew assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

선택형 Hi-Fi, 악보 내보내기 및 Profile 검증(`docs/verification/README.md` 및 `docs/verification/HiFi.md` 참고):

```bash
# 호스트 Hi-Fi 네이티브 및 FLAC/DSD/USB 검증 (Linux)
bash scripts/verify_hifi.sh

# MIDI 및 MusicXML 4.0 내보내기 검증
./gradlew :core:theory:test --tests '*EcosystemExportTest'
python3 -B scripts/verify_score_exports.py /path/to/musicxml-4.0-schema

# 성능 프로파일링용 Profile 빌드
./gradlew :app:assembleProfile
```

`websize/`를 수정한 경우:
- `node --check websize/js/app.js`로 JS 문법 오류가 없는지 확인하세요.
- `websize/js/app.js`와 `websize/index.html`에서 `en`, `zh-CN`, `zh-TW`, `ja`, `es`, `ko` 키가 모두 일치하는지 확인하세요.
- 새 CJK/한글 문자가 추가되면 `scripts/web_fonts_requirements.txt`를 설치한 뒤 `python3 -B scripts/subset_web_fonts.py`로 `websize/assets/fonts/` 서브셋 글꼴을 재생성하고 `python3 -B scripts/verify_web_fonts.py`로 글리프 누락 여부를 검증하며 `websize/assets/fonts/OFL.txt`를 유지하세요.
- 매니페스트 해시 복구가 아니라면 `websize/latest.json`을 수동 수정하지 마세요(릴리스 워크플로가 태그 빌드 시 자동 갱신합니다).

---

## GitHub Actions 및 릴리스 워크플로

FretLogic은 `.github/workflows/` 아래 세 개의 워크플로로 품질 검증, 릴리스 및 공식 웹사이트 배포를 자동화합니다:

### 1. Android quality ([quality.yml](.github/workflows/quality.yml))
- **트리거**: Pull Request, `main` 푸시, 수동 `workflow_dispatch`.
- **검증 항목**: `verify_i18n.py`, `node --check websize/js/app.js`, `verify_audio_licenses.py`, `verify_web_fonts.py`, `test_asset_checks.py`를 실행하고 5개 모듈 전체 JVM 단위 테스트, 4개 Android 모듈 `lintDebug`(이슈 0건 필수), Debug/계측 테스트 APK 빌드를 수행하며 Kotlin 컴파일러 경고가 발생하면 실패합니다. 이어서 합성 WAV 검증(`verify_audio.py`), 5종 디버그 APK의 내장 오디오 라이선스 및 16 KB ELF 정렬 검증(`verify_debug_apks.py --allow-existing-mlkit`), GuitarSet 회귀 지표 리포트를 확인합니다.

### 2. Android Release ([build-release.yml](.github/workflows/build-release.yml))
- **트리거**: `^([1-9][0-9]*)-([0-9]+\.[0-9]+\.[0-9]+)$` 형식의 태그 푸시(예: `2-1.0.1` → `versionCode=2`, `versionName=1.0.1`, 릴리스 제목 `v1.0.1`) 또는 `tag` 입력값을 지정한 수동 `workflow_dispatch`.
- **빌드 및 검증**: `ubuntu-latest`에서 Temurin JDK 17과 `platforms;android-37.2`, `build-tools;37.0.0`, `ndk;27.0.12077973`, `cmake;3.22.1`을 설치한 뒤 `./gradlew :app:assembleRelease` (`-Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"`, `-PreleaseVersionCode`, `-PreleaseVersionName`)를 실행합니다. 이어서 5종 APK(`arm64-v8a`, `universal`, `armeabi-v7a`, `x86_64`, `x86`)의 내장 오디오 라이선스(`verify_audio_licenses.py`), `.so` ABI 일치 여부, `apksigner` v2/v3 서명을 검증하고 `SHA256SUMS.txt` 및 `latest.json`을 생성합니다.
- **다국어 릴리스 노트**: `python3 -B scripts/generate_release_notes.py`를 실행해 직전 앱 버전 태그 이후 변경점을 집계합니다(비앱 태그 및 `chore(web): update release manifest` 제외). `docs/releases/<tag>.json`(또는 `docs/releases/v<version>.json`)이 있으면 6개 언어 노트(`en` 펼침 + `zh-Hans` / `zh-Hant` / `ja` / `es` / `ko` 접힘)를 생성하고 `latest.json`에 `releaseNotes`와 `releaseNotesI18n`을 기록하며, 없으면 영문 Conventional Commits 기준으로 자동 분류합니다(annotated tag 또는 `CHANGELOG.md` 하이라이트 지원). 관리자는 태그 생성 전 아래 명령으로 6개 언어 템플릿을 만들 수 있습니다:
  ```bash
  python3 -B scripts/generate_release_notes.py --tag <tag> --repo hujiayucc/FretLogic --dump-template docs/releases/<tag>.json --out-body /tmp/release-notes.md
  ```
- **배포 및 시크릿**: 5종 APK, `SHA256SUMS.txt`, `latest.json`을 GitHub Releases에 게시합니다. 서명에는 `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`(또는 `ANDROID_*` 별칭)가 필요합니다. `OSS_ACCESS_KEY_ID`, `OSS_ACCESS_KEY_SECRET`, `OSS_BUCKET`, `OSS_ENDPOINT`(선택적으로 `OSS_PREFIX`, `OSS_PUBLIC_BASE_URL`)가 설정되어 있으면 Aliyun OSS에도 자동 업로드하며, 마지막으로 `websize/latest.json`을 `main`에 동기화하고 `pages.yml`을 실행합니다.

### 3. Deploy Pages ([pages.yml](.github/workflows/pages.yml))
- **트리거**: `websize/**` 또는 `.github/workflows/pages.yml`을 수정한 `main` 푸시, 수동 `workflow_dispatch`, 또는 `build-release.yml`이 `websize/latest.json`을 갱신한 뒤 자동 실행.
- **동작**: `verify_web_fonts.py`를 실행한 뒤 `websize/`를 Pages 아티팩트로 업로드해 GitHub Pages에 바로 배포합니다.

---

## Pull Request 및 커밋 규칙

1. **브랜치 관리**: 저장소를 Fork한 뒤 `main`에서 작업 브랜치를 생성하세요.
2. **커밋 메시지**: 저장소 이력에 맞춰 Conventional Commits 형식을 따릅니다(릴리스 시 `scripts/generate_release_notes.py`가 자동으로 분류합니다):
   - `feat:`, `fix:`, `perf:`, `refactor:`, `docs:`, `test:`, `ci:`, `chore:` (선택적 스코프 예: `chore(web): ...`, 호환성 깨짐은 `!` 표기).
3. **변경 범위 집중**: 기능/수정 PR에 무관한 포맷팅이나 대규모 리팩터링을 섞지 마세요.
4. **검증 내용 명시**: PR 설명에 변경된 모듈과 실제로 실행·통과한 명령어를 적어 주세요.
5. **릴리스 안내**: 정식 릴리스는 관리자가 `<versionCode>-<versionName>`(예: `2-1.0.1`) 형식의 태그를 푸시하여 `.github/workflows/build-release.yml`로 배포합니다(상세 내용은 위「GitHub Actions 및 릴리스 워크플로」참조). 일반 PR에서는 버전 번호나 태그를 수정하지 않습니다.

---

## 라이선스 및 연락처

FretLogic에 기여하는 모든 코드는 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 조건에 따라 라이선스가 부여됩니다.

- 공식 사이트: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- 웹사이트 미러: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- 이슈 제보: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- 연락처: `hujiayucc@qq.com`
