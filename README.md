# Build Now

## Engineering checkpoint — 2026-12-21
- Branch: `feature/local-termux-build-engine`
- Base: `7bfe71b8b0cae22a255d50b62686ef586558ce41`
- Status: **PARTIAL**. Offline Build Doctor, deterministic log-signature diagnostics, bundled knowledge, worker log-fetch client contract and unit tests are included.
- Android build: **UNVERIFIED** until built locally.
- S24 runtime: **UNVERIFIED** until installed and tested.
- Hosted Actions: push trigger disabled on this feature branch; manual dispatch remains.
- Worker compatibility: current Termux worker does not yet expose `GET /v1/builds/{id}/log`. The app reports the HTTP error. Existing submission and artifact download APIs remain in use.

## Local build engine
Projects build on the phone through the authenticated Termux worker. Enter its bearer token, test the worker, enter an HTTPS Git repository URL and task, then tap **Build on this phone**. The worker must already be running; Android does not let an ordinary app silently start Termux processes.

## Build Doctor
Offline diagnostics recognise Java/Gradle mismatch, wrapper download, SDK package/licence, dependency resolution, Kotlin compilation, NDK/CMake, memory, storage, release signing and missing-task signatures. Each finding shows the matched line, confidence and next steps. Unknown failures remain unknown. The app does not modify project files or claim automatic repair.

Bundled Markdown guidance is copied to app-private `files/knowledge` storage.

## Worker log endpoint still required
The app requests authenticated `GET /v1/builds/{uuid}/log`. The current Termux worker does not implement it. A safe handler must validate the UUID, resolve the log only from the persisted job record, verify the resolved file remains beneath the configured logs directory, reject traversal and unknown jobs, and return at most the last 512 KiB as JSON: `{id, log, bytes, truncated}`. Never accept a filesystem path from the client.

## Verification gates
Run unit tests and a local Gradle build; install on S24; test worker auth, real debug build, background polling, notifications, artifact transfer and SHA-256; upgrade/test the worker log endpoint; verify release signing and AAB generation with a real keystore. Only proven gates may be labelled REAL + VERIFIED.
