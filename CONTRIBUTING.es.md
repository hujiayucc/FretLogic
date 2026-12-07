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
│   ├── theory/     # Motor de teoría musical en Kotlin/JVM puro (sin dependencias del framework Android)
│   ├── audio/      # Síntesis de guitarra en tiempo real y exportación PCM/WAV sin conexión
│   └── score/      # Códecs de partitura (TAB/ChordPro/JSON) y cliente IA opcional configurable
├── scripts/        # Verificaciones automáticas (verify_i18n.py, verify_audio.py, verify_device.sh)
└── websize/        # Sitio web estático (en / zh-CN / zh-TW / ja / es / ko, fuentes WOFF2, latest.json)
```

### Reglas clave
1. **Offline-first y cero rastreo**: FretLogic no incluye cuentas, anuncios, analíticas ni telemetría en segundo plano. Las peticiones de red externas solo se permiten cuando el usuario las inicia explícitamente (p. ej., solicitudes IA en `:core:score` o comprobación manual de actualizaciones en el nodo elegido).
2. **Núcleo `:core:theory` puro**: `:core:theory` usa `org.jetbrains.kotlin.jvm`. No introduzcas dependencias de Android SDK en este módulo.
3. **Sincronización de 6 idiomas**: Cualquier recurso de texto para el usuario debe actualizarse de forma sincronizada en los seis archivos:
   - `app/src/main/res/values/strings.xml` (English)
   - `app/src/main/res/values-b+zh+Hans/strings.xml` (简体中文)
   - `app/src/main/res/values-b+zh+Hant/strings.xml` (繁體中文)
   - `app/src/main/res/values-ja/strings.xml` (日本語)
   - `app/src/main/res/values-es/strings.xml` (Español)
   - `app/src/main/res/values-ko/strings.xml` (한국어)
4. **Sin secretos ni rutas locales en commits**: Nunca confirmes almacenes de claves (`*.jks`, `*.keystore`), `local.properties`, `keystore.properties`, `.env` ni tokens API.

---

## Configuración del entorno local

### Requisitos previos
- **JDK**: Java 17
- **Android SDK**: `platforms;android-37.0` y `build-tools;37.0.0` (AGP `8.13.2`, Kotlin `2.0.21`, Gradle `8.13`)
- **Python 3**: Requerido para los scripts auxiliares en `scripts/`
- **Node.js** *(opcional)*: Útil para validar sintaxis de `websize/js/app.js` al editar la web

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

Si modificas `websize/`:
- Valida la sintaxis con `node --check websize/js/app.js`.
- Mantén todas las claves sincronizadas entre `en`, `zh-CN`, `zh-TW`, `ja`, `es` y `ko` en `websize/js/app.js` y `websize/index.html`.
- Actualiza los subconjuntos de fuentes en `websize/fonts/` si agregas nuevos caracteres CJK y conserva `websize/fonts/OFL.txt`.
- No edites manualmente los hashes en `websize/latest.json` salvo corrección explícita; el flujo de publicación por tags los actualiza automáticamente.

---

## Pautas de Pull Request y commits

1. **Fork y rama**: Crea una rama enfocada desde `main` en tu fork.
2. **Mensajes de commit**: Sigue Conventional Commits acorde al historial:
   - `feat:`, `fix:`, `docs:`, `refactor:`, `test:`, `chore:` (con ámbito opcional, p. ej. `chore(web): ...`).
3. **Cambios acotados**: Evita mezclar reformateos o cambios ajenos en PRs funcionales.
4. **Detalla la verificación**: Indica los módulos modificados y los comandos ejecutados realmente.
5. **Publicaciones**: Los tags de versión siguen el formato `<versionCode>-<versionName>` (p. ej. `1-1.0.0`) y activan `.github/workflows/build-release.yml`; los PR habituales no deben cambiar la versión ni crear tags.

---

## Licencia y contacto

Al contribuir a FretLogic, aceptas que tus aportaciones se publiquen bajo la licencia **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**.

- Sitio oficial: [https://fretlogic.hujiayucc.cn/](https://fretlogic.hujiayucc.cn/)
- Espejo de sitio web: [https://hujiayucc.github.io/FretLogic/](https://hujiayucc.github.io/FretLogic/)
- Incidencias: [https://github.com/hujiayucc/FretLogic/issues](https://github.com/hujiayucc/FretLogic/issues)
- Contacto: `hujiayucc@qq.com`
