# MCP tools

## Implemented in the Vercel gateway

- `phone_create_pairing_code` — creates a one-time pairing code.
- `phone_status` — currently enqueues a device status request; it does not yet return a live Android status snapshot.
- `phone_list` — queues a bounded directory-list request.
- `phone_search` — queues a bounded name-search request.
- `phone_stat` — queues metadata lookup.
- `phone_read` — queues a bounded read request.
- `phone_request_status` — reads the state/result of a queued request.

The gateway exposes JSON-RPC `initialize`, `ping`, `tools/list`, and `tools/call` over authenticated POST requests. Device pairing, polling, and result-submission endpoints exist.

## Not yet end-to-end

The Android app does not yet poll the queue or execute queued tools. Consequently, the listed device tools are currently queue interfaces, not working remote file operations. They must not be described as complete until an Android worker executes them and posts verified results.

## Planned, not implemented

- `phone_tree`, storage inventory and permission diagnostics.
- Range/metadata reads beyond the current bounded read.
- Write/edit, copy/move/rename, mkdir, and recoverable delete.
- Device permission/status/ping tools with live Android responses.
- Provider-specific audit log retrieval and synchronized Connection > Log UI.

Every future tool must define strict input/output schemas, enforce MCP-client and device authentication, re-check Android permission/SAF grants at execution time, honor approval policy, apply bounded payloads and idempotency, and emit sanitized audit metadata. Destructive operations require explicit approval and a recoverable workflow where feasible.
