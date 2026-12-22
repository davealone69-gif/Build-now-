# Build Now

## Current engineering status

- Branch: `feature/local-termux-build-engine`
- Status: **PARTIAL**
- Android compile: **UNVERIFIED**. No Gradle build has been run against the current source commit.
- S24 install/runtime: **UNVERIFIED**. No installed-app test has been performed.
- Local Termux worker: the Android client targets the worker already running on the same phone.
- GitHub Actions: the Android workflow has been removed from the repository branches. GitHub is source control only; builds are intended to run on the phone through the Termux worker.

## Product behavior

Build Now submits Gradle work to the authenticated Termux worker on the phone. It does not use GitHub Actions for local build jobs.

The app supports these task choices:

| Output | Task |
|---|---|
| Debug APK | `assembleDebug` |
| Release APK | `assembleRelease` |
| Debug AAB | `bundleDebug` |
| Release AAB | `bundleRelease` |

A build can select an optional Git branch/tag and a safe relative project directory inside the cloned repository. Leave both blank to use the repository's default ref and root directory. This supports repositories where the Android project lives below the root.

The app stores the worker bearer token encrypted using an Android Keystore AES-GCM key. The worker address is restricted to the local loopback service on port 8787. Artifact downloads are checked against the worker-reported byte size and SHA-256 before being retained in Downloads/Build Now.

WorkManager monitors accepted jobs in the background and uses a foreground notification while monitoring. Android may still stop background work under system restrictions; the app reports the observed WorkManager state rather than promising uninterrupted execution.

The local Build Now screen now has its own Build Now and Help navigation, so Help is reachable without GitHub sign-in.

## Build Doctor and automatic repair

Build Doctor currently performs deterministic offline diagnosis against supplied Gradle output. It reports evidence and confidence and leaves unknown errors unclassified.

**Automatic repair is not implemented yet.** The documented worker protocol exposes health, status, build submission, build polling and artifact download. It does not define a repair operation or a command payload contract. The Termux worker source is not part of this repository, so the Android app must not guess a command schema or send arbitrary shell commands. A real repair feature requires a narrowly scoped, authenticated worker repair API with an explicit allowlist of safe actions and server-side validation.

The app currently requests authenticated `GET /v1/builds/{uuid}/log` for full worker logs. The current Termux worker does not implement this route, so automatic log retrieval remains unavailable until the worker is upgraded. Pasting the console output remains available.

## Required worker compatibility

The worker's build endpoint must accept:

- `repository`: HTTPS repository URL
- `task`: one of the four supported Gradle task names
- `ref` (optional): branch or tag
- `project_dir` (optional): safe relative directory containing the Gradle project

The worker must independently validate every field, clone the requested ref, execute the exact task without shell interpolation, and discover APK/AAB outputs beneath the selected project tree.

For full Build Doctor integration, implement the bounded, authenticated log endpoint documented in [worker/LOG_ENDPOINT_UPGRADE.md](worker/LOG_ENDPOINT_UPGRADE.md). The endpoint must resolve logs from the server-side job record and never accept a client-supplied filesystem path.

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
5. Implement and test a constrained worker repair API before exposing automatic repair in the app.
6. Verify multi-module project-root builds and artifact discovery for APK/AAB outputs outside the conventional `app/build/outputs` directory.
7. Verify release signing with a real keystore, then inspect the APK/AAB signature and package identity.

Only gates backed by actual logs/device evidence may be marked **REAL + VERIFIED**.
