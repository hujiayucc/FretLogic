<div align="center">
  <img src="docs/assets/fretlogic-preview.webp" width="100%" alt="FretLogic" />
  <h1>FretLogic</h1>
  <p>Taller de guitarra para Android 100 % sin conexión con <strong>transcripción local Audio-to-TAB</strong> (Basic Pitch ONNX en dispositivo + separación opcional de guitarra HTDemucs), digitaciones de acordes, armonía y círculo de quintas, transposición con capo, práctica de progresiones y edición interactiva de tablatura y notación numérica.</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="Sitio oficial" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5.0" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="Licencia GNU GPLv3" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <a href="README.zh_CN.md">简体中文</a> | <a href="README.zh_TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <strong>Español</strong> | <a href="README.ko.md">한국어</a>
  </p>

  <p>
    <strong><a href="https://github.com/hujiayucc/FretLogic/releases/latest">⬇ Descargar último APK (GitHub Releases)</a></strong> · <a href="https://fretlogic.hujiayucc.cn/">Espejo directo (Sitio oficial)</a><br />
    <sub>Instala <code>app-release-arm64-v8a.apk</code> (recomendado para dispositivos Android de 64 bits) o <code>app-release-universal.apk</code>.</sub>
  </p>
</div>

---

## Capturas de pantalla

<p>Capturas reales en dispositivo con el tema oscuro <strong>Luciérnagas</strong> (Fireflies / Liquid Glass), también disponibles en el <a href="https://fretlogic.hujiayucc.cn/">sitio oficial</a> / <a href="websize/">websize/</a>:</p>

<table>
  <tr>
    <td align="center"><img src="websize/assets/images/chords-dark.webp" width="190" alt="Explorador de acordes (Oscuro)" /><br /><sub>Explorador de acordes</sub></td>
    <td align="center"><img src="websize/assets/images/harmony-dark.webp" width="190" alt="Armonía y círculo de quintas (Oscuro)" /><br /><sub>Armonía y círculo de quintas</sub></td>
    <td align="center"><img src="websize/assets/images/tab-dark.webp" width="190" alt="TAB y notación numérica (Oscuro)" /><br /><sub>TAB y notación numérica</sub></td>
    <td align="center"><img src="docs/assets/audio-to-tab-demo.webp" width="190" alt="Demo de reproducción dual Audio-to-TAB (Oscuro)" /><br /><sub>Demo Audio-to-TAB dual</sub></td>
  </tr>
</table>

<p align="center">
  <sub>▶ Ver demo completo de 69 s con audio (pista original + guitarra sintetizada): <a href="https://fretlogic.hujiayucc.cn/#demo">Reproductor del sitio oficial</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-dark.mp4">MP4 Oscuro</a> · <a href="https://fretlogic.hujiayucc.cn/assets/videos/audio-to-tab-light.mp4">MP4 Claro</a></sub>
</p>

<details>
  <summary>Ver más capturas en modo oscuro y galería en modo claro</summary>
  <br />
  <p><strong>Más pantallas en modo oscuro</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/transpose-dark.webp" width="200" alt="Transposición y capo (Oscuro)" /><br /><sub>Transposición y capo</sub></td>
      <td align="center"><img src="websize/assets/images/progression-dark.webp" width="200" alt="Progresiones y tablatura (Oscuro)" /><br /><sub>Progresiones y tablatura</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-dark.webp" width="200" alt="Audio-to-TAB local con sincronización dual (Oscuro)" /><br /><sub>Audio-to-TAB local</sub></td>
    </tr>
  </table>
  <p><strong>Galería en modo claro</strong></p>
  <table>
    <tr>
      <td align="center"><img src="websize/assets/images/chords-light.webp" width="200" alt="Explorador de acordes (Claro)" /><br /><sub>Explorador de acordes</sub></td>
      <td align="center"><img src="websize/assets/images/harmony-light.webp" width="200" alt="Armonía y círculo de quintas (Claro)" /><br /><sub>Armonía y círculo de quintas</sub></td>
      <td align="center"><img src="websize/assets/images/transpose-light.webp" width="200" alt="Transposición y capo (Claro)" /><br /><sub>Transposición y capo</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/assets/images/progression-light.webp" width="200" alt="Progresiones y tablatura (Claro)" /><br /><sub>Progresiones y tablatura</sub></td>
      <td align="center"><img src="websize/assets/images/tab-light.webp" width="200" alt="TAB y notación numérica (Claro)" /><br /><sub>TAB y notación numérica</sub></td>
      <td align="center"><img src="websize/assets/images/transcribe-light.webp" width="200" alt="Audio-to-TAB local con sincronización dual (Claro)" /><br /><sub>Audio-to-TAB local</sub></td>
    </tr>
  </table>
