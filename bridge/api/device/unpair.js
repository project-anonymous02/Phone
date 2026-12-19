const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");
function send(res,status,body){res.statusCode=status;res.setHeader("content-type","application/json");res.setHeader("cache-control","no-store");res.end(JSON.stringify(body));}
module.exports=async function(req,res){
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  const id=req.headers["x-phone-device-id"],token=bearer(req);
  if(!validDeviceId(id)||!token)return send(res,401,{error:"Unauthorized"});
  try{
    const sql=getDb();
    const result=await sql.begin(async tx=>{
      const rows=await tx`SELECT token_hash FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true FOR UPDATE`;
      if(!rows.length||!constantTimeEqual(rows[0].token_hash,sha256(token)))return false;
      const expired=await tx`UPDATE phone_bridge.requests SET state='expired',lease_expires_at=NULL,
        error_message='Device was unpaired',completed_at=now()
        WHERE device_id=${id} AND state IN ('queued','delivered','awaiting_approval','executing')
        RETURNING id,client_id`;
      for(const row of expired) await tx`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
        VALUES(${id},${row.client_id},'phone','unpair_expire',${row.id},'expired')`;
      await tx`UPDATE phone_bridge.devices SET enabled=false,mcp_secret_hash=NULL,last_seen_at=now()
        WHERE device_id=${id}`;
      await tx`INSERT INTO phone_bridge.audit_log(device_id,actor,action,outcome)
        VALUES(${id},'phone','unpair','success')`;
      return true;
    });
    return result?send(res,200,{unpaired:true}):send(res,401,{error:"Device credentials are invalid or already unpaired."});
  }catch{return send(res,503,{error:"Unpair service unavailable"});}
};
