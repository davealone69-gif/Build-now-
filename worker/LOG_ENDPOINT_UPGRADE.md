# Termux worker log endpoint contract

The Android client requests authenticated `GET /v1/builds/{uuid}/log`. The current Termux worker does not expose this route.

Required behavior:
- Reuse existing bearer-token authentication.
- Validate UUID before job lookup.
- Resolve log path only from the persisted job record, never a request-supplied path.
- Resolve the path and verify it is a regular file contained beneath the configured logs directory.
- Return at most the final 512 KiB as JSON: `{"id":"<uuid>","log":"<UTF-8 tail>","bytes":1234,"truncated":false}`.
- Return 404 for unknown jobs or missing logs.
- Test unauthenticated access, malformed/unknown UUID, missing file, traversal, oversized logs and valid retrieval.
- Keep the listener on 127.0.0.1. Never expose arbitrary command output or filesystem reads.
