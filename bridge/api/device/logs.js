const {getDb}=require("../../lib/db");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../../lib/security");
function send(res,status,body){res.statusCode=status;res.setHeader("content-type","application/json");res.setHeader("cache-control","no-store");res.end(JSON.stringify(body));}
module.exports=async function(req,res){
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  let b;try{b=typeof req.body==="string"?JSON.parse(req.body):req.body||{};}catch{return send(res,400,{error:"Invalid JSON"});}
  const limit=b.limit===undefined?50:b.limit;
  if(!Number.isInteger(limit)||limit<1||limit>100)return send(res,400,{error:"limit must be between 1 and 100"});
  const id=req.headers["x-phone-device-id"],token=bearer(req);
  if(!validDeviceId(id)||!token)return send(res,401,{error:"Unauthorized"});
  try{
    const sql=getDb(),d=await sql`SELECT token_hash FROM phone_bridge.devices WHERE device_id=${id} AND enabled=true LIMIT 1`;
    if(!d.length||!constantTimeEqual(d[0].token_hash,sha256(token)))return send(res,401,{error:"Unauthorized"});
    const rows=await sql`SELECT a.id,a.action,a.outcome,a.request_id,a.created_at,
        COALESCE(c.name,'MCP admin / legacy') AS client_name
      FROM phone_bridge.audit_log a
      LEFT JOIN phone_bridge.mcp_clients c ON c.id=a.client_id
      WHERE a.device_id=${id}
      ORDER BY a.id DESC LIMIT ${limit}`;
    return send(res,200,{logs:rows.map(row=>({
      id:row.id,action:row.action,outcome:row.outcome,requestId:row.request_id,
      createdAt:row.created_at,clientName:row.client_name
    }))});
  }catch{return send(res,503,{error:"Log service unavailable"});}
};
