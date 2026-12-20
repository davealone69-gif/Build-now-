# Build Now

Build Now is a native Android project manager with a **local Termux build path**. The intended primary executor is the Android phone itself; GitHub stores source code and is not required to execute Gradle builds.

## Local build flow

1. Install Termux from a trusted source and configure the local worker in `~/emulator-worker`.
2. Open Build Now → **Build** (the local builder is also accessible before GitHub login).
3. Connect to `http://127.0.0.1:8787`, enter the worker token, and check health.
4. Submit a GitHub HTTPS repository, branch/tag, and Gradle task.
5. Build Now submits to `POST /v1/builds`, reads worker status/jobs, and polls a submitted job while it runs.

The Android app uses the worker endpoints:

- `GET /healthz`
- `GET /v1/status`
- `GET /v1/builds`
- `POST /v1/builds`
- `GET /v1/builds` (the app refreshes this list to follow queued/running jobs)

The build request sends the exact worker-supported JSON fields `repository` and `task`. The current worker clones the repository default branch; branch/ref selection is not yet supported by its verified API. The worker remains responsible for secure checkout, Gradle execution, and artifact production. The app accepts only local loopback worker URLs to avoid sending the worker token to a remote host.

## Termux start integration

The **Start Termux worker** action invokes Termux's `com.termux.RUN_COMMAND` service to start the existing `~/emulator-worker/bin/server.py` process in the background. Termux must be installed, external-app commands must be enabled in Termux, and the RUN_COMMAND permission must be granted. Android may reject external command execution until the user enables that permission.

Expected local worker files:

- `~/emulator-worker/bin/server.py`
- `~/.config/emulator-worker/projects.json`
- `~/emulator-worker/logs/server.log`

The configured worker must bind to `127.0.0.1:8787` and have Python, Java 21, Android SDK command-line tools, platform/build tools, and Gradle available. The app does not silently install SDK components or change Termux security settings.

## Build tasks

Examples:

- `assembleDebug`
- `assembleRelease`
- `bundleDebug`
- `bundleRelease`

Use the task supported by the selected project. A successful HTTP response means the worker accepted a job, **not** that the build passed. Verify the terminal job state and real APK/AAB artifact before treating a build as successful.

## Runtime testing boundary

The phone can install and launch its own APK when the worker exposes an install/test path and Android grants the required access. A full Android Virtual Device is not included in this local app integration. Hosted emulator evidence from the separate Emulator project is not evidence of a physical-device test on the user's S24.

## Signing

Release signing reads `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` from environment variables or Gradle properties. Never commit signing secrets or keystore files.

## Current implementation status

- [x] Local worker HTTP client and loopback-only URL guard.
- [x] Local build screen, health/status/jobs display, build submission, and active-job polling.
- [x] Termux RUN_COMMAND launch request for the existing local worker.
- [x] Local loopback cleartext network policy; other cleartext hosts remain blocked.
- [ ] Build and compile verification on the current branch.
- [x] Match the known local worker contract: Bearer token, `repository` + `task` POST body, and `/v1/builds` job-list polling.
- [ ] Real APK and AAB artifact listing, download, SHA-256 verification, and share/install flow.
- [ ] Runtime smoke test on the installed Build Now app and a physical S24.
- [ ] Complete local emulator/test harness integration.

**Status: PARTIAL.** Implementation branch: `feature/local-build-engine`. Source checkpoint before this README update: `c94cd31779b6503af7103b5a755a1403323349ae`. No Android build or phone runtime test has been performed for this branch yet, so this is not a verified replacement for GitHub Actions.

## Existing GitHub build

The repository's existing GitHub Actions workflow is retained as an optional fallback. It is not the intended primary build executor.
