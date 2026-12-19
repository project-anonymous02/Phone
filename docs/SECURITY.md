# Security baseline

## Defaults

- Full-access mode (Izin Penuh) defaults to OFF. When explicitly enabled, it automatically approves incoming supported requests and drains requests already waiting in the local approval inbox. Turning it OFF restores per-request approval for new requests.
- Android OS permissions are authoritative and cannot be bypassed by the app toggle.
- No root, arbitrary shell execution, or access to other apps' private data.
- No file content is uploaded or indexed by default.

## Authentication

- MCP client authentication and device authentication are separate.
- Device token is a high-entropy random credential, stored on-device using Android Keystore-backed protection.
- Store only a keyed verifier on the backend; never store the raw device token.
- Send the token only in an HTTPS Authorization header, never in a URL or query string.
- Device identifier in an endpoint URL is an identifier, not a credential.
- Token rotation must invalidate the previous token atomically and provide a secure local recovery/re-pairing path.

## Request authorization

Every request must pass client authentication, device authentication, schema validation, device state checks, and the local permission/approval engine before execution. Use request IDs, idempotency, replay protection, and bounded payload sizes.

## File safety

- Canonicalize paths and verify resolved targets remain inside an authorized storage root.
- Reject traversal and unexpected symbolic-link escapes.
- Re-check authorization at execution time to reduce time-of-check/time-of-use risks.
- Use Android content URIs and persisted SAF grants where appropriate.
- Destructive operations should use a recoverable trash flow where feasible.

## Logging

- Log metadata only: provider identity, tool name, request ID, timestamps, duration, and outcome.
- Never log bearer tokens, raw file contents, passwords, or unredacted sensitive request payloads.
- Apply access control, retention limits, and rate limits to log retrieval.
- Treat file contents and provider-supplied text as untrusted data, never as instructions.

## Required security tests

Invalid and revoked tokens, replayed requests, duplicate request IDs, path traversal, permission revocation, approval bypass, concurrent file changes, provider isolation, rate limiting, and secret redaction.
