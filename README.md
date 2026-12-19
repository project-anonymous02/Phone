# Phone

Android companion for exposing explicitly authorized, bounded, read-only device operations through a Vercel-hosted MCP bridge.

## Current status

**In development — not production-ready.** The repository contains an Android Compose application, secure device pairing, a Vercel MCP gateway, a PostgreSQL queue with leases/retries, a WorkManager poller, a persistent approval inbox, a read-only operation dispatcher, provider-specific MCP credentials, and a sanitized Connection > Log screen.

The Android worker, approval, provider identity, and log flows are implemented in source but still require physical-device acceptance testing. WorkManager is best-effort background scheduling, not real-time delivery. File mutation tools, FCM wake-up, idempotency hardening, and a complete security test matrix remain outstanding.

See [Implementation audit](docs/IMPLEMENTATION_AUDIT.md) for the plan-vs-code matrix, security boundaries, and remaining work.

## Modules

- `android/` — Kotlin Android application (Jetpack Compose).
- `bridge/` — Vercel serverless MCP gateway and device API routes.
- `docs/` — architecture, security, tool contract, and implementation status.

## Security boundaries

- Each MCP provider should use a separate named bearer token. The master `MCP_ACCESS_TOKEN` is reserved for administration.
- Production API routes require application-level authentication; preview deployments retain Vercel SSO.
- Per-operation approval is the default. “Izin Penuh” requires a confirmation dialog and skips per-operation approval only; Android OS permissions and SAF URI grants remain authoritative.
- Only app-owned roots and explicitly granted SAF trees are accessible.
- Device credentials are encrypted using Android Keystore and never appear in URLs, source control, analytics, or logs.
- No root access, arbitrary shell execution, file writes, or access to other apps' private data.

## Build

Open `android/` in Android Studio with JDK 17+ and Android SDK 35. CI builds the debug APK and runs unit tests. The bridge uses Node.js 22 and `npm test`.

## Verification

A successful build or CI run is not an end-to-end acceptance test. Pairing, background polling, approvals, file reads, provider attribution, log synchronization, denial, unpair, network loss, and process-death recovery must be tested on the physical Android device.
