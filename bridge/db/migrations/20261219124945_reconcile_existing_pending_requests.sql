-- Reconcile rows created before the server-authoritative Full Access policy.
WITH expired AS (
  UPDATE phone_bridge.requests
     SET state='expired',
         lease_expires_at=NULL,
         error_message='Request expired before completion',
         completed_at=COALESCE(completed_at, now())
   WHERE state IN ('queued','delivered','awaiting_approval','executing')
     AND expires_at<=now()
   RETURNING id,device_id,client_id
)
INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
SELECT device_id,client_id,'system','expire',id,'expired' FROM expired;

UPDATE phone_bridge.requests r
   SET approval_required = NOT d.full_access_enabled
  FROM phone_bridge.devices d
 WHERE r.device_id=d.device_id
   AND d.enabled=true
   AND r.state IN ('queued','delivered','awaiting_approval')
   AND r.approval_required IS DISTINCT FROM (NOT d.full_access_enabled);
