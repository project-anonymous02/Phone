const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");
function send(res,status,body){res.statusCode=status;res.setHeader("content-type","application/json");res.setHeader("cache-control","no-store");res.end(JSON.stringify(body));}
module.exports=async function(req,res){
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  let body;try{body=typeof req.body==="string"?JSON.parse(req.body):req.body||{};}catch{return send(res,400,{error:"Invalid JSON"});}
  if(Buffer.byteLength(JSON.stringify(body))>2048||typeof body.fullAccessEnabled!=="boolean")return send(res,400,{error:"Invalid access mode"});
  const id=req.headers["x-phone-device-id"],token=bearer(req);
  if(!validDeviceId(id)||!token)return send(res,401,{error:"Unauthorized"});
  try{
    const sql=getDb(),device=await sql`SELECT token_hash FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true LIMIT 1`;
    if(!device.length||!constantTimeEqual(device[0].token_hash,sha256(token)))return send(res,401,{error:"Unauthorized"});
    const rows=await sql`UPDATE phone_bridge.devices SET full_access_enabled=${body.fullAccessEnabled},last_seen_at=now()
      WHERE device_id=${id} AND enabled=true RETURNING full_access_enabled`;
    if(!rows.length)return send(res,401,{error:"Unauthorized"});
    return send(res,200,{updated:true,fullAccessEnabled:rows[0].full_access_enabled});
  }catch{return send(res,503,{error:"Access mode service unavailable"});}
};
