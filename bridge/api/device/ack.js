const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");
const {isAcknowledgementState,canAcknowledge}=require("../../lib/request-policy");
function send(res,status,body){res.statusCode=status;res.setHeader("content-type","application/json");res.setHeader("cache-control","no-store");res.end(JSON.stringify(body));}
module.exports=async function(req,res){
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  let b;try{b=typeof req.body==="string"?JSON.parse(req.body):req.body||{};}catch{return send(res,400,{error:"Invalid JSON"});}
  if(Buffer.byteLength(JSON.stringify(b))>4096)return send(res,413,{error:"Request too large"});
  const id=req.headers["x-phone-device-id"],token=bearer(req),next=b.state,requestId=b.requestId;
  if(!validDeviceId(id)||!token||!/^[0-9a-f-]{36}$/i.test(String(requestId||""))||!isAcknowledgementState(next)||
      (b.approved!==undefined&&typeof b.approved!=="boolean"))return send(res,400,{error:"Invalid acknowledgement"});
  try{
    const sql=getDb(),d=await sql`SELECT token_hash FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true LIMIT 1`;
    if(!d.length||!constantTimeEqual(d[0].token_hash,sha256(token)))return send(res,401,{error:"Unauthorized"});
    const outcome=await sql.begin(async tx=>{
      const current=await tx`SELECT r.state,r.approval_required,r.lease_expires_at,r.expires_at,d.full_access_enabled
        FROM phone_bridge.requests r JOIN phone_bridge.devices d ON d.device_id=r.device_id
        WHERE r.id=${requestId}::uuid AND r.device_id=${id} AND d.enabled=true
        FOR UPDATE OF r,d`;
      if(!current.length)return {conflict:true};
      const row=current[0];
      if(row.state===next&&row.expires_at>new Date())return {accepted:true,idempotent:true};
      if(!canAcknowledge({currentState:row.state,nextState:next,approvalRequired:row.approval_required,
        fullAccessEnabled:row.full_access_enabled,approved:b.approved===true}))return {conflict:true};
      let updated;
      if(next==="awaiting_approval"){
        updated=await tx`UPDATE phone_bridge.requests SET state='awaiting_approval',lease_expires_at=NULL
          WHERE id=${requestId}::uuid AND device_id=${id} AND state='delivered' AND approval_required=true
            AND lease_expires_at>now() AND expires_at>now()
            AND EXISTS(SELECT 1 FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true AND full_access_enabled=false)
          RETURNING id,client_id`;
      }else if(row.state==="delivered"){
        updated=await tx`UPDATE phone_bridge.requests SET state='executing',lease_expires_at=NULL
          WHERE id=${requestId}::uuid AND device_id=${id} AND state='delivered' AND approval_required=false
            AND lease_expires_at>now() AND expires_at>now()
            AND EXISTS(SELECT 1 FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true AND full_access_enabled=true)
          RETURNING id,client_id`;
      }else{
        updated=await tx`UPDATE phone_bridge.requests SET state='executing',lease_expires_at=NULL
          WHERE id=${requestId}::uuid AND device_id=${id} AND state='awaiting_approval'
            AND approval_required=true AND expires_at>now() RETURNING id,client_id`;
      }
      if(!updated.length)return {conflict:true};
      await tx`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
        VALUES(${id},${updated[0].client_id},'phone',${next==='awaiting_approval'?'approval_pending':'approval_granted'},${requestId},${next})`;
      return {accepted:true};
    });
    if(outcome.conflict)return send(res,409,{error:"Request is not eligible for this transition; approval or Full Access is required"});
    return send(res,200,{accepted:true,state:next,idempotent:outcome.idempotent===true});
  }catch{return send(res,503,{error:"Acknowledgement service unavailable"});}
};
