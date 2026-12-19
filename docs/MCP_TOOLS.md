# MCP tools

## Phone operations

- `phone_status` — request device model, manufacturer, Android SDK, package name, and capture time.
- `phone_list` — list a directory inside an app-owned root or persisted SAF tree.
- `phone_search` — bounded filename search inside an app-owned root or persisted SAF tree.
- `phone_stat` — read metadata for an authorized item.
- `phone_read` — read up to 1 MiB and return Base64-encoded bytes.
- `phone_storage_info`, `phone_battery`, `phone_network_info`, `phone_app_list`, `phone_device_info`, `phone_media_list`, `phone_recent_files`, `phone_screen_info`, `phone_system_info`, `phone_get_permissions`, `phone_connection_info`, `phone_performance_info` — bounded device, permission, connection, and system metadata.
- `phone_directory_changes` — compare bounded metadata snapshots between calls; it is not a real-time filesystem watcher.
- `phone_get_logs` and `phone_get_pending_requests` — authenticated-provider scoped server diagnostics; providers see only their own rows, admins see all, anonymous clients are denied.
- `phone_multi_execution` — sequential batches of 1-5 device operations under one approval, no nesting, stop-on-error by default, 1.2 MB aggregate result cap.
- `phone_file_exists`, `phone_file_hash`, `phone_compare_files`, `phone_file_preview`, `phone_folder_size`, `phone_generate_directory_tree` — bounded existence, SHA-256, byte comparison, text preview, folder-size, and tree operations.
- `phone_read_file_range` — bounded offset/length reads (the existing `phone_read` already supports the same range parameters).
- `phone_batch_stat` — metadata for up to 50 paths in one approved filesystem root.
- `phone_write_file`, `phone_append_file`, `phone_create_directory`, `phone_copy_file`, `phone_move_file`, `phone_rename_file`, `phone_edit_file`, `phone_replace_text`, `phone_insert_text`, `phone_patch_json`, `phone_compress_files`, `phone_extract_archive` — bounded file mutations and ZIP operations within an approved app-accessible root. Mutations are exposed only to authenticated MCP clients; writes are limited to 1 MiB and never provide delete, shell, root, or cross-app private-storage access.
- `phone_request_status` — check a request created by the same provider credential (admin credentials can inspect all requests).

## Admin-only credential tools

The master `MCP_ACCESS_TOKEN` is the admin credential. It can call:

- `phone_create_pairing_code` — create a one-time 20-hex pairing code (five-minute expiry).
- `phone_create_mcp_client` — create a named provider credential. The 256-bit token is returned once; copy it directly into that provider's MCP configuration.
- `phone_list_mcp_clients` — list provider names, IDs, creation/last-seen times, and revocation status. Token values are never returned.
- `phone_revoke_mcp_client` — revoke a provider token immediately.

Each provider must use its own token. Provider identity is derived from the token hash stored server-side, not from spoofable request headers. A client token can only inspect the status of requests it created. The phone owner can see activity from all clients in Connection > Log.

## Request lifecycle

1. An MCP client submits an operation; the gateway validates the exact root/SAF selector, path shape, and size limits. File mutations require a provider or admin bearer token; anonymous sessions remain read-only and are always subject to manual device approval, even when “Izin Penuh” is enabled.
2. The request is queued for the paired device and attributed to the provider credential.
3. Android WorkManager claims it using a short delivery lease.
4. The app persists the request and acknowledges `awaiting_approval` by default.
5. The user can approve or deny in Connection > Status. Enabling “Izin Penuh” skips per-operation approval for supported tools from authenticated MCP providers, but anonymous MCP sessions always require manual device approval. It never bypasses Android OS permissions, SAF grants, path containment, or size limits.
6. The action worker runs the approved operation using Android APIs and submits a bounded result.
7. The provider checks `phone_request_status` for completion.

WorkManager delivery is best-effort, not real-time. It uses network constraints and retry/backoff; FCM wake-up is not implemented. Requests expire after ten minutes.

## Connection > Log

The paired phone calls an authenticated device log endpoint and displays the latest 50 sanitized events: provider name, operation/action, outcome, timestamp, and short request ID. It does not return file contents, arguments, bearer tokens, or token hashes.

## Security boundaries

- MCP requests require either the master admin token or a distinct provider token.
- Device endpoints require the paired device token; pairing requires a one-time short-lived code.
- App-owned paths are re-resolved and checked against their canonical root at execution time.
- SAF operations require a persisted read grant and re-check it at execution time.
- No shell/root operations, file deletes, or access to another app's private storage are exposed. File mutations are restricted to approved app-accessible roots, authenticated MCP clients, safe relative paths, and bounded payloads.
- File reads are capped at 1 MiB; result payloads are bounded to 1.5 MiB.
- Production Vercel SSO is disabled so Android/MCP clients can reach the API; preview deployments retain SSO. Application-level authentication is mandatory on sensitive routes.

## Not yet implemented

- No additional tools in the agreed 37-tool scope remain unimplemented.
- File writes through SAF document providers; current mutation and ZIP support is limited to filesystem-backed approved roots.
- Recoverable delete.
- FCM push wake-up or a foreground service for real-time delivery.
- Idempotency keys for all side-effecting actions and the complete adversarial security test matrix.
- Physical-device acceptance testing for pairing, background delivery, approval/deny, reads, logs, unpair, network loss, and process-death recovery.


## Background operation and notification

- After a device is paired, the app continues processing MCP requests through persistent WorkManager work when the activity is no longer visible (including ordinary Home navigation and task dismissal). The polling chain is scheduled again after each poll/action and is constrained to a connected network.
- When the activity leaves the foreground, Phone posts a tappable status notification with the message: **“Aplikasi berjalan di background, untuk selengkapnya. Ketuk notifikasi ini”**. Opening Phone removes that notification. Android 13+ requires notification permission; if permission is denied, Android will not display it.
- This is background work, not an always-on foreground service. Android may defer WorkManager execution under battery, network, or manufacturer background restrictions. Force-stop, force-close from system settings, uninstall, revoked network access, or revoked storage permissions stop or block processing. The app does not claim guaranteed real-time execution.
