<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="128" height="128" alt="FretLogic" />
  <h1>FretLogic</h1>
  <p>Taller de guitarra para Android diseñado para funcionar sin conexión: digitaciones de acordes, análisis armónico, transposición, práctica de progresiones y edición interactiva de tablatura.</p>

  <p>
    <a href="https://fretlogic.hujiayucc.cn/"><img src="https://img.shields.io/badge/Website-Live-76659F?logo=googlechrome&logoColor=white" alt="Sitio oficial" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/releases"><img src="https://img.shields.io/github/v/release/hujiayucc/FretLogic?label=Release&color=16A34A" alt="GitHub Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="Licencia GNU GPLv3" /></a>
    <a href="https://github.com/hujiayucc/FretLogic/stargazers"><img src="https://img.shields.io/github/stars/hujiayucc/FretLogic?style=flat" alt="GitHub Stars" /></a>
  </p>

  <p>
    <a href="README.md">English</a> | <a href="README.zh_CN.md">简体中文</a> | <a href="README.zh_TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <strong>Español</strong> | <a href="README.ko.md">한국어</a>
  </p>
</div>

---

## Capturas de pantalla

<p>Capturas reales en dispositivo con el tema <strong>Luciérnagas (Fireflies)</strong> en modos claro y oscuro (también disponibles en el <a href="websize/">sitio oficial</a>):</p>

<table>
  <tr>
    <td align="center"><img src="websize/images/chords-light.webp" width="220" alt="Explorador de acordes (Claro)" /><br /><sub>Explorador de acordes</sub></td>
    <td align="center"><img src="websize/images/harmony-light.webp" width="220" alt="Armonía y círculo de quintas (Claro)" /><br /><sub>Armonía y círculo de quintas</sub></td>
    <td align="center"><img src="websize/images/transpose-light.webp" width="220" alt="Transposición y capo (Claro)" /><br /><sub>Transposición y capo</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="websize/images/progression-light.webp" width="220" alt="Progresiones y tablatura (Claro)" /><br /><sub>Progresiones y tablatura</sub></td>
    <td align="center"><img src="websize/images/tab-light.webp" width="220" alt="Editor interactivo TAB (Claro)" /><br /><sub>Editor interactivo TAB</sub></td>
    <td align="center"><img src="websize/images/settings-light.webp" width="220" alt="Apariencia y ajustes (Claro)" /><br /><sub>Apariencia y ajustes</sub></td>
  </tr>
</table>

<details>
  <summary>Ver capturas en modo oscuro</summary>
  <br />
  <table>
    <tr>
      <td align="center"><img src="websize/images/chords-dark.webp" width="220" alt="Explorador de acordes (Oscuro)" /><br /><sub>Explorador de acordes</sub></td>
      <td align="center"><img src="websize/images/harmony-dark.webp" width="220" alt="Armonía y círculo de quintas (Oscuro)" /><br /><sub>Armonía y círculo de quintas</sub></td>
      <td align="center"><img src="websize/images/transpose-dark.webp" width="220" alt="Transposición y capo (Oscuro)" /><br /><sub>Transposición y capo</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="websize/images/progression-dark.webp" width="220" alt="Progresiones y tablatura (Oscuro)" /><br /><sub>Progresiones y tablatura</sub></td>
      <td align="center"><img src="websize/images/tab-dark.webp" width="220" alt="Editor interactivo TAB (Oscuro)" /><br /><sub>Editor interactivo TAB</sub></td>
      <td align="center"><img src="websize/images/settings-dark.webp" width="220" alt="Apariencia y ajustes (Oscuro)" /><br /><sub>Apariencia y ajustes</sub></td>
    </tr>
  </table>
</details>

---

## Funciones principales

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

