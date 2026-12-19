const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");
const {isTerminalResultState,canAcceptResult}=require("../../lib/request-policy");
const MAX_RESULT_BYTES=1_572_864;
function send(res,status,body){res.statusCode=status;res.setHeader("content-type","application/json");res.setHeader("cache-control","no-store");res.end(JSON.stringify(body));}
module.exports=async function(req,res){
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  let b;try{b=typeof req.body==="string"?JSON.parse(req.body):req.body||{};}catch{return send(res,400,{error:"Invalid JSON"});}
  if(Buffer.byteLength(JSON.stringify(b))>MAX_RESULT_BYTES)return send(res,413,{error:"Result too large"});
  const id=req.headers["x-phone-device-id"],token=bearer(req);
  if(!validDeviceId(id)||!token||!/^[0-9a-f-]{36}$/i.test(String(b.requestId||""))||!isTerminalResultState(b.state))return send(res,400,{error:"Invalid result payload"});
  try{
    const sql=getDb(),d=await sql`SELECT token_hash FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true LIMIT 1`;
    if(!d.length||!constantTimeEqual(d[0].token_hash,sha256(token)))return send(res,401,{error:"Unauthorized"});
    const result=b.result===undefined?null:b.result;
    const accepted=await sql.begin(async tx=>{
      const current=await tx`SELECT state,approval_required,expires_at FROM phone_bridge.requests
        WHERE id=${b.requestId}::uuid AND device_id=${id} FOR UPDATE`;
      if(!current.length||current[0].expires_at<=new Date())return null;
      if(!canAcceptResult({currentState:current[0].state,resultState:b.state,approvalRequired:current[0].approval_required}))return null;
      const rows=await tx`UPDATE phone_bridge.requests SET state=${b.state},result=${tx.json(result)},
        error_message=${b.state==="failed"?String(b.error||"Operation failed").slice(0,500):null},
        completed_at=now(),lease_expires_at=NULL
        WHERE id=${b.requestId}::uuid AND device_id=${id} AND state=${current[0].state} AND expires_at>now()
        RETURNING id,client_id`;
      if(!rows.length)return null;
      await tx`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome,metadata)
        VALUES(${id},${rows[0].client_id},'phone','complete',${b.requestId},${b.state},
          ${tx.json({resultBytes:Buffer.byteLength(JSON.stringify(result))})})`;
      return true;
    });
    if(!accepted)return send(res,409,{error:"Request is not in a state that permits this result"});
    return send(res,200,{accepted:true});
  }catch{return send(res,503,{error:"Result service unavailable"});}
};
