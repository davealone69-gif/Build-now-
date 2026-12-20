# Build Now

Native Android project builder and APK production app.

This repository consolidates the Android application foundation from GitHub-Boss-Pro. It includes its Kotlin/Compose application, GitHub integration, project/code generation, Termux build guidance, multi-module Gradle configuration, and release-signing configuration.

## Build the app

The canonical CI build command is:

```bash
gradle :app:assembleDebug --no-daemon
```

The resulting APK is:

`app/build/outputs/apk/debug/app-debug.apk`

## GitHub build

A push to `main` runs the Android APK workflow. The workflow configures Temurin JDK 21, Android SDK API 35, and Gradle 8.9, then runs the same build command and uploads the APK artifact.

## Signing

Release signing reads `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` from environment variables or Gradle properties. Never commit signing secrets or keystore files.

## Modules

- `:app` - Android app
- `:libs` - shared Android library
- `buildSrc` - project constants and convention plugins
