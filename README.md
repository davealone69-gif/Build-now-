# Build Now

## Current checkpoint — 2026-12-21

- **Active branch:** `feature/local-termux-build-engine` (22 commits ahead of `main`, no divergence).
- **Implementation checkpoint:** `f8aedd3bdcad6c4be3cac645e056a846862398cb`.
- **Status:** **PARTIAL** — local worker submission, exact-job tracking, background monitoring, artifact retrieval and checksum validation are implemented in source.
- **Build verification:** **UNVERIFIED** — this source revision has not yet completed a Gradle build.
- **S24 runtime verification:** **UNVERIFIED** — the updated APK has not yet been installed and tested against the live Termux worker.
- **Hosted builds:** none dispatched for this integration.
- **Next gate:** build and install this branch on the S24, test the worker connection, run a real repository build, and verify the downloaded APK/AAB plus completion notification.

---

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

Build monitoring runs as a WorkManager foreground task. You can switch to another app while it polls the Termux worker, downloads the APK/AAB, verifies file size and SHA-256, and posts a completion notification. Android notification permission is requested by the app. WorkManager survives ordinary app process recreation. Android force-stop prevents scheduled work from running until the app is opened again; clearing Build Now data removes its work and encrypted credentials.

The worker token is encrypted with an AES-GCM key held by Android Keystore. The token is never put into WorkManager input data. The worker must already be running in Termux; Build Now does not start Termux processes itself.

## Current scope and limitations

- **Implemented in source:** authenticated worker test, encrypted worker credential storage, local build submission, persistent background polling, completion/failure handling, APK/AAB download to `Downloads/Build Now`, file-size verification, SHA-256 verification, and completion notifications.
- **Not implemented:** selecting a project directory from phone storage, uploading a local project archive, per-job Gradle log streaming, and build cancellation.
- **Not verified:** Android build of this feature branch and runtime connection/background download from the installed S24 app.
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
