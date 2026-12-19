# MCP tools

## Read-only operations

The authenticated MCP gateway exposes these operations:

- `phone_create_pairing_code` — creates a one-time pairing code.
- `phone_status` — returns device model, manufacturer, Android SDK, package name, and capture time.
- `phone_list` — lists a directory inside an app-owned storage root or a persisted SAF tree.
- `phone_search` — performs bounded filename search inside an app-owned root or persisted SAF tree.
- `phone_stat` — returns metadata for an item inside an authorized root/tree.
- `phone_read` — reads a bounded window of up to 1 MiB and returns Base64-encoded bytes.
- `phone_request_status` — returns queue state, result, or failure details for a request UUID.

The gateway exposes JSON-RPC `initialize`, `ping`, `tools/list`, and `tools/call` over authenticated POST requests. Device pairing, polling, acknowledgement, and result-submission endpoints are implemented.

## Request lifecycle

1. MCP validates the input and queues a request for the currently paired device.
2. The Android WorkManager poller claims the request using a short delivery lease.
3. The app persists the request locally and acknowledges `awaiting_approval` by default.
4. The user can approve or deny the request in Connection > Status.
5. If “Izin Penuh” is explicitly enabled, per-operation confirmation is skipped; Android OS permissions and SAF grants are still required.
6. The action worker runs the read-only operation using Android APIs and submits a bounded result.
7. The MCP client checks `phone_request_status` for completion.

WorkManager delivery is best-effort, not real-time. The worker uses network constraints and retry/backoff; FCM wake-up is not implemented. Requests expire after ten minutes.

## Security boundaries

- Server-side validation rejects unknown fields, mixed root/SAF selectors, path traversal, invalid UUIDs, and out-of-range read/search limits.
- App-owned paths are re-resolved and checked against their canonical root at execution time.
- SAF operations require a persisted read grant and re-check containment/permission when executed.
- No shell/root operations, file writes, deletes, or access to another app's private storage are exposed.
- File reads are capped at 1 MiB. The result endpoint allows bounded Base64/JSON overhead.
- Device tokens authenticate the phone separately from the MCP bearer token.

## Not yet implemented

- File write/edit, copy/move/rename, mkdir, and recoverable delete.
- FCM push wake-up or a foreground service for real-time delivery.
- Provider-specific client identity/credential isolation and a synchronized Connection > Log screen.
- Idempotency keys for all side-effecting actions, provider-level replay isolation, and the complete adversarial security test matrix.
- Physical-device acceptance testing for pairing, background delivery, approval/deny, reads, unpair, network loss, and process-death recovery.

Do not describe the project as production-ready until those items and the physical-device tests are complete.
