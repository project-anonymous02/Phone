const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");

function send(res,status,body){
  res.statusCode=status;
  res.setHeader("content-type","application/json");
  res.setHeader("cache-control","no-store");
  res.end(JSON.stringify(body));
}

module.exports=async function(req,res){
  if(req.method!=="POST"){
    res.setHeader("allow","POST");
    return send(res,405,{error:"Method not allowed"});
  }
  let body;
  try{
    body=typeof req.body==="string"?JSON.parse(req.body):req.body||{};
  }catch{
    return send(res,400,{error:"Invalid JSON"});
  }
  if(typeof body.fullAccessEnabled!=="boolean"){
    return send(res,400,{error:"fullAccessEnabled must be a boolean"});
  }

  const deviceId=req.headers["x-phone-device-id"];
  const token=bearer(req);
  if(!validDeviceId(deviceId)||!token)return send(res,401,{error:"Unauthorized"});

  try{
    const sql=getDb();
    const devices=await sql`SELECT token_hash FROM phone_bridge.devices
      WHERE device_id=${deviceId} AND enabled=true LIMIT 1`;
    if(!devices.length||!constantTimeEqual(devices[0].token_hash,sha256(token))){
      return send(res,401,{error:"Unauthorized"});
    }

    const updated=await sql.begin(async tx=>{
      const rows=await tx`UPDATE phone_bridge.devices
        SET full_access_enabled=${body.fullAccessEnabled}
        WHERE device_id=${deviceId} AND enabled=true
        RETURNING full_access_enabled`;
      if(!rows.length)return null;
      await tx`INSERT INTO phone_bridge.audit_log(device_id,actor,action,outcome,metadata)
        VALUES(${deviceId},'phone','full_access_update',
          ${body.fullAccessEnabled?"enabled":"disabled"},
          ${tx.json({source:"android_device_settings"})})`;
      return rows[0];
    });
    if(!updated)return send(res,404,{error:"Paired device not found"});

    return send(res,200,{
      updated:true,
      fullAccessEnabled:Boolean(updated[0].full_access_enabled)
    });
  }catch{
    return send(res,503,{error:"Device settings service unavailable"});
  }
};