</details>

---

## Funciones principales

### ¿Por qué FretLogic?
- **100 % sin conexión y cero telemetría**: Sin cuentas, anuncios, analíticas ni dependencia de la nube; tus partituras, grabaciones y modelos permanecen en tu dispositivo.
- **Audio-to-TAB y separación de guitarra en dispositivo**: Transcripción local Basic Pitch (ONNX) + aislamiento opcional de guitarra en 6 pistas HTDemucs con revisión sincronizada por forma de onda.
- **Motor ergonómico de acordes y armonía**: Digitaciones tocables en tiempo real con cualquier afinación o capo, círculo de quintas interactivo, análisis de modulación y conducción de voces.
- **Tablatura, notación numérica y hojas de acordes**: Alterna entre tablatura de 6 líneas, notación musical numérica (`1=C`), ritmo y cifrado; importa mediante OCR local ML Kit, ChordPro, JSON o IA BYOK opcional.
- **Síntesis de guitarra integrada, salida Hi-Fi y exportación multiformato**: Síntesis Karplus-Strong en tiempo real en 5 timbres de guitarra/bajo, salida PCM y punto flotante de hasta `768 kHz / 32 bits`, salida exclusiva USB DAC, reproducción local sin pérdida (`WAV` / `FLAC` / `DSD`) y exportación a `WAV` / `RF64`, `MP3`, `MIDI`, `MusicXML` y proyectos ZIP.

### 1. Explorador de acordes
- **Generación de digitaciones en tiempo real**: Clasifica digitaciones ergonómicas para afinación estándar, afinaciones alternativas y afinaciones personalizadas con soporte completo de capo (mantener forma o mantener altura real).
- **Múltiples vistas**: Diagrama interactivo deslizable por posiciones, mástil completo de 15 trastes con escalas superpuestas y vista de tablatura rítmica.
- **Identificador inverso de acordes**: Toca trastes en distintas cuerdas sobre el mástil para identificar el acorde y sus intervalos.
- **Acordes y escalas propios**: Crea cualidades de acorde y escalas personalizadas indicando intervalos obligatorios/opcionales y guarda acordes favoritos.

### 2. Armonía y círculo de quintas
- **Círculo de quintas interactivo**: Toca o arrastra para cambiar de tonalidad y modo (Mayor, Menor natural, Menor armónica, Dórico, Mixolidio) o mantén pulsado `F#/Gb` para alternar la escritura enarmónica.
- **Relaciones diatónicas y cromáticas**: Consulta tríadas y séptimas, funciones armónicas (`T` / `S` / `D`), dominantes secundarias, intercambio modal, sustituciones tritonales y notas comunes.
- **Análisis de modulación**: Elige una tonalidad destino para ver acordes pivote, puentes dominantes y rutas de modulación enarmónica.

### 3. Transposición y calculadora de capo
- **Comparación lado a lado**: Compara plantillas de progresión o fórmulas personalizadas en números romanos entre la tonalidad base y la tonalidad destino con diagramas compactos.
- **Sugerencias inteligentes de capo**: Ordena las posiciones de capo según cantidad de cuerdas al aire y reducción de cejillas, aplicando tonalidad, capo y progresión con un toque.

### 4. Progresiones y laboratorio TAB
- **Constructor de progresiones**: Edita compases usando cifrados o números romanos (p. ej., `ii7`, `V7`, `Imaj7`), elige presets integrados o guarda tus propias progresiones.
- **Optimización de conducción de voces**: Optimiza el desplazamiento entre trastes y la suavidad armónica con perfiles ergonómicos o estrictos e informes paso a paso.
- **Reproducción de práctica**: BPM ajustable, patrones rítmicos, bucle, metrónomo, cuenta previa y biblioteca de técnicas de interpretación.

