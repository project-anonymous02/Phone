const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");
const {isAcknowledgementState,canStartExecution}=require("../../lib/request-policy");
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
    const outcome=await sql.begin(async tx=>{
      const current=await tx`SELECT id,state,approval_required,client_id FROM phone_bridge.requests
        WHERE id=${requestId}::uuid AND device_id=${id} AND expires_at>now()
        AND (state<>'delivered' OR lease_expires_at>now()) FOR UPDATE`;
      if(!current.length)return {accepted:false};
      const row=current[0];
      if(next==="awaiting_approval"){
        if(row.state!=="delivered")return {accepted:row.state==="awaiting_approval",idempotent:row.state==="awaiting_approval"};
        const changed=await tx`UPDATE phone_bridge.requests SET state='awaiting_approval',lease_expires_at=NULL
          WHERE id=${requestId}::uuid AND device_id=${id} AND state='delivered'
          RETURNING id,client_id`;
        if(!changed.length)return {accepted:false};
        await tx`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
          VALUES(${id},${changed[0].client_id},'phone','approval_pending',${requestId},'awaiting_approval')`;
        return {accepted:true};
      }
      if(row.state==="executing")return {accepted:true,idempotent:true};
      if(!canStartExecution(row.state,row.approval_required))return {accepted:false,approvalRequired:true};
      const changed=await tx`UPDATE phone_bridge.requests SET state='executing',lease_expires_at=NULL
        WHERE id=${requestId}::uuid AND device_id=${id} AND state=${row.state} RETURNING id,client_id`;
      if(!changed.length)return {accepted:false};
      await tx`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
        VALUES(${id},${changed[0].client_id},'phone','approval_granted',${requestId},'executing')`;
      return {accepted:true};
    });
    if(!outcome.accepted)return send(res,409,{error:outcome.approvalRequired?"Approval is required before execution":"Request is no longer active for this device"});
    return send(res,200,{accepted:true,state:next,idempotent:Boolean(outcome.idempotent)});
  }catch{return send(res,503,{error:"Acknowledgement service unavailable"});}
};
