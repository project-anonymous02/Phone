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
| MCP gateway | Authenticated JSON-RPC initialize/ping/tools/list/call; negotiates 2025-06-18 and older supported versions | Implemented foundation; client interoperability still needs acceptance testing |
| Durable request queue | PostgreSQL request table, poll, acknowledgement, result endpoints | Implemented backend |
| Delivery lease/retry | 90-second lease, five-attempt cap, stale lease reclaim, request expiry | Implemented backend |
| Android background poller | WorkManager one-time polling chain, connected-network constraint, retry/backoff | Implemented best-effort; not real-time and no FCM wake-up |
| Persistent approval inbox | App-private SharedPreferences inbox and Connection > Status approval panel | Implemented foundation; physical UI test pending |
| Approval state transitions | Backend `awaiting_approval` and `executing` states; idempotent acknowledgement retries | Implemented backend |
| Operation dispatcher | Read-only `phone_status/list/search/stat/read` via Android storage APIs and persisted SAF grants | Implemented in code; runtime acceptance pending |
| “Izin Penuh” | Persisted opt-in preference; confirmation dialog; skips per-operation confirmation when enabled | Implemented in code; OS permissions remain mandatory |
| Provider identity | Distinct 256-bit provider tokens, hashed server-side; request status scoped to client ID | Implemented backend; provider configuration/rotation workflow needs acceptance |
| Connection > Log | Authenticated log endpoint and Android screen showing sanitized provider/action/outcome/time/request ID | Implemented in code; physical UI test pending |
| File write/copy/move/rename/delete | Not available as MCP operations | Not implemented |
| Audit trail | Backend audit rows and provider-attributed sanitized log retrieval | Partial; retention controls and export/pagination incomplete |
| Idempotency/replay protection | Acknowledgement retry is idempotent; request creation lacks client idempotency keys | Partial |
| Room/DataStore | Approval queue currently uses app-private SharedPreferences | Not implemented |
| FCM push wake-up | Not implemented |
| Full security test matrix | Bridge helper/state/argument tests and Android approval/read-only policy tests; no full API/device matrix | Partial |
| Production deployment | Vercel production deployment and GitHub CI pipeline | Deployed; not production-ready |

## End-to-end integration

The Android poller claims requests, persists them locally, and acknowledges either `awaiting_approval` or `executing`. The approval panel can approve or deny a pending request. The action worker uses Android storage APIs to perform bounded read-only operations and submits the result.

Provider-specific credentials are created by the master admin token. Each provider receives a unique token; request status is scoped to that provider, and the phone's Connection > Log view retrieves sanitized audit events attributed to the credential name.

These integrations are implemented in source but have **not yet been tested on the physical phone**. WorkManager is best-effort scheduling, not a guaranteed 15-second real-time channel. Force-stopped apps will not run background work until Android allows the app to resume. FCM remains a future wake-up improvement.

## Security boundaries and caveats

- Vercel SSO protection is configured for preview deployments only. Production deployment URLs are reachable by Android/MCP clients, which cannot complete interactive Vercel team SSO. Production routes still require the master MCP token, an individually issued provider token, the paired device token, or a one-time pairing code as appropriate.
- The master `MCP_ACCESS_TOKEN` can create/list/revoke provider credentials and create pairing codes. Each provider token is 256-bit, stored only as a hash, shown once, and can be revoked. Do not reuse the master token in every provider.
- Provider identity comes from the authenticated token, not from user-controlled headers. Provider clients can only query their own request status; the paired phone owner can see all providers' sanitized activity.
- Approval is the default. Enabling “Izin Penuh” requires a confirmation dialog and is an explicit local opt-in that bypasses per-operation confirmation. It does not grant Android OS permissions or persisted SAF URI grants.
- Only read-only operations are currently implemented. There is no shell/root execution or access to other apps' private data.
- Device tokens are encrypted at rest with Android Keystore and are never sent in URLs. MCP and device credentials remain separate.
- The device queue uses a 90-second lease with up to five delivery attempts. Once the app acknowledges `awaiting_approval`, the lease is cleared and the request remains subject to its overall 10-minute expiry.
- Pending approvals are currently stored in app-private SharedPreferences, not Room/DataStore. They contain request metadata/arguments, not device bearer tokens.
- The backend result endpoint accepts a bounded payload up to 1.5 MiB to support the advertised 1 MiB read plus Base64/JSON overhead.
- The Supabase `phone_bridge` schema has RLS disabled. Direct privilege checks show `anon` and `authenticated` have no schema USAGE and no table SELECT/INSERT privileges, but RLS remains a defense-in-depth task. Do not enable it without a deliberate server-only policy design.
- Supabase reported a public `SECURITY DEFINER` event-trigger function `public.rls_auto_enable()`. EXECUTE was revoked from `PUBLIC`, `anon`, and `authenticated`; those roles were verified unable to execute it.
- Vercel uses Node 22 to match CI and the package engine. Secrets remain server-only.

## Remaining implementation sequence

1. Install the CI debug APK and test pairing, every supported MCP operation, approval/deny, full-access opt-in, unpair, network loss, process death, and expiry on the physical phone.
2. Create distinct credentials for ChatGPT and each other provider using the admin token, configure them separately, and verify provider attribution.
3. Add FCM push wake-up or a clearly documented foreground service if near-real-time delivery is required.
4. Add idempotency keys and stronger concurrency/replay tests for duplicate request creation and future mutating actions.
5. Decide and implement Room/DataStore persistence and migration from the current SharedPreferences inbox.
6. Implement additional file operations only after approval, recoverability, and SAF/path authorization are specified and tested.
7. Enable RLS on `phone_bridge` with a deliberate server-only access design and rerun Supabase security checks.
8. Complete the security test matrix and physical-device acceptance before production use.

## Verification snapshot

- Android CI run `50466498590` passed Gradle validation, debug APK assembly, and unit tests for the current Android implementation.
- The artifact workflow `50466805106` has successfully assembled and uploaded the debug APK; its final unit-test step was still running at the time of this audit.
- Bridge CI run `50466955196` passed syntax checks and request-policy/security/input-validation tests.
- Vercel production deployment `dpl_52HidJdWiZhP2oZ5CvyLcK28VjSf` is READY for commit `2b243bb443e37a0a326d9b078e03a934cdc80879`; Node 22 and preview-only SSO settings are active.
- Supabase initial schema, lease, approval-state, and provider-client migrations are tracked in the repository and applied. Provider-client table and request/audit `client_id` columns were verified.
- Unauthenticated probes against MCP/device endpoints reach application handlers and are rejected with application-level 401 responses.
- No physical-device end-to-end test has been performed yet.