### 5. Partituras interactivas, Audio-to-TAB sin conexión y editor multinotación
- **Transcripción Audio-to-TAB sin conexión**: Convierte archivos de audio locales o grabaciones por micrófono en borradores TAB editables 100 % en el dispositivo mediante Basic Pitch (ONNX) + remuestreo SpeexDSP, con separación opcional de guitarra en 6 pistas HTDemucs.
- **Revisión sincronizada en doble pista, práctica por secciones y recálculo instantáneo**: Escucha el audio original junto con la tablatura sintetizada con velocidad sin cambio de tono (`0.50x`–`1.00x`), bucle A-B, práctica en bucle con aceleración progresiva y mezcla; incluye revisión de compases de baja confianza y conservación/revinculación del audio fuente, ajustando BPM, desplazamiento del pulso 1, rejilla, afinación/capo y cambio de cuerda en vivo sin repetir la inferencia de IA.
- **Tablatura de 6 líneas, notación numérica y hojas de acordes**: Alterna entre tablatura de 6 líneas, **notación musical numérica** completa (encabezado `1=Tonalidad`, puntos de octava, líneas de duración, apoyaturas, tresillos, dinámicas y barras de repetición), modo ritmo y hojas de acordes; importa desde imágenes (OCR ML Kit), texto/ChordPro, JSON o IA BYOK opcional.
- **Referencias de acorde con capo (`X`), técnicas e instrumentos por compás**: Coloca múltiples marcas de acorde por compás con reproducción `X` adaptada al capo, toca cuerdas para editar trastes y flechas de rasgueo/arpegio, renderiza y edita técnicas de guitarra entre compases, asigna instrumentos por compás para reproducción multicapa, selecciona varios compases en lote y deshaz cambios.
- **Proyectos y exportación**: Guarda proyectos de partitura ZIP con autoguardado, manifiesto SHA-256 y clip de audio recortado opcional aprobado por el usuario; exporta audio estéreo `WAV` / `RF64` (hasta `768 kHz`, PCM de `16`/`24`/`32 bits` y flotante de `32 bits`; por defecto `48 kHz / 24 bits` en Automático), `MP3` (`48 kHz / 192 kbps`), `MIDI`, `MusicXML 4.0` (con comprobación de compatibilidad) o `JSON` estructurado.

<details>
  <summary>Formatos de audio compatibles, controles de recálculo en vivo y protocolos IA opcionales</summary>

- **Entrada de audio y separación de pistas**: Admite `WAV` / `MP3` / `M4A` / `FLAC` / `OGG` (con recorte de rango y límite de seguridad de 10 minutos) y grabación en vivo por micrófono; HTDemucs opcional admite preajuste oficial en un toque, importación local `.onnx` o URL HTTPS personalizada con verificación SHA-256.
- **Controles de doble pista, práctica y recálculo en vivo**: Reproducción Media3 ExoPlayer con velocidad sin alterar el tono (`0.50x` / `0.75x` / `1.00x`), bucle A-B, práctica en bucle con aumento progresivo de tempo, revisión de compases de baja confianza y balance audio/TAB; recálculo en `< 100 ms` de BPM (automático / `0.5x` / `2x` / Tap Tempo), pulso 1 (arrastre en onda + `±10 ms`), rejilla (`1/16`, `1/8`, `1/8T`), compás, afinación/capo, sensibilidad de ataque, detección de acordes por compás y cambio de cuerda a la misma altura con un toque.
- **Protocolos opcionales de IA BYOK y reanudación**: Admite puntos de control IA reanudables, vista previa en vivo en Markdown, OpenAI Chat, OpenAI Responses, Anthropic Claude, Google Gemini, presets y planes personales integrados (Poe, NanoGPT, Mistral, MiniMax, Ollama Cloud, Hugging Face, OpenRouter, ChatGPT OAuth), puente USB local opcional de GitHub Copilot ([scripts/copilot/README.md](scripts/copilot/README.md)) y proxies compatibles personalizados.

</details>

