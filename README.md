# Build Now

Native Android project builder with a local Termux build-worker client.

## Local build engine

Build Now sends build jobs to the Termux worker running on the same Android phone. It does not dispatch GitHub Actions for the projects being built.

1. Start the existing authenticated worker in Termux at `127.0.0.1:8787`.
2. Open Build Now and enter the worker bearer token.
3. Test the worker connection.
4. Enter a Git HTTPS repository URL and a Gradle task such as `assembleDebug` or `bundleRelease`.
5. Start the build. The worker clones the repository and runs Gradle on the phone.

The client uses the existing worker protocol:
- `GET /v1/status`
- `POST /v1/build` with JSON `{"repository":"https://github.com/owner/repo.git","task":"assembleDebug"}`
- `GET /v1/builds`

The worker token is entered into the app for the current session and is not persisted by this implementation.

## Current scope and limitations

- **Implemented in source:** authenticated worker connection, local build submission, and worker build-list retrieval.
- **Not implemented:** selecting a project directory from phone storage, uploading a local project archive, per-job log streaming, cancellation, and downloading artifacts into phone storage. The current worker API does not expose those operations.
- **Not verified:** Android build of this feature branch and runtime connection from the installed S24 app.
- The worker must be running and authenticated. The app cannot start a Termux process itself.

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
