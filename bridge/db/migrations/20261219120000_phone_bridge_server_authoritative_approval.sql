ALTER TABLE phone_bridge.devices
  ADD COLUMN IF NOT EXISTS full_access_enabled boolean NOT NULL DEFAULT false;

CREATE OR REPLACE FUNCTION phone_bridge.enforce_request_access_mode()
RETURNS trigger
LANGUAGE plpgsql
SET search_path TO 'pg_catalog', 'phone_bridge'
AS $function$
declare
  device_full_access boolean;
begin
  select d.full_access_enabled into device_full_access
  from phone_bridge.devices d
  where d.device_id = new.device_id and d.enabled = true;
  new.approval_required := not coalesce(device_full_access, false);
  return new;
end;
$function$;

DROP TRIGGER IF EXISTS requests_enforce_access_mode ON phone_bridge.requests;
CREATE TRIGGER requests_enforce_access_mode
BEFORE INSERT OR UPDATE OF device_id, approval_required ON phone_bridge.requests
FOR EACH ROW EXECUTE FUNCTION phone_bridge.enforce_request_access_mode();
