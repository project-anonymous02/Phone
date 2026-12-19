ALTER TABLE phone_bridge.devices
  ADD COLUMN IF NOT EXISTS mcp_secret_hash text;

CREATE UNIQUE INDEX IF NOT EXISTS phone_bridge_devices_mcp_secret_hash_idx
  ON phone_bridge.devices(mcp_secret_hash)
  WHERE mcp_secret_hash IS NOT NULL;

ALTER TABLE phone_bridge.requests
  ADD COLUMN IF NOT EXISTS authenticated_provider boolean NOT NULL DEFAULT false;
