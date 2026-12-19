const { getDb }=require("../../lib/db");
const { sha256, validDeviceId }=require("../../lib/security");
function send(res,status,body){res.statusCode=status;res.setHeader("content-type","application/json");res.setHeader("cache-control","no-store");res.end(JSON.stringify(body));}
module.exports=async function(req,res){
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  let b;try{b=typeof req.body==="string"?JSON.parse(req.body):req.body||{};}catch{return send(res,400,{error:"Invalid JSON"});}
  if(Buffer.byteLength(JSON.stringify(b))>8192)return send(res,413,{error:"Body too large"});
  const {code,deviceId,deviceToken}=b;
  if(!/^[A-F0-9]{20}$/.test(String(code||"").toUpperCase())||!validDeviceId(deviceId)||typeof deviceToken!=="string"||deviceToken.length<40||deviceToken.length>256)return send(res,400,{error:"Invalid pairing payload"});
  try{
    const sql=getDb();
    const ok=await sql.begin(async tx=>{
      await tx`SELECT pg_advisory_xact_lock(73194121)`;
      const rows=await tx`SELECT id FROM phone_bridge.pairing_codes WHERE code_hash=${sha256(code.toUpperCase())} AND consumed_at IS NULL AND expires_at>now() FOR UPDATE`;
      if(!rows.length)return false;
      const active=await tx`SELECT device_id FROM phone_bridge.devices
        WHERE enabled=true AND device_id<>${deviceId} LIMIT 1`;
      if(active.length)return false;
      await tx`UPDATE phone_bridge.pairing_codes SET consumed_at=now() WHERE id=${rows[0].id}`;
      await tx`INSERT INTO phone_bridge.devices(device_id,token_hash,mcp_secret_hash,enabled,paired_at,last_seen_at)
        VALUES(${deviceId},${sha256(deviceToken)},${sha256(code.toUpperCase())},true,now(),now())
        ON CONFLICT(device_id) DO UPDATE SET token_hash=EXCLUDED.token_hash,mcp_secret_hash=EXCLUDED.mcp_secret_hash,
          enabled=true,full_access_enabled=false,paired_at=now(),last_seen_at=now()`;
      await tx`INSERT INTO phone_bridge.audit_log(device_id,actor,action,outcome) VALUES(${deviceId},'phone','pair','success')`;
      return true;
    });
    return ok?send(res,200,{paired:true,deviceId}):send(res,401,{error:"Pairing code invalid, expired, or already used."});
  }catch{return send(res,503,{error:"Pairing service unavailable"});}
};