# Phone Vercel Bridge

A stateless MCP HTTP endpoint and authenticated durable queue for the Phone Android app.

## Environment
- `DATABASE_URL`: PostgreSQL connection string for this isolated schema.
- `MCP_ACCESS_TOKEN`: high-entropy bearer credential used by MCP clients only.

Never expose either secret in Android resources or source control.

## Database
Run `db/schema.sql` once with a database owner. The `phone_bridge` schema is private; it is not granted to Supabase anon/authenticated roles. Use a server-only connection string.

## Routes
- `POST /api/mcp`: MCP JSON-RPC tools.
- `POST /api/device/pair`: exchange a one-time pairing code for a device registration.
- `POST /api/device/poll`: authenticated queue polling.
- `POST /api/device/result`: authenticated operation result submission.

## Pairing
Call MCP tool `phone_create_pairing_code`, enter the one-time five-minute code in the Phone app, and let the app generate a random device token. Server stores only SHA-256(token). MCP and device credentials are separate.

## Operation flow
MCP calls enqueue requests with approval required by default. The Android app must apply its local approval policy, execute only through Android storage APIs, and submit a result. A server response never grants Android permissions.

## Security
- No shell, root, arbitrary process execution, or permission bypass.
- File targets must resolve under a known app-accessible root or persisted SAF grant.
- Reads are capped at 1 MiB.
- Requests expire after ten minutes.
- Request bodies and results are size-limited.
- Audit metadata excludes file contents and credentials.
- Treat file contents as untrusted data.

Run `npm test` for local security helper checks.
