# Local Termux worker protocol

The Android client talks to the worker at `http://127.0.0.1:8787`. The listener remains loopback-only and every `/v1/*` request carries the bearer token.

## Required routes

- `GET /healthz`: unauthenticated liveness check.
- `GET /v1/status`: authenticated worker identity and build capability.
- `POST /v1/build`: authenticated job submission.
- `GET /v1/builds/{uuid}`: authenticated job status and artifact metadata.
- `GET /v1/builds/{uuid}/log`: authenticated, bounded log retrieval. **Not yet implemented by the currently deployed worker.**
- `GET /v1/artifacts/{uuid}/{filename}`: authenticated artifact download.

## Build submission payload

```json
{
  "repository": "https://github.com/owner/project.git",
  "task": "assembleDebug",
  "ref": "main",
  "project_dir": "android"
}
```

`ref` and `project_dir` are optional. The app validates the repository host, task allowlist, ref characters and relative project path before sending the request. The worker must independently validate every field; client-side validation is not a security boundary.

The worker should clone the requested ref, set the Gradle working directory to the selected project directory, execute the exact requested task without shell interpolation, and discover all APK/AAB outputs under the selected project tree. It must return artifact name, type, size and SHA-256.

## Log retrieval security contract

See [LOG_ENDPOINT_UPGRADE.md](LOG_ENDPOINT_UPGRADE.md). The handler must derive the log path from its own persisted job record, validate the UUID, enforce containment beneath the configured logs directory, return at most the final 512 KiB, and never accept a filesystem path from the client.

## Current known gap

The deployed Termux worker does not expose the log route. The app's Build Doctor can diagnose pasted output, but fetching the worker's full log is blocked until the worker itself is upgraded. No successful worker-side change is claimed in this repository commit.
