# Audio Sticker Studio (Android)

Aplicación Android para crear **stickers animados con audio integrado para WhatsApp** directamente desde tu celular, sin PC ni servidores externos.

## Descargar la app (APK)

- **Última versión (`V2.usuario` — arm64-v8a, Android 8.0+):**
  [Descargar AudioStickerStudio-V2.usuario.apk](https://github.com/SaraviaH/audio-stiker-studio/raw/main/apk/AudioStickerStudio-V2.usuario.apk)

> El archivo compilado se encuentra en [`apk/AudioStickerStudio-V2.usuario.apk`](apk/AudioStickerStudio-V2.usuario.apk).

## Funciones principales

- **Editor de video interactivo**: recorta fragmentos de **0.3 s hasta 20.0 s** con tira de fotogramas (*filmstrip*), reproducción en bucle y ajuste de volumen / normalización de audio.
- **Encuadre 512×512**: centrado, fondo difuminado o bordes negros, generando `.webp` animado + audio `.ogg` (Opus 48 kHz) con metadatos EXIF de WhatsApp (`sound-sha256`).
- **Fuentes de audio adicionales (con código de desbloqueo)**: soporte para grabar tu propia voz o combinar un archivo de audio externo.
- **Organización por carpetas**: crea, renombra y elimina carpetas, mueve stickers, escucha el audio antes de enviarlo y descarga `.webp` / `.ogg`.
- **WhatsApp embebido en el teléfono**: vinculación por código de 8 dígitos (prefijo `+51` listo) o QR con servicio en primer plano para mantener la conexión activa al cambiar a WhatsApp, enviando los stickers con audio directo a tu chat personal.
- **Tema claro y oscuro** sincronizado con las barras del sistema Android.

## Estructura del proyecto

- `app/`: aplicación Android en Kotlin + WebView local (`LocalStudioServer`, `MediaEngine`, `AnimatedWebpEncoder`, `WebpExif`, `WaBridgeService`, `AccessGateManager`).
- `wa_engine/`: motor nativo en Go (`whatsmeow`) compilado en `app/src/main/jniLibs/arm64-v8a/libwabridge.so`.
- `apk/`: paquete APK compilado listo para instalar en dispositivos Android `arm64-v8a`.

## Compilar desde código fuente

Requisitos: JDK 17+, Android SDK (API 35) y Go 1.24+ (si deseas recompilar `wa_engine`).

```bash
./gradlew assembleDebug
```

Para recompilar el motor `wa_engine` para `arm64-v8a`:

```bash
cd wa_engine
GOOS=linux GOARCH=arm64 CGO_ENABLED=0 go build -ldflags="-s -w" -o ../app/src/main/jniLibs/arm64-v8a/libwabridge.so .
```

## Creador

- TikTok: [@shinju.n](https://www.tiktok.com/@shinju.n)
- GitHub: [SaraviaH](https://github.com/SaraviaH)
