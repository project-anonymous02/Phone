ALTER TABLE phone_bridge.requests
  ADD COLUMN IF NOT EXISTS lease_expires_at timestamptz,
  ADD COLUMN IF NOT EXISTS delivery_attempts integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS max_delivery_attempts integer NOT NULL DEFAULT 5;

ALTER TABLE phone_bridge.requests
  ADD CONSTRAINT phone_requests_delivery_attempts_check
  CHECK (delivery_attempts >= 0 AND max_delivery_attempts BETWEEN 1 AND 20 AND delivery_attempts <= max_delivery_attempts);

CREATE INDEX IF NOT EXISTS phone_requests_lease_idx
  ON phone_bridge.requests (state, lease_expires_at)
  WHERE state = 'delivered';
