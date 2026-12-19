const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");
function send(res,status,body){res.statusCode=status;res.setHeader("content-type","application/json");res.setHeader("cache-control","no-store");res.end(JSON.stringify(body));}
module.exports=async function(req,res){
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  const id=req.headers["x-phone-device-id"],token=bearer(req);
  if(!validDeviceId(id)||!token)return send(res,401,{error:"Unauthorized"});
  try{
    const sql=getDb(),d=await sql`SELECT token_hash FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true LIMIT 1`;
    if(!d.length||!constantTimeEqual(d[0].token_hash,sha256(token)))return send(res,401,{error:"Unauthorized"});
    await sql`UPDATE phone_bridge.devices SET last_seen_at=now() WHERE device_id=${id}`;
    const job=await sql.begin(async tx=>{
      const rows=await tx`SELECT id,tool_name,arguments,approval_required,created_at,expires_at
        FROM phone_bridge.requests WHERE device_id=${id} AND state='queued' AND expires_at>now()
        ORDER BY created_at ASC LIMIT 1 FOR UPDATE SKIP LOCKED`;
      if(!rows.length)return null;
      await tx`UPDATE phone_bridge.requests SET state='delivered' WHERE id=${rows[0].id}`;
      await tx`INSERT INTO phone_bridge.audit_log(device_id,actor,action,request_id,outcome) VALUES(${id},'phone','deliver',${rows[0].id},'delivered')`;
      return rows[0];
    });
    return send(res,200,{job});
  }catch{return send(res,503,{error:"Queue unavailable"});}
};
