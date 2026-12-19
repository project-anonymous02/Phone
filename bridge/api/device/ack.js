const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");
const {isAcknowledgementState}=require("../../lib/request-policy");
function send(res,status,body){res.statusCode=status;res.setHeader("content-type","application/json");res.setHeader("cache-control","no-store");res.end(JSON.stringify(body));}
module.exports=async function(req,res){
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  let b;try{b=typeof req.body==="string"?JSON.parse(req.body):req.body||{};}catch{return send(res,400,{error:"Invalid JSON"});}
  if(Buffer.byteLength(JSON.stringify(b))>4096)return send(res,413,{error:"Request too large"});
  const id=req.headers["x-phone-device-id"],token=bearer(req),next=b.state,requestId=b.requestId;
  if(!validDeviceId(id)||!token||!/^[0-9a-f-]{36}$/i.test(String(requestId||""))||!isAcknowledgementState(next)){
    return send(res,400,{error:"Invalid acknowledgement"});
  }
  try{
    const sql=getDb(),d=await sql`SELECT token_hash FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true LIMIT 1`;
    if(!d.length||!constantTimeEqual(d[0].token_hash,sha256(token)))return send(res,401,{error:"Unauthorized"});
    const rows=next==="awaiting_approval"
      ? await sql`UPDATE phone_bridge.requests SET state='awaiting_approval',lease_expires_at=NULL
          WHERE id=${requestId}::uuid AND device_id=${id} AND state='delivered'
            AND lease_expires_at>now() AND expires_at>now() RETURNING id,client_id`
      : await sql`UPDATE phone_bridge.requests SET state='executing',lease_expires_at=NULL
          WHERE id=${requestId}::uuid AND device_id=${id}
            AND ((state='delivered' AND lease_expires_at>now()) OR state='awaiting_approval')
            AND expires_at>now() RETURNING id,client_id`;
    if(!rows.length){
      // Idempotent retry: the previous acknowledgement may have committed just before
      // the app process died, so accept the same target state without duplicating audit rows.
      const current=await sql`SELECT id FROM phone_bridge.requests
        WHERE id=${requestId}::uuid AND device_id=${id} AND state=${next} AND expires_at>now() LIMIT 1`;
      if(current.length)return send(res,200,{accepted:true,state:next,idempotent:true});
      return send(res,409,{error:"Request is no longer active for this device"});
    }
    await sql`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
      VALUES(${id},${rows[0].client_id},'phone',${next==="awaiting_approval"?"approval_pending":"approval_granted"},${requestId},${next})`;
    return send(res,200,{accepted:true,state:next});
  }catch{return send(res,503,{error:"Acknowledgement service unavailable"});}
};
