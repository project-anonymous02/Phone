# Phone

Android companion for exposing explicitly authorized, bounded device file operations through a Vercel-hosted MCP bridge.

## Current status

**In development — not production-ready.** The repository contains an Android Compose application with storage browsing/discovery and pairing UI, a Vercel-hosted MCP gateway, device pairing/poll/result endpoints, a PostgreSQL queue schema, backend delivery leases/retries, and CI workflows.

The end-to-end device worker is not connected yet. MCP calls can be queued and backend delivery claims can be retried, but the Android app does not currently poll, persist approvals, execute, and return queued operations. The Connection > Log view and “Izin Penuh” policy are also not functionally wired.

See [Implementation audit](docs/IMPLEMENTATION_AUDIT.md) for the plan-vs-code matrix, security findings, and remaining work.

## Modules

- `android/` — Kotlin Android application (Jetpack Compose).
- `bridge/` — Vercel serverless MCP gateway and device API routes.
- `docs/` — architecture, security, tool contract, and implementation status.

## Security boundaries

- Default full-access mode is OFF.
- Android OS permissions and SAF URI grants remain authoritative; app settings cannot bypass them.
- MCP-client authentication and device authentication are separate trust boundaries.
- Device credentials must never appear in URLs, source control, analytics, or logs.
- File contents are transferred only in response to authorized requests.
- No root access, arbitrary shell execution, or access to other apps' private data.

## Build

Open `android/` in Android Studio with JDK 17+ and Android SDK 35. CI uses the Gradle wrapper setup action. The bridge uses Node.js 22 in CI and `npm test`.

## Verification

A successful build or CI run is not an end-to-end acceptance test. Physical-device pairing, approval, queue delivery, file operations, and log synchronization must be verified separately.
