# Lumen Camera

Professional Android photography & videography application built with **Kotlin**, **Jetpack Compose**, **CameraX**, **Camera2 API**, **OpenGL ES 2.0**, **Room**, **Media3 ExoPlayer**, and **Android MediaStore**.

## Download APK

Download the latest installable debug APK from [**GitHub Releases**](https://github.com/syedsafwan-00/lumen-camera/releases/latest).

Install via ADB:
```bash
adb install -r LumenCamera-v1.0.0-debug.apk
```

## Key Features

- **Hardware Compatibility Engine** — Probes Camera2 characteristics, logical & physical lenses, focal lengths, hardware level (`LEGACY`/`LIMITED`/`FULL`/`LEVEL_3`), ISO/shutter ranges, manual focus, RAW/DNG, HEIF, Ultra HDR, OIS/EIS, high-speed FPS profiles, and CameraX vendor extensions.
- **Full Manual Controls (Pro Mode)** — ISO, shutter speed, exposure compensation, continuous/single/manual focus with distance control, AE/AF lock, white balance presets, and custom Kelvin temperature (hardware-gated).
- **Photography & Videography Modes** — Auto, Pro, Portrait (hardware Bokeh or clearly labeled software blur fallback), Night (hardware extension or 4-frame aligned stacking), Macro, Panorama (horizontal overlap alignment + feathered stitching), Video (720p/1080p/4K/8K, FPS/stabilization validation, audio toggle, pause/resume), Slow Motion (hardware-gated 120+ FPS), and Time-Lapse (`MediaCodec` H.264 MP4 encoder).
- **Real-Time OpenGL ES 2.0 Pipeline** — 12 built-in filter presets, 11 grading controls, master intensity mix, custom preset saving, 1:1 offscreen EGL Pbuffer export, zebra overexposure stripes, highlight/shadow clipping indicators, and Sobel focus peaking.
- **Built-in Gallery, Viewer & Non-Destructive Editor** — Media3 ExoPlayer with slow-mo playback speeds (`0.25×`–`2.0×`), EXIF metadata sheet, favorites, share/delete, crop/rotate/flip, press-and-hold Compare Original, and Save Copy vs. explicit Replace.
- **Privacy First** — Zero `INTERNET` or `ACCESS_NETWORK_STATE` permissions; no accounts, ads, telemetry, or cloud uploads.

## Requirements

- Android 10 (API 29) or higher (targets API 35)
- OpenGL ES 2.0+

## Build & Test

```bash
gradle assembleDebug testDebugUnitTest
```