### 5. Partituras interactivas, Audio-to-TAB sin conexión y editor TAB
- **Transcripción Audio-to-TAB sin conexión**: Genera borradores TAB editables 100 % en el dispositivo desde archivos de audio locales (`WAV` / `MP3` / `M4A` / `FLAC` / `OGG`, con recorte de rango y límite de seguridad de 10 minutos) o grabación en vivo por micrófono mediante Basic Pitch (ONNX) + remuestreo antialiasing SpeexDSP, además de separación opcional bajo demanda de guitarra en 6 pistas con HTDemucs (importación local `.onnx`, preajuste oficial de un toque o descarga desde una URL HTTPS personalizada con verificación SHA-256).
- **Revisión sincronizada en doble pista y recálculo en vivo**: Reproduce el audio original junto con la tablatura sintetizada vía Media3 ExoPlayer con cambio de velocidad sin alterar el tono (`0.50x` / `0.75x` / `1.00x`), bucle A-B y balance de mezcla audio/TAB; ajusta BPM (automático / `0.5x` / `2x` / Tap Tempo), desplazamiento del pulso 1 (arrastre en forma de onda + ±10 ms), rejilla (`1/16`, `1/8`, `1/8T`), compás, afinación/capo, sensibilidad de ataque, detección de acordes por compás y cambio de cuerda a la misma altura con un toque sin volver a ejecutar la inferencia de IA.
- **Modos de tablatura de 6 líneas y hoja de acordes**: Crea o importa partituras desde imágenes (OCR local ML Kit), texto/ChordPro, JSON o mediante transcripción/reparación opcional con IA configurada por el usuario (OpenAI Chat, OpenAI Responses, Anthropic Claude, Google Gemini, presets integrados y proxies compatibles).
- **Referencias de acorde adaptadas al capo (`X`)**: Coloca una o varias marcas de acorde por compás e introduce notas `X` que suenan según la digitación relativa al capo.
- **Edición ágil y multiselección**: Toca las cuerdas para introducir trastes/`X`, edita técnicas con flechas sincronizadas de rasgueo/arpegio, selecciona varios compases para copiar/cortar/pegar/vaciar/eliminar y deshaz cambios.
- **Exportación**: Genera audio WAV estéreo de 16 bits o documentos estructurados en JSON.

### Audio, temas y biblioteca
- **Motor de guitarra sintetizado en dispositivo**: Acústica de acero, clásica de nailon, eléctrica limpia, eléctrica con distorsión y bajo fingerstyle con calidad configurable (`22.05 kHz` / `44.1 kHz` / `96 kHz` / Automático).
- **Temas y navegación**: Liquid Glass (Luciérnagas), Estudio clásico, Neón ciber, Industrial mono y Material You; modos claro/oscuro/sistema; barra fija, flotante o compacta; modo zurdo para mástil y diagramas.
- **Biblioteca propia y copias de seguridad**: Renombra o elimina afinaciones, tipos de acorde, escalas y progresiones personalizadas; exporta/importa/comparte respaldos JSON vía SAF o portapapeles.

---

## Estructura del proyecto

```text
FretLogic/
├── app/            # Interfaz Android (Jetpack Compose + Material 3), navegación, ajustes, persistencia
├── core/
│   ├── theory/     # Motor de teoría musical en Kotlin puro (acordes, digitaciones, armonía, conducción de voces, códec TAB)
│   ├── audio/      # Motor de síntesis física/digital de guitarra, renderizador PCM y exportador WAV
│   ├── score/      # Cliente IA multiprotocolo opcional (OpenAI Chat/Responses, Anthropic Claude, Google Gemini, relays) y almacén cifrado
│   └── transcribe/ # Pipeline Audio-to-TAB sin conexión (decodificación MediaCodec/Mic, remuestreador JNI SpeexDSP, Basic Pitch ONNX, HTDemucs opcional, cuantización rítmica y mapeo TAB Viterbi)
├── scripts/        # Scripts de verificación y modelos (paridad i18n, pruebas de audio, exportación ONNX Basic Pitch / HTDemucs y alineación Golden)
└── websize/        # Sitio web estático (en / zh-CN / zh-TW / ja / es / ko, modo claro/oscuro, demo Web Audio, capturas)
```

---

## Stack técnico y requisitos

