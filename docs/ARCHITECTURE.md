# Architecture

## Current implementation boundary

Phase 1 creates only the Android application shell. No device pairing, storage access, network client, MCP server, or background worker is active yet.

## Planned components

- Android UI: Jetpack Compose.
- Presentation: MVVM with lifecycle-aware state.
- Local persistence: Room for operational metadata and DataStore for preferences.
- Credential storage: Android Keystore-backed encryption.
- File access: MediaStore, Storage Access Framework, and narrowly justified broad file access where permitted by Android policy.
- Transport: authenticated HTTPS requests initiated by the Android device.
- Backend: TypeScript MCP server deployed on Vercel.
- Durable coordination: managed database-backed request queue; no in-memory-only queue.
- Background wake-up: Firebase Cloud Messaging as a signal only, never as a carrier for secrets or file contents.

## Trust boundaries

1. MCP provider to Vercel: independent client authentication.
2. Vercel to Phone: device token authentication.
3. Phone to Android storage: platform permission and URI capability checks.

A valid MCP client must not imply device authentication, and a valid device token must not imply MCP client authorization.

## Connection log

Connection > Log will show sanitized, structured MCP events from every authenticated provider. The backend is the durable source of truth; the Android app will synchronize entries and display provider, tool, timestamp, status, duration, and request ID. Secrets, file contents, and sensitive payloads must be excluded.

## Background constraints

Android Doze, force-stop behavior, OEM battery management, and network availability can delay background work. The design is best-effort and must not promise permanent real-time connectivity.
