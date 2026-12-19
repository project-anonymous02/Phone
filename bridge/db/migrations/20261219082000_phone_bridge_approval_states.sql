ALTER TABLE phone_bridge.requests
  DROP CONSTRAINT IF EXISTS requests_state_check;

ALTER TABLE phone_bridge.requests
  ADD CONSTRAINT requests_state_check
  CHECK (state IN ('queued','delivered','awaiting_approval','executing','completed','denied','failed','expired'));