- **Android**: Min SDK 26 (Android 8.0+), Target/Compile SDK 37
- **Lenguaje**: Kotlin `2.0.21` (JVM Target 17)
- **UI**: Jetpack Compose (BOM `2024.10.01`), Material 3
- **Persistencia**: AndroidX Preferences DataStore `1.1.1`, `kotlinx-serialization-json` `1.7.3`
- **OCR en dispositivo**: Google ML Kit Latin Text Recognition `16.0.1`
- **Audio-to-TAB en dispositivo**: ONNX Runtime Mobile `1.22.0` (alineado a páginas de 16 KB), Spotify Basic Pitch (`Apache-2.0`), SpeexDSP (`BSD-3-Clause`), AndroidX WorkManager `2.10.0`, Media3 ExoPlayer `1.5.1` (separación opcional bajo demanda HTDemucs `MIT`)
- **Compilación nativa**: Android NDK `27.0.12077973`, CMake `3.22.1` (para el remuestreador JNI de `:core:transcribe`)
- **Sistema de compilación**: Gradle `8.13` / Android Gradle Plugin `8.13.2`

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

Para aislar la guitarra antes de la transcripción Audio-to-TAB, puedes elegir el preajuste oficial INT8 ONNX directamente en la app (`GitHub Release` / `Espejo OSS`), importar un `.onnx` local o pegar cualquier URL HTTPS compatible:

- **Modelo precompilado**: `htdemucs_6s_qint8.onnx` (`190.8 MB`, licencia MIT, exportado de Meta `facebookresearch/demucs` `htdemucs_6s` con STFT/iSTFT real para Android ONNX Runtime Mobile)
- **GitHub Release**: `https://github.com/hujiayucc/FretLogic/releases/download/models-htdemucs-v1/htdemucs_6s_qint8.onnx`
- **Espejo Aliyun OSS**: `https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/htdemucs_6s_qint8.onnx`
- **SHA-256**: `7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c`
- **Exportación propia / contrato `.onnx`**: Ejecuta `python3 scripts/export_htdemucs_onnx.py`. Los modelos personalizados deben aceptar una única entrada `float32` `[1, 2, 343980]` (44.1 kHz estéreo, sin operadores `complex64`) y devolver `[1, 2, 343980]` (solo guitarra) o `[1, 6, 2, 343980]` (6 pistas, guitarra en el índice `4`).

---

## Privacidad y diseño sin conexión

FretLogic está diseñado para funcionar completamente sin conexión, **sin cuentas, sin anuncios, sin analíticas y sin sincronización en la nube**. Todas las preferencias, favoritos, transcripciones de audio, grabaciones de micrófono y datos musicales permanecen en tu dispositivo. Solo se realizan peticiones de red cuando activas expresamente la transcripción/reparación opcional con IA en la nube, las comprobaciones manuales de actualización (`Sitio oficial` o `GitHub`) o la descarga opcional del modelo de separación de pistas (preajuste oficial o URL HTTPS proporcionada por ti).

---

## Contribuir

Se agradecen todo tipo de aportaciones: reportes de errores, sugerencias de mejora, traducciones, documentación y Pull Requests. Antes de enviar cambios, revisa [CONTRIBUTING.es.md](CONTRIBUTING.es.md) para conocer los límites de módulos, comandos de verificación local y pautas de commit/PR.

---

## Licencia y contacto

Copyright (C) 2026 HUJIAYUCC

Publicado bajo la licencia [GNU General Public License v3.0 (GPL-3.0)](LICENSE).

Los componentes integrados de transcripción sin conexión (Spotify Basic Pitch `Apache-2.0`, ONNX Runtime `MIT`, SpeexDSP `BSD-3-Clause`, AndroidX WorkManager y Media3 `Apache-2.0`) son compatibles con GPL-3.0; los textos completos de las licencias están empaquetados en el APK y pueden consultarse dentro de la app en **Lista de SDK y componentes de terceros** → **Ver licencias de código abierto**.

- Sitio oficial: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/) ([websize/](websize/))
- Espejo de sitio web: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- Repositorio: [https://github.com/hujiayucc/FretLogic](https://github.com/hujiayucc/FretLogic)
- Lanzamientos: [https://github.com/hujiayucc/FretLogic/releases](https://github.com/hujiayucc/FretLogic/releases) (espejo OSS directo disponible en el sitio oficial)
- Incidencias: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- Contacto: `hujiayucc@qq.com`
