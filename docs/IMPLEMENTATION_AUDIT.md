# Implementation audit — 2026-12-19

This document compares the original Phone project plan with the source currently present on `main`. A feature is marked implemented only when code exists; a passing build is not treated as proof of end-to-end behavior.

## Status summary

**The project is not feature-complete and is not production-ready.** The Android app, pairing flow, MCP gateway, and database foundation exist, but the device request loop and several security/product requirements are not wired end-to-end.

| Planned capability | Current evidence | Status |
|---|---|---|
| Native Android app and Compose UI | Android project, navigation, Connection/Security/Explorer screens | Implemented foundation |
| Android-accessible storage discovery | App-private storage, MediaStore inventory, SAF browsing, bounded read/preview, path checks | Partial; not every Android-accessible storage surface is available |
| Secure device credential storage | AES-GCM backed by Android Keystore; device token hash stored server-side | Implemented foundation; rotation/recovery UX needs completion |
| One-time device pairing | MCP pairing-code tool, POST pairing endpoint, Android pairing UI; code is 20 hex chars | Implemented in code; real-device end-to-end pairing still unverified |
| Vercel MCP gateway | POST JSON-RPC initialize/ping/tools/list/tools/call, bearer authentication | Implemented foundation; protocol interoperability and per-client identity need validation |
| Durable request queue | PostgreSQL request table; pair, poll, and result endpoints | Partial; Android poll/execute/result worker is not connected |
| Backend delivery lease/retry | 90-second delivery lease, max five attempts, expired-request handling, legacy null-lease recovery | Implemented backend; no Android worker/lease heartbeat yet |
| Background operation delivery | Planned WorkManager/FCM wake signal | Not implemented |
| Per-operation approval | Requests default to approval-required in backend | Partial; Android approval queue and enforcement are not wired |
| “Izin Penuh” toggle | UI toggle exists, default OFF | Not implemented functionally; currently presentation state only |
| File read/list/search/stat tools | MCP schemas and queueing logic exist | Partial; queued work has no connected Android executor |
| File write/copy/move/rename/delete | Original plan, not present as working MCP tools | Not implemented |
| Connection > Log | UI tab exists | Not implemented; it is a placeholder, not a synchronized provider audit log |
| Provider identity and isolation | Single shared MCP bearer secret; audit actor is generic | Not implemented |
| Audit trail | Database audit table and some backend events | Partial; no app log sync/UI, retention/access policy incomplete |
| Replay protection, idempotency, queue leases/retries | Delivery leases and bounded retry now exist; idempotency keys and provider replay isolation do not | Partial |
| Room/DataStore persistence | Original architecture plan | Not implemented |
| Full security test matrix | Current bridge tests cover basic helpers; Android tests cover limited policy/storage cases | Partial |
| Production deployment | Vercel production deployment and GitHub CI succeed | Deployed, but not production-ready |

## Critical integration gap

The backend can enqueue a device request and exposes a device polling endpoint, but the Android app currently does not run a worker that polls, validates, asks for approval, executes the operation through Android storage APIs, and posts the result. Therefore an MCP tool call cannot yet complete a real phone operation end-to-end.

The backend lease is currently fixed at 90 seconds. The Android approval workflow must acknowledge/renew or transition a received request before the lease expires; otherwise an operation waiting for user approval could be redelivered. This is a known integration requirement, not a solved feature.

## Security findings

- The Supabase `phone_bridge` schema has four tables with RLS disabled. Direct privilege checks currently show that `anon` and `authenticated` have no schema USAGE and no SELECT/INSERT privileges on these tables, but RLS should still be enabled as defense-in-depth after an intentional server-only policy design. Do not enable RLS without deciding how the server role should access the tables.
- Supabase also reported a public `SECURITY DEFINER` event-trigger function named `public.rls_auto_enable()`. EXECUTE was revoked from `PUBLIC`, `anon`, and `authenticated`; verification confirmed those roles can no longer execute it and the event trigger remains registered.
- Vercel secrets must remain server-only. Never paste database passwords, MCP tokens, or device tokens into GitHub or chat. If a database password was exposed, rotate it and update Vercel's `DATABASE_URL`.
- A successful CI build proves syntax/tests in the workflow only. It does not prove pairing, queue delivery, approval, file operations, or log synchronization on the physical phone.

## Remaining implementation sequence

1. Build the Android WorkManager poller and durable pending-approval inbox, including lease renewal/acknowledgement and retry-safe result submission.
2. Implement a local operation dispatcher using only Android APIs and persisted SAF grants; no shell/root or permission bypass.
3. Persist approval policy. Default every operation to approval; “Izin Penuh” may bypass only per-operation confirmation after explicit user opt-in, never Android OS permissions.
4. Add a metadata-only audit/log API and a real Connection > Log screen. Use separate provider credentials/identities where the client protocol supports them; do not trust spoofable provider headers as authentication.
5. Implement and test the planned safe file operations with schema validation, path/URI authorization, bounded payloads, idempotency, and recoverable deletion.
6. Add security tests for revoked tokens, replay, duplicate IDs, concurrent polling, expired requests, provider isolation, path escapes, permission revocation, approval bypass, and log redaction.
7. Enable RLS on `phone_bridge` with a deliberate server-only access design, then rerun Supabase security checks.
8. Verify the full flow on the physical Android device and document actual limitations.

## Verification snapshot

- Bridge CI passed for commit `82aeb106779d3c02e83b046fc568f46e959212d8`: syntax checks and existing security tests succeeded.
- Vercel production deployment completed for that commit and reported READY.
- Supabase migration `20261219081716_phone_bridge_request_leases` was applied; the three new request columns were queried and confirmed present.
- These are build/deployment/schema checks only; physical-device pairing and request execution remain unverified.
