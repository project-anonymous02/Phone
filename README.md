# Phone

Android companion for exposing explicitly authorized, bounded, read-only device operations through a Vercel-hosted MCP bridge.

## Current status

**In development — not production-ready.** The repository contains an Android Compose application, secure device pairing, a Vercel MCP gateway, a PostgreSQL request queue with delivery leases, a WorkManager poller, a persistent approval inbox, and a read-only Android operation dispatcher.

The worker and approval flow are implemented in source but still require physical-device acceptance testing. WorkManager is best-effort background scheduling, not real-time delivery. File mutation tools, FCM wake-up, provider-specific logs, and a production-grade idempotency/security test matrix remain outstanding.

See [Implementation audit](docs/IMPLEMENTATION_AUDIT.md) for the plan-vs-code matrix, security boundaries, and remaining work.

## Modules

- `android/` — Kotlin Android application (Jetpack Compose).
- `bridge/` — Vercel serverless MCP gateway and device API routes.
- `docs/` — architecture, security, tool contract, and implementation status.

## Security boundaries

- Vercel SSO protection is retained for preview deployments. Production API routes are reachable without Vercel SSO because Android and MCP clients cannot complete Vercel team login.
- Production API access is enforced in application code: MCP calls require the separate `MCP_ACCESS_TOKEN`; phone routes require the paired device token; pairing requires a one-time, short-lived code.
- Per-operation approval is the default.
- “Izin Penuh” is an explicit local opt-in that bypasses per-operation confirmation only; Android OS permissions and SAF URI grants remain authoritative.
- Only app-owned roots and explicitly granted SAF trees are accessible.
- Device credentials are encrypted using Android Keystore and must never appear in URLs, source control, analytics, or logs.
- No root access, arbitrary shell execution, or access to other apps' private data.
- Current remote operations are read-only.

## Build

Open `android/` in Android Studio with JDK 17+ and Android SDK 35. CI builds the debug APK and runs unit tests. The bridge uses Node.js 22 and `npm test`.

## Verification

A successful build or CI run is not an end-to-end acceptance test. Pairing, background polling, approvals, file reads, denial, unpair, network loss, and process-death recovery must be tested on the physical Android device.