### Audio, temas y biblioteca
- **Motor de guitarra sintetizado, USB DAC Hi-Fi y audio inalámbrico**: Acústica de acero, clásica de nailon, eléctrica limpia, eléctrica con distorsión y bajo fingerstyle con calidad configurable (Automático y `22.05 kHz`–`768 kHz`, PCM entero de `16`/`24`/`32 bits` y flotante de `32 bits`), salida exclusiva USB DAC (UAC1/UAC2), reproducción local sin pérdida (`WAV` / `FLAC` estéreo y `DSF` / `DFF` sin comprimir experimentales mediante Native DSD o DoP), preajustes de audio inalámbrico con ruta de salida en vivo y controles Android **`MediaSession`** con notificaciones multimedia del sistema / Music Island y **reproducción en segundo plano** opcional (servicio en primer plano `mediaPlayback`, desactivado por defecto).
- **Temas y navegación**: Luciérnagas (Liquid Glass), Estudio clásico, Neón ciber, Industrial mono y Material You; modos claro/oscuro/sistema; barra fija, flotante o compacta; modo zurdo para mástil y diagramas.
- **Biblioteca propia y copias de seguridad**: Renombra o elimina afinaciones, tipos de acorde, escalas y progresiones personalizadas; exporta/importa/comparte respaldos JSON vía SAF o portapapeles.

---

## Estructura del proyecto

```text
FretLogic/
├── app/            # Interfaz Android (Jetpack Compose + Material 3), navegación, ajustes, persistencia
├── core/
│   ├── theory/     # Motor de teoría musical en Kotlin puro (acordes, digitaciones, armonía, conducción de voces, códec TAB/notación numérica y exportación MIDI / MusicXML 4.0)
│   ├── audio/      # Motor de síntesis de guitarra, reproducción multicapa por compás, renderizador PCM Hi-Fi, exportadores WAV/RF64 y MP3, motor nativo NDK/CMake (libusb + libFLAC) para USB DAC exclusivo y reproducción sin pérdida
│   ├── score/      # Cliente IA multiprotocolo opcional (OpenAI Chat/Responses, Anthropic Claude, Google Gemini, planes de proveedores, ChatGPT OAuth, relays), puntos de control reanudables y almacén cifrado
│   └── transcribe/ # Pipeline Audio-to-TAB sin conexión (decodificación MediaCodec/Mic, remuestreador JNI SpeexDSP, Basic Pitch ONNX, HTDemucs opcional, cuantización rítmica, mapeo TAB Viterbi y revisión de confianza)
├── docs/
│   ├── releases/   # Notas de versión opcionales en 6 idiomas (JSON)
│   └── verification/ # Guías de verificación para Hi-Fi USB DAC, exportación de partituras y perfilado
├── scripts/        # Scripts de verificación y modelos (paridad i18n, pruebas de audio, Hi-Fi, exportación de partituras, ELF de APKs, perfilado, exportación ONNX Basic Pitch / HTDemucs, alineación Golden y puente USB Copilot)
└── websize/        # Sitio web estático (en / zh-CN / zh-TW / ja / es / ko, modo claro/oscuro, demo Web Audio, capturas)
```

---

## Stack técnico y requisitos

- **Android**: Min SDK 26 (Android 8.0+), Target/Compile SDK 37
- **Lenguaje**: Kotlin `2.5.0` (JVM Target 17)
- **UI**: Jetpack Compose (BOM `2026.12.00`), Material 3
- **Persistencia**: AndroidX Preferences DataStore `1.3.0`, `kotlinx-serialization-json` `1.13.0`
- **OCR en dispositivo**: Google ML Kit Latin Text Recognition `16.0.1`
- **Audio-to-TAB en dispositivo**: ONNX Runtime Mobile `1.32.0` (alineado a páginas de 16 KB), Spotify Basic Pitch (`Apache-2.0`), SpeexDSP (`BSD-3-Clause`), AndroidX WorkManager `2.12.0`, Media3 ExoPlayer `1.11.1` (separación opcional bajo demanda HTDemucs `MIT`)
- **Audio Hi-Fi y exportación**: `libusb 1.0.30` (`LGPL-2.1+`, enlazado dinámicamente como `libfretlogic_usb.so`), `libFLAC 1.5.0` (`BSD-3-Clause`), `jump3r 1.0.5` (`LGPL-2.1+`, codificador MP3)
- **Compilación nativa**: Android NDK `27.0.12077973`, CMake `3.22.1` (remuestreador JNI de `:core:transcribe` y motor nativo USB/Hi-Fi de `:core:audio`, todos alineados a páginas de 16 KB)
- **Sistema de compilación**: Gradle `9.9.3` / Android Gradle Plugin `9.5.3`

---

## Compilación y pruebas

