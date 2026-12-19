const { randomBytes, randomUUID } = require("node:crypto");
const { getDb } = require("../lib/db");
const { sha256, constantTimeEqual, bearer } = require("../lib/security");
const MAX_BODY = 64 * 1024;
const tools = [
  { name:"phone_create_pairing_code", description:"Create a one-time pairing code for the Phone app. Enter it in the app; MCP and device credentials remain separate.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_status", description:"Request status from the paired Android phone.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_list", description:"List a directory inside an app-accessible root or explicitly granted SAF tree.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string"},treeId:{type:"string"},documentId:{type:"string"}},additionalProperties:false} },
  { name:"phone_search", description:"Search file names inside an approved root or granted SAF tree.", inputSchema:{type:"object",properties:{rootId:{type:"string"},treeId:{type:"string"},query:{type:"string",minLength:1,maxLength:128},maxDepth:{type:"integer",minimum:0,maximum:12},maxResults:{type:"integer",minimum:1,maximum:200}},required:["query"],additionalProperties:false} },
  { name:"phone_stat", description:"Read metadata for an item inside an approved root or granted SAF tree.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string"},treeId:{type:"string"},documentId:{type:"string"}},additionalProperties:false} },
  { name:"phone_read", description:"Read at most 1 MiB from a file in an approved root or granted SAF tree.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string"},treeId:{type:"string"},documentId:{type:"string"},offset:{type:"integer",minimum:0},length:{type:"integer",minimum:1,maximum:1048576}},required:["length"],additionalProperties:false} },
  { name:"phone_request_status", description:"Check the state/result of a previously queued phone operation.", inputSchema:{type:"object",properties:{requestId:{type:"string",minLength:36,maxLength:36}},required:["requestId"],additionalProperties:false} }
];
const operations = new Set(["phone_status","phone_list","phone_search","phone_stat","phone_read"]);
function send(res,status,body) { res.statusCode=status; res.setHeader("content-type","application/json; charset=utf-8"); res.setHeader("cache-control","no-store"); res.end(JSON.stringify(body)); }
function rpcError(id,code,message) { return {jsonrpc:"2.0",id:id??null,error:{code,message}}; }
function validate(name,a) {
  if (!a || typeof a !== "object" || Array.isArray(a)) throw new Error("Arguments must be an object.");
  if (["phone_list","phone_stat","phone_read"].includes(name)) {
    const app = typeof a.rootId==="string" && typeof a.relativePath==="string";
    const saf = typeof a.treeId==="string" && typeof a.documentId==="string";
    if (!app && !saf) throw new Error("Provide rootId/relativePath or treeId/documentId.");
  }
  if (name==="phone_search" && (!String(a.query||"").trim() || (!a.rootId && !a.treeId))) throw new Error("Search requires query and an approved rootId or treeId.");
  if (name==="phone_read" && (!Number.isSafeInteger(a.length) || a.length<1 || a.length>1048576 || (a.offset!==undefined && (!Number.isSafeInteger(a.offset)||a.offset<0)))) throw new Error("Invalid bounded read window.");
  return a;
}
async function toolCall(name,args) {
  const sql=getDb();
  if (name==="phone_create_pairing_code") {
    const code=randomBytes(10).toString("hex").toUpperCase();
    const expires=new Date(Date.now()+300000);
    await sql`INSERT INTO phone_bridge.pairing_codes(code_hash,expires_at) VALUES (${sha256(code)},${expires})`;
    return {code,expiresAt:expires.toISOString(),oneTime:true};
  }
  if (name==="phone_request_status") {
    const rows=await sql`SELECT id,state,result,error_message,created_at,completed_at FROM phone_bridge.requests WHERE id=${args.requestId}::uuid LIMIT 1`;
    if (!rows.length) throw new Error("Request not found.");
    return rows[0];
  }
  if (!operations.has(name)) throw new Error("Unknown tool.");
  const a=validate(name,args);
  const devices=await sql`SELECT device_id FROM phone_bridge.devices WHERE enabled=true ORDER BY paired_at DESC LIMIT 1`;
  if (!devices.length) throw new Error("No phone paired. Call phone_create_pairing_code first.");
  const id=randomUUID(), expiry=new Date(Date.now()+600000), deviceId=devices[0].device_id;
  await sql`INSERT INTO phone_bridge.requests(id,device_id,tool_name,arguments,state,approval_required,expires_at)
    VALUES(${id},${deviceId},${name},${sql.json(a)},'queued',true,${expiry})`;
  await sql`INSERT INTO phone_bridge.audit_log(device_id,actor,action,request_id,outcome)
    VALUES(${deviceId},'mcp',${name},${id},'queued')`;
  return {requestId:id,state:"queued",approvalRequired:true,expiresAt:expiry.toISOString(),message:"Queued. Phone must receive and approve this operation. Check phone_request_status."};
}
module.exports = async function handler(req,res) {
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  const expected=process.env.MCP_ACCESS_TOKEN, supplied=bearer(req);
  if(!expected||!supplied||!constantTimeEqual(expected,supplied)) return send(res,401,{error:"Unauthorized"});
  let raw; try { raw=typeof req.body==="string"?req.body:JSON.stringify(req.body??{}); } catch { return send(res,400,{error:"Invalid body"}); }
  if(Buffer.byteLength(raw)>MAX_BODY) return send(res,413,{error:"Body too large"});
  let m; try {m=JSON.parse(raw);} catch {return send(res,400,rpcError(null,-32700,"Parse error"));}
  if(!m||m.jsonrpc!=="2.0"||typeof m.method!=="string") return send(res,400,rpcError(m&&m.id,-32600,"Invalid Request"));
  if(m.method.startsWith("notifications/")){res.statusCode=202;return res.end();}
  if(m.method==="initialize") return send(res,200,{jsonrpc:"2.0",id:m.id,result:{protocolVersion:["2025-03-26","2024-11-05"].includes(m.params&&m.params.protocolVersion)?m.params.protocolVersion:"2025-03-26",capabilities:{tools:{}},serverInfo:{name:"phone-bridge",version:"0.1.0"}}});
  if(m.method==="ping") return send(res,200,{jsonrpc:"2.0",id:m.id,result:{}});
  if(m.method==="tools/list") return send(res,200,{jsonrpc:"2.0",id:m.id,result:{tools}});
  if(m.method==="tools/call"){
    const name=m.params&&m.params.name,args=m.params&&m.params.arguments||{};
    try { const result=await toolCall(name,args); return send(res,200,{jsonrpc:"2.0",id:m.id,result:{content:[{type:"text",text:JSON.stringify(result)}]}}); }
    catch(e){return send(res,200,{jsonrpc:"2.0",id:m.id,result:{isError:true,content:[{type:"text",text:e.message||"Operation failed."}]}});}
  }
  return send(res,200,rpcError(m.id,-32601,"Method not found"));
};
