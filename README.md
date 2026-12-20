# Build Now

Native Android project builder with a local Termux build-worker client.

## Local build engine

Build Now sends build jobs to the Termux worker running on the same Android phone. It does not dispatch GitHub Actions for the projects being built.

1. Start the existing authenticated worker in Termux at `127.0.0.1:8787`.
2. Open Build Now and enter the worker bearer token.
3. Tap **Test worker**. The app checks the authenticated `/v1/status` response and confirms build execution is enabled.
4. Enter a Git HTTPS repository URL and a supported Gradle task: `assembleDebug`, `assembleRelease`, `bundleDebug`, or `bundleRelease`.
5. Tap **Build on this phone**. The worker clones the repository and runs Gradle locally on the phone.

The client uses the worker's implemented protocol:

- `GET /v1/status` — authenticated worker capability check.
- `POST /v1/build` — submit a build with `repository` and `task`; returns HTTP 202 and a job ID.
- `GET /v1/builds/{id}` — poll that exact job until `success` or `failed`.
- `GET /v1/artifacts/{id}/{filename}` — download each APK/AAB from the completed job.

When a build succeeds, Build Now downloads the discovered APK/AAB files to `Downloads/Build Now`. It verifies both the byte count and SHA-256 against the worker's artifact metadata before accepting the download. A completion notification is posted when Android notification permission is granted.

The worker token is entered into the app for the current session and is not persisted by this implementation. The worker must already be running in Termux; Build Now does not start Termux processes itself.

## Current scope and limitations

- **Implemented in source:** authenticated worker test, local build submission, exact-job polling, completion/failure handling, APK/AAB download, file-size verification, SHA-256 verification, and completion notifications.
- **Not implemented:** selecting a project directory from phone storage, uploading a local project archive, per-job Gradle log streaming, build cancellation, or durable polling after Android kills the Build Now app.
- **Not verified:** Android build of this feature branch and runtime connection/download from the installed S24 app.
- The worker binds to loopback and the app restricts its HTTP client to `127.0.0.1:8787` or `localhost:8787`.

## Build the Build Now app

```bash
gradle :app:assembleDebug --no-daemon
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Release signing

Release signing reads `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` from environment variables or Gradle properties. Never commit signing secrets or keystore files.

## Modules

- `:app` - Android app
- `:libs` - shared Android library
- `buildSrc` - project constants and convention plugins
