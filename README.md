# Build Now

## Current engineering status

- Branch: `feature/local-termux-build-engine`
- Status: **PARTIAL**
- Android compile: **UNVERIFIED**. No Gradle build has been run against this commit.
- S24 install/runtime: **UNVERIFIED**. No installed-app test has been performed.
- Local Termux worker: existing worker can accept repository builds, report job state and serve artifacts. The app must connect to the worker already running on the same phone.
- GitHub Actions: the Android workflow is manual-dispatch only. Pushes do not consume the hosted build allowance.

## Product behavior

Build Now submits Gradle work to the authenticated Termux worker on the phone. It does not use GitHub Actions for local build jobs.

The app supports these task choices:

| Output | Task |
|---|---|
| Debug APK | `:app:assembleDebug` via `assembleDebug` |
| Release APK | `assembleRelease` |
| Debug AAB | `bundleDebug` |
| Release AAB | `bundleRelease` |

A build can select an optional Git branch/tag and a safe relative project directory inside the cloned repository. Leave both blank to use the repository's default ref and root directory. This supports repositories where the Android project lives below the root.

The app stores the worker bearer token encrypted using an Android Keystore AES-GCM key. The worker address is restricted to the local loopback service on port 8787. Artifact downloads are checked against the worker-reported byte size and SHA-256 before being retained in Downloads/Build Now.

WorkManager monitors accepted jobs in the background and uses a foreground notification while monitoring. Android may still stop background work under system restrictions; the app reports the observed WorkManager state rather than promising uninterrupted execution.

## Build Doctor and offline knowledge

Build Doctor accepts pasted Gradle output and performs deterministic offline signature matching. It reports evidence and confidence, and leaves unknown errors unclassified. Bundled guidance is copied to app-private `files/knowledge` storage.

The app currently requests authenticated `GET /v1/builds/{uuid}/log` for full worker logs. **The current Termux worker does not implement that endpoint**, so automatic log retrieval remains unavailable until the worker is upgraded. Pasting the console output remains available.

## Required worker compatibility

The worker's build endpoint must accept:

- `repository`: HTTPS repository URL
- `task`: one of the four supported Gradle task names
- `ref` (optional): branch or tag
- `project_dir` (optional): safe relative directory containing the Gradle project

The worker must continue to expose authenticated status, build submission, build polling and artifact download routes. For full Build Doctor integration, implement the bounded, authenticated log endpoint documented in [worker/LOG_ENDPOINT_UPGRADE.md](worker/LOG_ENDPOINT_UPGRADE.md). The endpoint must resolve logs from the server-side job record and never accept a client-supplied filesystem path.

## Security and signing

- Do not commit PATs, worker bearer tokens, keystores or signing passwords.
- Rotate any worker token that has been pasted into a public or shared chat/log.
- Release signing is only configured when all four signing values are supplied through environment variables or local Gradle properties. A successful unsigned release build is not a signed release.
- Do not enable remote worker access or expose the loopback service to a network without a separate authenticated transport/security review.

## Verification gates before calling this production-ready

1. Run `./gradlew testDebugUnitTest assembleDebug bundleDebug` in the local build environment.
2. Install the resulting APK on the Samsung S24 and verify launch, navigation, worker authentication and a real build.
3. Verify app switching, foreground notification, process recovery and artifact download/hash checks.
4. Upgrade the Termux worker with the secure log endpoint and test valid, invalid, missing and oversized logs.
5. Verify multi-module project-root builds and artifact discovery for APK/AAB outputs outside the conventional `app/build/outputs` directory.
6. Verify release signing with a real keystore, then inspect the APK/AAB signature and package identity.

Only gates backed by actual logs/device evidence may be marked **REAL + VERIFIED**.
