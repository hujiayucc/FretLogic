<div align="center">
  <h1>Contribuir a FretLogic</h1>
  <p>Gracias por tu interés en contribuir al desarrollo de FretLogic.</p>
  <p>
    <a href="CONTRIBUTING.md">English</a> | <a href="CONTRIBUTING.zh_CN.md">简体中文</a> | <a href="CONTRIBUTING.zh_TW.md">繁體中文</a> | <a href="CONTRIBUTING.ja.md">日本語</a> | <strong>Español</strong> | <a href="CONTRIBUTING.ko.md">한국어</a>
  </p>
</div>

---

## Formas de contribuir

- **Reportar errores**: Abre un issue en [GitHub Issues](https://github.com/hujiayucc/FretLogic/issues) indicando modelo de dispositivo, versión de Android, versión/tag de la app, pasos para reproducir y resultado esperado frente al real. Si el problema afecta a la transcripción o reparación opcional con IA, indica solo el protocolo o proveedor **sin pegar claves API ni endpoints privados**.
- **Proponer mejoras**: Comparte ideas sobre digitaciones, análisis armónico, afinaciones, técnicas de audio, edición TAB o accesibilidad.
- **Enviar Pull Requests**: Corrige errores, añade pruebas unitarias de teoría musical o audio, mejora la UI en Compose, mantiene traducciones o perfecciona el sitio web estático (`websize/`).

---

## Arquitectura del proyecto y principios

Antes de escribir código, respeta los límites de cada módulo y las reglas básicas del proyecto:

```text
FretLogic/
├── app/            # Interfaz Android (Jetpack Compose + Material 3), navegación, ajustes, persistencia DataStore
├── core/
│   ├── theory/     # Motor de teoría musical en Kotlin/JVM puro y exportación MIDI / MusicXML 4.0 (sin dependencias del framework Android)
│   ├── audio/      # Síntesis de guitarra en tiempo real, exportación Hi-Fi PCM/WAV/RF64 y MP3, motor C++ NDK/CMake (libusb + libFLAC) para USB DAC exclusivo
│   ├── score/      # Códecs de partitura (TAB/ChordPro/JSON) y cliente IA opcional configurable
│   └── transcribe/ # Canalización sin conexión de audio a tablatura (Basic Pitch ONNX, DSP C++ con NDK/CMake, HTDemucs opcional)
├── docs/
│   ├── releases/   # Archivos JSON opcionales de notas de versión en 6 idiomas para Android Release CI
│   └── verification/ # Guías de verificación para Hi-Fi USB DAC, exportación de partituras y compilación Profile
├── scripts/        # Automatización y verificaciones (verify_i18n.py, verify_audio.py, verify_hifi.sh, verify_score_exports.py, verify_device.sh, profile_release.sh, generate_release_notes.py)
└── websize/        # Sitio web estático (en / zh-CN / zh-TW / ja / es / ko, fuentes WOFF2, latest.json)
```

### Reglas clave
1. **Offline-first y cero rastreo**: FretLogic no incluye cuentas, anuncios, analíticas ni telemetría en segundo plano. Las peticiones de red externas solo se permiten cuando el usuario las inicia explícitamente (p. ej., solicitudes IA en `:core:score`, descarga opcional de modelos preestablecidos de separación en `:core:transcribe` o comprobación manual de actualizaciones en el nodo elegido).
2. **Núcleo `:core:theory` puro**: `:core:theory` usa `org.jetbrains.kotlin.jvm`. No introduzcas dependencias de Android SDK en este módulo.
3. **Sincronización de 6 idiomas**: Cualquier recurso de texto para el usuario debe actualizarse de forma sincronizada en los seis archivos tanto en `app/src/main/res/` como en `core/score/src/main/res/` (verificado por `python3 -B scripts/verify_i18n.py`):
   - `values/strings.xml` (English)
   - `values-b+zh+Hans/strings.xml` (简体中文)
   - `values-b+zh+Hant/strings.xml` (繁體中文)
   - `values-ja/strings.xml` (日本語)
   - `values-es/strings.xml` (Español)
   - `values-ko/strings.xml` (한국어)
4. **Sin secretos ni rutas locales en commits**: Nunca confirmes almacenes de claves (`*.jks`, `*.keystore`), `local.properties`, `keystore.properties`, `.env` ni tokens API.

---

## Configuración del entorno local

### Requisitos previos
- **JDK**: Java 17 (Temurin 17 en CI)
- **Android SDK**: `platforms;android-37.2`, `build-tools;37.0.0`, `ndk;27.0.12077973` y `cmake;3.22.1` (AGP `9.5.3`, Kotlin `2.5.0`, Gradle `9.9.3`; versiones centralizadas en `gradle/libs.versions.toml`)
- **Python 3**: Requerido para los scripts de verificación y generación de notas de versión en `scripts/`
- **Node.js** *(opcional)*: Útil para validar sintaxis de `websize/js/app.js` al editar la web
- **Herramientas nativas y de validación de exportación en host** *(opcional, Linux)*: `clang++`, `libusb` y `ffmpeg` para `scripts/verify_hifi.sh`; paquetes Python `mido`, `lxml` y `verovio` para `scripts/verify_score_exports.py`

### Nota sobre compilación (`gradle.properties`)
[gradle.properties](gradle.properties) define `android.aapt2FromMavenOverride=/opt/arm64-build-tools/build-tools/aapt2` para hosts Linux ARM64. En x86_64 Linux, macOS o Windows, pasa la ruta local de `aapt2` por línea de comandos sin modificar el archivo en el repositorio:

```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"
```

---

## Verificación y pruebas

Ejecuta las comprobaciones correspondientes antes de abrir un Pull Request:

```bash
# 1. Verificar claves y marcadores de formato en en / zh-Hans / zh-Hant / ja / es / ko
python3 -B scripts/verify_i18n.py

# 2. Ejecutar pruebas unitarias JVM (incluye teoría y síntesis de audio)
./gradlew :core:theory:test testDebugUnitTest

# 3. Verificar los archivos WAV generados por pruebas (en core/audio/build/test-audio)
python3 -B scripts/verify_audio.py

# 4. Ejecutar Android Lint y compilar APKs Debug
./gradlew :app:lintDebug assembleDebug
```

Verificación opcional en dispositivo o emulador (requiere `adb`; por defecto `FRETLOGIC_DEVICE=127.0.0.1:33445`):

```bash
./gradlew assembleDebugAndroidTest
FRETLOGIC_DEVICE=<host:port> scripts/verify_device.sh
```

Verificaciones opcionales de Hi-Fi, exportación de partituras y perfilado (consulta `docs/verification/README.md` y `docs/verification/HiFi.md`):

```bash
# Verificación nativa Hi-Fi y FLAC/DSD/USB en host (Linux)
bash scripts/verify_hifi.sh

# Verificación de exportación MIDI y MusicXML 4.0
./gradlew :core:theory:test --tests '*EcosystemExportTest'
python3 -B scripts/verify_score_exports.py /path/to/musicxml-4.0-schema

# Compilación Profile para medición de rendimiento
./gradlew :app:assembleProfile
```

Si modificas `websize/`:
- Valida la sintaxis con `node --check websize/js/app.js`.
- Mantén todas las claves sincronizadas entre `en`, `zh-CN`, `zh-TW`, `ja`, `es` y `ko` en `websize/js/app.js` y `websize/index.html`.
- Actualiza los subconjuntos de fuentes en `websize/fonts/` si agregas nuevos caracteres CJK y conserva `websize/fonts/OFL.txt`.
- No edites manualmente los hashes en `websize/latest.json` salvo corrección explícita; el flujo de publicación por tags los actualiza automáticamente.

---

## GitHub Actions y flujo de publicación

FretLogic automatiza las publicaciones y el despliegue web mediante dos flujos en `.github/workflows/`:

### 1. Android Release ([build-release.yml](.github/workflows/build-release.yml))
- **Disparadores**: Empujar un tag con formato `^([1-9][0-9]*)-([0-9]+\.[0-9]+\.[0-9]+)$` (p. ej., `2-1.0.1` → `versionCode=2`, `versionName=1.0.1`, título `v1.0.1`) o ejecutar `workflow_dispatch` indicando el parámetro `tag`.
- **Compilación y verificación**: Se ejecuta en `ubuntu-latest` con Temurin JDK 17, instala `platforms;android-37.2`, `build-tools;37.0.0`, `ndk;27.0.12077973` y `cmake;3.22.1`, y compila con `./gradlew :app:assembleRelease` (`-Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/37.0.0/aapt2"`, `-PreleaseVersionCode`, `-PreleaseVersionName`). Después valida los 5 APKs (`arm64-v8a`, `universal`, `armeabi-v7a`, `x86_64`, `x86`) comprobando sus ABIs `.so` exactos y las firmas APK v2/v3 con `apksigner`, generando `SHA256SUMS.txt` y `latest.json`.
- **Notas de versión multilingües**: Ejecuta `python3 -B scripts/generate_release_notes.py` comparando desde el tag anterior de la app (ignorando tags no propios de la app y `chore(web): update release manifest`). Si existe `docs/releases/<tag>.json` (o `docs/releases/v<version>.json`), genera notas en 6 idiomas (`en` expandido y `zh-Hans` / `zh-Hant` / `ja` / `es` / `ko` plegados) e inyecta `releaseNotes` y `releaseNotesI18n` en `latest.json`; en caso contrario agrupa automáticamente los commits Conventional Commits en inglés (y soporta destacados desde tag anotado o `CHANGELOG.md`). Los mantenedores pueden generar una plantilla previa al tag con:
  ```bash
  python3 -B scripts/generate_release_notes.py --tag <tag> --repo hujiayucc/FretLogic --dump-template docs/releases/<tag>.json --out-body /tmp/release-notes.md
  ```
- **Publicación y secretos**: Publica los 5 APKs, `SHA256SUMS.txt` y `latest.json` en GitHub Releases. La firma requiere `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD` (o sus alias `ANDROID_*`). Si están configurados `OSS_ACCESS_KEY_ID`, `OSS_ACCESS_KEY_SECRET`, `OSS_BUCKET` y `OSS_ENDPOINT` (con `OSS_PREFIX` y `OSS_PUBLIC_BASE_URL` opcionales), también sube los artefactos y `latest.json` a Aliyun OSS. Por último sincroniza `websize/latest.json` en `main` y lanza `pages.yml`.

### 2. Deploy Pages ([pages.yml](.github/workflows/pages.yml))
- **Disparadores**: Pushes a `main` que modifiquen `websize/**` o `.github/workflows/pages.yml`, ejecución manual `workflow_dispatch` o lanzamiento automático desde `build-release.yml` tras actualizar `websize/latest.json`.
- **Acción**: Empaqueta `websize/` y lo despliega directamente en GitHub Pages.

---

## Pautas de Pull Request y commits

1. **Fork y rama**: Crea una rama enfocada desde `main` en tu fork.
2. **Mensajes de commit**: Sigue Conventional Commits acorde al historial (`scripts/generate_release_notes.py` los analiza automáticamente en cada publicación):
   - `feat:`, `fix:`, `perf:`, `refactor:`, `docs:`, `test:`, `ci:`, `chore:` (con ámbito opcional como `chore(web): ...` y `!` para cambios incompatibles).
3. **Cambios acotados**: Evita mezclar reformateos o cambios ajenos en PRs funcionales.
4. **Detalla la verificación**: Indica los módulos modificados y los comandos ejecutados realmente.
5. **Publicaciones**: Los tags de versión siguen el formato `<versionCode>-<versionName>` (p. ej. `2-1.0.1`) y activan `.github/workflows/build-release.yml` (ver [GitHub Actions y flujo de publicación](#github-actions-y-flujo-de-publicación)); los PR habituales no deben cambiar la versión ni crear tags.

---

## Licencia y contacto

Al contribuir a FretLogic, aceptas que tus aportaciones se publiquen bajo la licencia **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**.

- Sitio oficial: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- Espejo de sitio web: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- Incidencias: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- Contacto: `hujiayucc@qq.com`