```bash
# Ejecutar todas las pruebas unitarias JVM
./gradlew :core:theory:test testDebugUnitTest

# Ejecutar Android Lint
./gradlew :app:lintDebug

# Compilar APKs de depuración (por ABI + universal)
./gradlew assembleDebug

# Compilar APK de pruebas de instrumentación
./gradlew assembleDebugAndroidTest
```

Para compilaciones Release firmadas, configura `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD` (o `ANDROID_KEYSTORE_PATH` y las variables `ANDROID_*` correspondientes) y ejecuta:

```bash
./gradlew assembleRelease
```

### Modelo opcional de separación de guitarra (`htdemucs_6s`)

Para aislar la guitarra antes de la transcripción Audio-to-TAB, puedes descargar directamente en la app el modelo oficial INT8 precompilado (`htdemucs_6s_qint8.onnx`, `190.8 MB`, licencia MIT, vía `GitHub Release` o `Espejo Aliyun OSS`), importar un `.onnx` local o pegar cualquier URL HTTPS compatible.

<details>
  <summary>Exportación propia, espejos de descarga, SHA-256 y contrato ONNX personalizado</summary>

- **Modelo precompilado**: `htdemucs_6s_qint8.onnx` (`190.8 MB`, licencia MIT, exportado de Meta `facebookresearch/demucs` `htdemucs_6s` con STFT/iSTFT real para Android ONNX Runtime Mobile)
- **GitHub Release**: `https://github.com/hujiayucc/FretLogic/releases/download/models-htdemucs-v1/htdemucs_6s_qint8.onnx`
- **Espejo Aliyun OSS**: `https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/htdemucs_6s_qint8.onnx`
- **SHA-256**: `7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c`
- **Exportación propia / contrato `.onnx`**: Ejecuta `python3 scripts/export_htdemucs_onnx.py`. Los modelos personalizados deben aceptar una única entrada `float32` `[1, 2, 343980]` (44.1 kHz estéreo, sin operadores `complex64`) y devolver `[1, 2, 343980]` (solo guitarra) o `[1, 6, 2, 343980]` (6 pistas, guitarra en el índice `4`).

</details>

---

## Privacidad y diseño sin conexión

FretLogic está diseñado para funcionar completamente sin conexión, **sin cuentas, sin anuncios, sin analíticas y sin sincronización en la nube**. Todas las preferencias, favoritos, archivos de proyecto de partitura, audio local sin pérdida, transcripciones de audio, grabaciones de micrófono y datos musicales permanecen en tu dispositivo. Solo se realizan peticiones de red cuando activas expresamente la transcripción/reparación opcional con IA en la nube, las comprobaciones manuales de actualización (`Sitio oficial` o `GitHub`) o la descarga opcional del modelo de separación de pistas (preajuste oficial o URL HTTPS proporcionada por ti).

---

## Contribuir

Se agradecen todo tipo de aportaciones: reportes de errores, sugerencias de mejora, traducciones, documentación y Pull Requests. Antes de enviar cambios, revisa [CONTRIBUTING.es.md](CONTRIBUTING.es.md) para conocer los límites de módulos, comandos de verificación local y pautas de commit/PR.

---

## Licencia y contacto

Copyright (C) 2026 HUJIAYUCC

Publicado bajo la licencia [GNU General Public License v3.0 (GPL-3.0)](LICENSE).

Los componentes integrados de transcripción sin conexión y audio Hi-Fi (Spotify Basic Pitch `Apache-2.0`, ONNX Runtime `MIT`, SpeexDSP `BSD-3-Clause`, AndroidX WorkManager y Media3 `Apache-2.0`, `libusb 1.0.30` `LGPL-2.1+` enlazado dinámicamente como `libfretlogic_usb.so`, `libFLAC 1.5.0` `BSD-3-Clause` y `jump3r 1.0.5` `LGPL-2.1+`) son compatibles con GPL-3.0; los textos completos de todas las licencias están empaquetados en el APK (`assets/audio_licenses.json`, `assets/licenses/` y `assets/models/BASIC_PITCH_LICENSE.txt`) y pueden consultarse sin conexión dentro de la app en **Lista de SDK y componentes de terceros** → **Ver licencias de código abierto**.

- Sitio oficial: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/) ([websize/](websize/))
- Espejo de sitio web: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- Repositorio: [https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- Lanzamientos: [https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases) (espejo OSS directo disponible en el sitio oficial)
- Incidencias: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- Contacto: `hujiayucc@qq.com`
