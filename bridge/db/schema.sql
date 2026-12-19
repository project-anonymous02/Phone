-- Private durable queue schema for Phone. Run once using a database owner account.
CREATE SCHEMA IF NOT EXISTS phone_bridge;
REVOKE ALL ON SCHEMA phone_bridge FROM PUBLIC, anon, authenticated;
CREATE TABLE IF NOT EXISTS phone_bridge.devices(
 device_id text PRIMARY KEY CHECK(device_id ~ '^[A-Za-z0-9._-]{1,64}$'),
 token_hash text NOT NULL, mcp_secret_hash text, enabled boolean NOT NULL DEFAULT true,
 full_access_enabled boolean NOT NULL DEFAULT false,
 paired_at timestamptz NOT NULL DEFAULT now(), last_seen_at timestamptz
);
CREATE TABLE IF NOT EXISTS phone_bridge.pairing_codes(
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, code_hash text NOT NULL UNIQUE,
 expires_at timestamptz NOT NULL, consumed_at timestamptz, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS phone_pairing_expiry_idx ON phone_bridge.pairing_codes(expires_at) WHERE consumed_at IS NULL;
CREATE TABLE IF NOT EXISTS phone_bridge.mcp_clients(
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(), name text NOT NULL CHECK(length(name) BETWEEN 1 AND 48),
 token_hash text NOT NULL UNIQUE, created_at timestamptz NOT NULL DEFAULT now(),
 last_seen_at timestamptz, revoked_at timestamptz
);
CREATE UNIQUE INDEX IF NOT EXISTS phone_mcp_clients_active_name_idx ON phone_bridge.mcp_clients(lower(name)) WHERE revoked_at IS NULL;
CREATE TABLE IF NOT EXISTS phone_bridge.requests(
 id uuid PRIMARY KEY, device_id text NOT NULL REFERENCES phone_bridge.devices(device_id),
 client_id uuid REFERENCES phone_bridge.mcp_clients(id),
 tool_name text NOT NULL, arguments jsonb NOT NULL DEFAULT '{}'::jsonb,
 state text NOT NULL CHECK(state IN ('queued','delivered','awaiting_approval','executing','completed','denied','failed','expired')),
 approval_required boolean NOT NULL DEFAULT true, authenticated_provider boolean NOT NULL DEFAULT false, result jsonb, error_message text,
 created_at timestamptz NOT NULL DEFAULT now(), expires_at timestamptz NOT NULL, completed_at timestamptz,
 lease_expires_at timestamptz,
 delivery_attempts integer NOT NULL DEFAULT 0 CHECK(delivery_attempts >= 0),
 max_delivery_attempts integer NOT NULL DEFAULT 5 CHECK(max_delivery_attempts BETWEEN 1 AND 20),
 CHECK(delivery_attempts <= max_delivery_attempts)
);
CREATE INDEX IF NOT EXISTS phone_requests_queue_idx ON phone_bridge.requests(device_id,state,created_at);
CREATE INDEX IF NOT EXISTS phone_requests_lease_idx ON phone_bridge.requests(state,lease_expires_at) WHERE state='delivered';
CREATE INDEX IF NOT EXISTS phone_requests_client_idx ON phone_bridge.requests(client_id,created_at DESC);
CREATE TABLE IF NOT EXISTS phone_bridge.audit_log(
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, device_id text NOT NULL,
 client_id uuid REFERENCES phone_bridge.mcp_clients(id),
 actor text NOT NULL CHECK(actor IN ('mcp','phone','system')), action text NOT NULL,
 request_id uuid, outcome text NOT NULL, metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS phone_audit_created_idx ON phone_bridge.audit_log(created_at DESC);
CREATE INDEX IF NOT EXISTS phone_audit_client_idx ON phone_bridge.audit_log(client_id,created_at DESC);
