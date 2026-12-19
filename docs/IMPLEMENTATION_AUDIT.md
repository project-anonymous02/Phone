# Implementation audit — 2026-12-19

This document compares the Phone plan with code currently present on `main`. “Implemented” means code exists; it does not imply that physical-device end-to-end behavior has been accepted.

## Status summary

**The project is still in development and is not production-ready.**

| Planned capability | Current implementation | Status |
|---|---|---|
| Native Android app and Compose UI | Android project, navigation, Connection/Security/Explorer screens | Implemented foundation |
| Android storage discovery | App-private roots, MediaStore inventory, SAF browsing, bounded reads, path containment | Partial; Android scoped-storage limits remain |
| Secure device credentials | AES-GCM with Android Keystore; server stores token hash | Implemented foundation |
| One-time pairing | MCP code generation, POST pairing endpoint, Android pairing UI; 20-hex code | Implemented in code; physical pairing not yet verified |
| MCP gateway | Authenticated JSON-RPC initialize/ping/tools/list/call | Implemented foundation; client interoperability still needs acceptance testing |
| Durable request queue | PostgreSQL request table, poll, acknowledgement, result endpoints | Implemented backend |
| Delivery lease/retry | 90-second lease, five-attempt cap, stale lease reclaim, request expiry | Implemented backend |
| Android background poller | WorkManager one-time polling chain, connected-network constraint, retry/backoff | Implemented best-effort; not real-time and no FCM wake-up |
| Persistent approval inbox | App-private SharedPreferences inbox and Connection > Status approval panel | Implemented foundation; physical UI test pending |
| Approval state transitions | Backend `awaiting_approval` and `executing` states; paired-device acknowledgement | Implemented backend |
| Operation dispatcher | Read-only `phone_status/list/search/stat/read` via Android storage APIs and persisted SAF grants | Implemented in code; runtime acceptance pending |
| “Izin Penuh” | Persisted opt-in preference; confirmation dialog; skips per-operation confirmation when enabled | Implemented in code; OS permissions remain mandatory |
| File write/copy/move/rename/delete | Not available as MCP operations | Not implemented |
| Connection > Log | UI placeholder only; no audit-log retrieval API/UI | Not implemented |
| Provider identity and isolation | Single shared MCP bearer token; actor identity remains generic | Not implemented |
| Audit trail | Backend audit rows for queue/delivery/approval/completion | Partial; no provider-specific synchronized log UI or retention controls |
| Idempotency/replay protection | Device bearer auth and bounded lease retry exist; operation idempotency keys are absent | Partial |
| Room/DataStore | Approval queue currently uses app-private SharedPreferences | Not implemented |
| FCM push wake-up | Not implemented |
| Full security test matrix | Bridge helper/state/argument tests and existing Android storage tests; no full API/device matrix | Partial |
| Production deployment | Vercel production deployment and GitHub CI pipeline | Deployed; not production-ready |

## End-to-end integration

The Android poller now claims requests, persists them locally, and acknowledges either `awaiting_approval` or `executing`. The approval panel can approve or deny a pending request. The action worker uses Android storage APIs to perform bounded read-only operations and submits the result.

This is a major integration step, but it has **not yet been tested on the physical phone**. WorkManager is best-effort background scheduling, not a guaranteed 15-second real-time channel. Force-stopped apps will not run background work until Android allows the app to resume. FCM remains a future wake-up improvement.

## Security boundaries and caveats

- Vercel SSO protection is configured for preview deployments only. Production deployment URLs are reachable by Android/MCP clients, which cannot complete interactive Vercel team SSO. This does **not** make the API anonymous: MCP requests require `MCP_ACCESS_TOKEN`; device endpoints require the paired device token; pairing requires a one-time 80-bit code that expires after five minutes.
- Approval is the default. Enabling “Izin Penuh” requires a confirmation dialog and is an explicit local opt-in that bypasses per-operation confirmation. It does not grant Android OS permissions or persisted SAF URI grants.
- Only read-only operations are currently implemented. There is no shell/root execution or access to other apps' private data.
- Device tokens are encrypted at rest with Android Keystore and are never sent in URLs. MCP and device credentials remain separate.
- The device queue uses a 90-second lease with up to five delivery attempts. Once the app acknowledges `awaiting_approval`, the lease is cleared and the request remains subject to its overall 10-minute expiry.
- Pending approvals are currently stored in app-private SharedPreferences, not Room/DataStore. They contain request metadata/arguments, not device bearer tokens.
- The backend result endpoint accepts a bounded payload up to 1.5 MiB to support the advertised 1 MiB read plus Base64/JSON overhead.
- The Supabase `phone_bridge` schema has RLS disabled. Direct privilege checks show `anon` and `authenticated` have no schema USAGE and no table SELECT/INSERT privileges, but RLS remains a defense-in-depth task. Do not enable it without a deliberate server-only policy design.
- Supabase reported a public `SECURITY DEFINER` event-trigger function `public.rls_auto_enable()`. EXECUTE was revoked from `PUBLIC`, `anon`, and `authenticated`; those roles were verified unable to execute it.
- Vercel secrets must remain server-only. If a database password was exposed, rotate it and update Vercel's `DATABASE_URL`.

## Remaining implementation sequence

1. Verify Android build and unit tests for the WorkManager worker and approval UI; fix all compile/test failures.
2. Run physical-device pairing and test each supported MCP operation, approval/deny, full-access opt-in, unpair, network loss, process death, and expiry.
3. Add FCM push wake-up or a clearly documented foreground service if near-real-time delivery is required.
4. Implement a real Connection > Log view backed by sanitized audit retrieval, with provider/client identity designed around authenticated credentials rather than spoofable headers.
5. Add idempotency keys and stronger concurrency/replay tests for duplicate worker delivery and action retries.
6. Decide and implement Room/DataStore persistence and migration from the current SharedPreferences inbox.
7. Implement additional file operations only after approval, recoverability, and SAF/path authorization are specified and tested.
8. Enable RLS on `phone_bridge` with a deliberate server-only access design and rerun Supabase security checks.
9. Complete the security test matrix and physical-device acceptance before production use.

## Verification snapshot

- Bridge CI passed for commit `f2b5e0f5dd5775be6a4d2284819b87f143b3a902`: syntax checks and validation/security tests succeeded.
- Android CI for the worker code was still running when this audit was updated; check the latest run before treating the build as verified.
- Supabase request lease and approval-state migrations are applied; schema columns and the expanded state constraint were queried.
- Vercel production SSO was changed to preview-only. Unauthenticated POST probes now reach application handlers and return application-level 401/400 responses instead of Vercel's protected-deployment 401 page.
- No physical-device end-to-end test has been performed yet.
