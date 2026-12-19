-- Keep the tracked bootstrap schema aligned with the live Phone Bridge database.
ALTER TABLE phone_bridge.devices
  ADD COLUMN IF NOT EXISTS full_access_enabled boolean NOT NULL DEFAULT false;

ALTER TABLE phone_bridge.requests
  ADD COLUMN IF NOT EXISTS authenticated_provider boolean NOT NULL DEFAULT false;

-- The device setting is authoritative for requests that have not started execution.
-- Delivered requests must also be updated: a lease may still be held by Android,
-- and the acknowledgement endpoint re-checks approval_required before starting.
CREATE OR REPLACE FUNCTION phone_bridge.sync_pending_requests_on_device_access_change()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, phone_bridge
AS $$
BEGIN
  UPDATE phone_bridge.requests
     SET approval_required = NOT NEW.full_access_enabled
   WHERE device_id = NEW.device_id
     AND state IN ('queued', 'delivered', 'awaiting_approval')
     AND approval_required IS DISTINCT FROM (NOT NEW.full_access_enabled);
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS devices_sync_pending_requests_access_mode ON phone_bridge.devices;
CREATE TRIGGER devices_sync_pending_requests_access_mode
AFTER UPDATE OF full_access_enabled ON phone_bridge.devices
FOR EACH ROW
WHEN (OLD.full_access_enabled IS DISTINCT FROM NEW.full_access_enabled)
EXECUTE FUNCTION phone_bridge.sync_pending_requests_on_device_access_change();

-- Keep request-level access mode correct even when a request is re-queued or edited.
CREATE OR REPLACE FUNCTION phone_bridge.enforce_request_access_mode()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, phone_bridge
AS $$
DECLARE
  device_full_access boolean;
BEGIN
  SELECT d.full_access_enabled
    INTO device_full_access
    FROM phone_bridge.devices d
   WHERE d.device_id = NEW.device_id
     AND d.enabled = true;

  NEW.approval_required := NOT COALESCE(device_full_access, false);
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS requests_enforce_access_mode ON phone_bridge.requests;
CREATE TRIGGER requests_enforce_access_mode
BEFORE INSERT OR UPDATE OF device_id ON phone_bridge.requests
FOR EACH ROW
EXECUTE FUNCTION phone_bridge.enforce_request_access_mode();
