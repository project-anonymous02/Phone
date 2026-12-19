const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");
const LEASE_SECONDS=90;
function send(res,status,body){res.statusCode=status;res.setHeader("content-type","application/json");res.setHeader("cache-control","no-store");res.end(JSON.stringify(body));}
module.exports=async function(req,res){
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  const id=req.headers["x-phone-device-id"],token=bearer(req);
  if(!validDeviceId(id)||!token)return send(res,401,{error:"Unauthorized"});
  try{
    const sql=getDb(),d=await sql`SELECT token_hash,full_access_enabled FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true LIMIT 1`;
    if(!d.length||!constantTimeEqual(d[0].token_hash,sha256(token)))return send(res,401,{error:"Unauthorized"});
    const pollResult=await sql.begin(async tx=>{
      const policyRows=await tx`SELECT full_access_enabled FROM phone_bridge.devices
        WHERE device_id=${id} AND enabled=true FOR UPDATE`;
      if(!policyRows.length)throw new Error("Paired device is no longer enabled");
      const fullAccessEnabled=Boolean(policyRows[0].full_access_enabled);
      // Reconcile any non-terminal request before delivery. This is a defensive
      // repair for old rows and for requests reclaimed after a lease timeout.
      await tx`UPDATE phone_bridge.requests SET approval_required=${!fullAccessEnabled}
        WHERE device_id=${id} AND state IN ('queued','delivered','awaiting_approval')
          AND approval_required IS DISTINCT FROM ${!fullAccessEnabled}`;
      const expired=await tx`UPDATE phone_bridge.requests
        SET state='expired',lease_expires_at=NULL,error_message='Request expired before completion',completed_at=now()
        WHERE device_id=${id} AND state IN ('queued','delivered','awaiting_approval','executing')
          AND expires_at<=now() RETURNING id,client_id`;
      for(const row of expired) await tx`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
        VALUES(${id},${row.client_id},'system','expire',${row.id},'expired')`;

      const exhausted=await tx`UPDATE phone_bridge.requests
        SET state='failed',lease_expires_at=NULL,error_message='Delivery lease expired after maximum attempts',completed_at=now()
        WHERE device_id=${id} AND state='delivered' AND (lease_expires_at IS NULL OR lease_expires_at<=now())
          AND delivery_attempts>=max_delivery_attempts RETURNING id,client_id`;
      for(const row of exhausted) await tx`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
        VALUES(${id},${row.client_id},'system','delivery_exhausted',${row.id},'failed')`;
      const reclaimed=await tx`UPDATE phone_bridge.requests
        SET state='queued',lease_expires_at=NULL
        WHERE device_id=${id} AND state='delivered' AND (lease_expires_at IS NULL OR lease_expires_at<=now())
          AND delivery_attempts<max_delivery_attempts RETURNING id,client_id`;
      for(const row of reclaimed) await tx`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
        VALUES(${id},${row.client_id},'system','lease_reclaim',${row.id},'queued')`;

      const rows=await tx`SELECT id,client_id,tool_name,arguments,approval_required,created_at,expires_at,
          delivery_attempts,max_delivery_attempts
        FROM phone_bridge.requests WHERE device_id=${id} AND state='queued' AND expires_at>now()
        ORDER BY created_at ASC LIMIT 1 FOR UPDATE SKIP LOCKED`;
      if(!rows.length)return {job:null,fullAccessEnabled};
      const claimed=await tx`UPDATE phone_bridge.requests
        SET state='delivered',lease_expires_at=now()+(${LEASE_SECONDS} * interval '1 second'),
            delivery_attempts=delivery_attempts+1
        WHERE id=${rows[0].id} AND state='queued'
        RETURNING id,client_id,tool_name,arguments,approval_required,created_at,expires_at,
          delivery_attempts,max_delivery_attempts,lease_expires_at`;
      if(!claimed.length)return {job:null,fullAccessEnabled};
      await tx`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome,metadata)
        VALUES(${id},${claimed[0].client_id},'phone','deliver',${claimed[0].id},'delivered',
          ${tx.json({leaseSeconds:LEASE_SECONDS,attempt:claimed[0].delivery_attempts})})`;
      return {job:claimed[0],fullAccessEnabled};
    });
    await sql`UPDATE phone_bridge.devices SET last_seen_at=now() WHERE device_id=${id}`;
    const {job,fullAccessEnabled}=pollResult;
    if(!job)return send(res,200,{job:null,fullAccessEnabled});
    const {client_id,...safeJob}=job;
    safeJob.authenticatedProvider=client_id!==null;
    return send(res,200,{job:safeJob,fullAccessEnabled});
  }catch{return send(res,503,{error:"Queue unavailable"});}
};
