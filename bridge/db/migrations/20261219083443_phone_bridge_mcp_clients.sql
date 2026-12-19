CREATE TABLE IF NOT EXISTS phone_bridge.mcp_clients (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name text NOT NULL CHECK (length(name) BETWEEN 1 AND 48),
  token_hash text NOT NULL UNIQUE,
  created_at timestamptz NOT NULL DEFAULT now(),
  last_seen_at timestamptz,
  revoked_at timestamptz
);
CREATE UNIQUE INDEX IF NOT EXISTS phone_mcp_clients_active_name_idx
  ON phone_bridge.mcp_clients (lower(name)) WHERE revoked_at IS NULL;
ALTER TABLE phone_bridge.requests ADD COLUMN IF NOT EXISTS client_id uuid REFERENCES phone_bridge.mcp_clients(id);
ALTER TABLE phone_bridge.audit_log ADD COLUMN IF NOT EXISTS client_id uuid REFERENCES phone_bridge.mcp_clients(id);
CREATE INDEX IF NOT EXISTS phone_requests_client_idx ON phone_bridge.requests (client_id, created_at DESC);
CREATE INDEX IF NOT EXISTS phone_audit_client_idx ON phone_bridge.audit_log (client_id, created_at DESC);
REVOKE ALL ON TABLE phone_bridge.mcp_clients FROM PUBLIC, anon, authenticated;
