# MCP tools

## Phone operations

- `phone_status` — request device model, manufacturer, Android SDK, package name, and capture time.
- `phone_list` — list a directory inside an app-owned root or persisted SAF tree.
- `phone_search` — bounded filename search inside an app-owned root or persisted SAF tree.
- `phone_stat` — read metadata for an authorized item.
- `phone_read` — read up to 1 MiB and return Base64-encoded bytes.
- `phone_request_status` — check a request created by the same authenticated MCP capability/provider (admin credentials can inspect all requests).

## Pairing and MCP URL authentication

1. Add the base endpoint `https://phone-bridge-anonymousssssss.vercel.app/api/mcp` to ChatGPT as a Streamable HTTP MCP server with **Authentication: None**.
2. Call `phone_create_pairing_code`. It returns a random 20-character hexadecimal code, a five-minute pairing expiry, and the final `mcpUrl`.
3. Enter the code in Phone > Connection > Status and tap **Pair device**. The phone confirms pairing; the bridge stores only hashes of the device token and MCP capability.
4. Replace the base MCP URL in ChatGPT with the returned `mcpUrl`. Keep **Authentication: None**. The pairing code in that URL is the MCP capability; the full URL must be treated as a secret.
5. The base URL without a pairing code exposes only the pairing-code setup tool. Operational tools are listed only after the URL capability validates against the active paired device.

The app stores the pairing code in its existing Android Keystore-encrypted credential record so Connection > MCP URL can show and copy the complete URL after restart. Unpairing first disables the server-side device and revokes its MCP URL capability, expires pending requests, then clears the local encrypted record. Anyone who obtains the complete capability URL can use the MCP connection; rotate/re-pair if it is exposed.

The master `MCP_ACCESS_TOKEN` remains an optional admin credential for maintenance tools: `phone_create_mcp_client`, `phone_list_mcp_clients`, and `phone_revoke_mcp_client`. Normal ChatGPT access does not need a bearer token or provider credential. The Android device token is separate and remains internal to phone-to-bridge polling/action requests.

## Request lifecycle

1. A caller with a valid MCP URL capability (or an existing provider credential) submits an operation; the gateway validates the exact root/SAF selector, path shape, and size limits.
2. The request is queued for the paired device and attributed to the provider credential.
3. Android WorkManager claims it using a short delivery lease.
4. The app persists the request and acknowledges `awaiting_approval` by default.
5. The user can approve or deny in Connection > Status. Enabling “Izin Penuh” after a confirmation dialog skips per-operation approval, but never bypasses Android OS permissions or SAF grants.
6. The action worker runs the read-only operation using Android APIs and submits a bounded result.
7. The provider checks `phone_request_status` for completion.

WorkManager delivery is best-effort, not real-time. It uses network constraints and retry/backoff; FCM wake-up is not implemented. Requests expire after ten minutes.

## Connection > Log

The paired phone calls an authenticated device log endpoint and displays the latest 50 sanitized events: provider name, operation/action, outcome, timestamp, and short request ID. It does not return file contents, arguments, bearer tokens, or token hashes.

## Security boundaries

- MCP operations require the high-entropy pairing capability embedded in the MCP URL, or an existing provider/admin credential. The unauthenticated base URL exposes only pairing-code creation.
- Device endpoints require the separate paired-device token; the one-time five-minute pairing code is consumed by the phone and its hash becomes the MCP URL capability.
- App-owned paths are re-resolved and checked against their canonical root at execution time.
- SAF operations require a persisted read grant and re-check it at execution time.
- No shell/root or delete operations, or access to another app's private storage, are exposed. File writes remain confined to approved app-accessible roots with strict size and path checks.
- File reads are capped at 1 MiB; result payloads are bounded to 1.5 MiB.
- Production Vercel SSO is disabled so Android/MCP clients can reach the API; preview deployments retain SSO. Application-level authentication is mandatory on sensitive routes.

## Not yet implemented

- File delete and recoverable delete.
- FCM push wake-up or a foreground service for real-time delivery.
- Idempotency keys for all side-effecting actions and the complete adversarial security test matrix.
- Physical-device acceptance testing for pairing, background delivery, approval/deny, reads, logs, unpair, network loss, and process-death recovery.


## Background operation and notification

- After a device is paired, the app continues processing MCP requests through persistent WorkManager work when the activity is no longer visible (including ordinary Home navigation and task dismissal). The polling chain is scheduled again after each poll/action and is constrained to a connected network.
- When the activity leaves the foreground, Phone posts a tappable status notification with the message: **“Aplikasi berjalan di background, untuk selengkapnya. Ketuk notifikasi ini”**. Opening Phone removes that notification. Android 13+ requires notification permission; if permission is denied, Android will not display it.
- This is background work, not an always-on foreground service. Android may defer WorkManager execution under battery, network, or manufacturer background restrictions. Force-stop, force-close from system settings, uninstall, revoked network access, or revoked storage permissions stop or block processing. The app does not claim guaranteed real-time execution.
