const { randomBytes, randomUUID } = require("node:crypto");
const { getDb } = require("../lib/db");
const { sha256, constantTimeEqual, bearer } = require("../lib/security");
const { validateToolArguments } = require("../lib/tool-validation");
const { readMcpPairingCode } = require("../lib/mcp-capability");
const { buildQueuedRequestResponse } = require("../lib/request-policy");
const MAX_BODY = 64 * 1024;
const publicTools = [
  { name:"phone_create_pairing_code", description:"Create a one-time 5-minute pairing code. Enter it in the Phone app, then append it to the MCP URL as ?pairing_code=CODE.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_status", description:"Request status from the paired Android phone.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_list", description:"List a directory inside an app-accessible root or explicitly granted SAF tree.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",maxLength:2048},treeId:{type:"string"},documentId:{type:"string"}},additionalProperties:false} },
  { name:"phone_search", description:"Search file names inside an approved root or granted SAF tree.", inputSchema:{type:"object",properties:{rootId:{type:"string"},treeId:{type:"string"},query:{type:"string",minLength:1,maxLength:128},maxDepth:{type:"integer",minimum:0,maximum:12},maxResults:{type:"integer",minimum:1,maximum:200}},required:["query"],additionalProperties:false} },
  { name:"phone_stat", description:"Read metadata for an item inside an approved root or granted SAF tree.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",maxLength:2048},treeId:{type:"string"},documentId:{type:"string"}},additionalProperties:false} },
  { name:"phone_read", description:"Read at most 1 MiB from a file in an approved root or granted SAF tree. The returned bytes are Base64 encoded.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",maxLength:2048},treeId:{type:"string"},documentId:{type:"string"},offset:{type:"integer",minimum:0},length:{type:"integer",minimum:1,maximum:1048576}},required:["length"],additionalProperties:false} },
  { name:"phone_storage_info", description:"Return storage roots and available/total capacity visible to Phone.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_battery", description:"Return battery level, charging state, and temperature metadata.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_network_info", description:"Return active network connectivity and transport types without credentials or SSIDs.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_app_list", description:"List a bounded set of installed apps visible under Android package-visibility rules.", inputSchema:{type:"object",properties:{limit:{type:"integer",minimum:1,maximum:100}},additionalProperties:false} },
  { name:"phone_device_info", description:"Return device model, manufacturer, Android release, SDK, and security patch metadata.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_media_list", description:"List recent indexed media metadata for one media type. Requires the relevant Android media permission.", inputSchema:{type:"object",properties:{mediaType:{type:"string",enum:["image","video","audio"]},limit:{type:"integer",minimum:1,maximum:100}},additionalProperties:false} },
  { name:"phone_recent_files", description:"List recent indexed media/file metadata visible through MediaStore. Results are permission- and index-limited.", inputSchema:{type:"object",properties:{limit:{type:"integer",minimum:1,maximum:100}},additionalProperties:false} },
  { name:"phone_screen_info", description:"Return display dimensions and density metadata.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_system_info", description:"Return uptime, approximate memory availability, locale, and time zone.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_read_file_range", description:"Read a bounded byte range from an approved app root or granted SAF tree; bytes are Base64 encoded.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",maxLength:2048},treeId:{type:"string"},documentId:{type:"string"},offset:{type:"integer",minimum:0},length:{type:"integer",minimum:1,maximum:1048576}},required:["length"],additionalProperties:false} },
  { name:"phone_batch_stat", description:"Read metadata for up to 50 paths in one approved filesystem root.", inputSchema:{type:"object",properties:{rootId:{type:"string"},paths:{type:"array",minItems:1,maxItems:50,items:{type:"string",minLength:1,maxLength:2048}}},required:["rootId","paths"],additionalProperties:false} },
  { name:"phone_file_preview", description:"Preview the first 8 KiB of a readable UTF-8 text file up to 1 MiB; binary files are rejected.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",minLength:1,maxLength:2048}},required:["rootId","relativePath"],additionalProperties:false} },
  { name:"phone_folder_size", description:"Calculate folder size with bounded depth and entry count; symlinks are skipped.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",maxLength:2048},maxDepth:{type:"integer",minimum:0,maximum:12},maxEntries:{type:"integer",minimum:1,maximum:2000}},required:["rootId"],additionalProperties:false} },
  { name:"phone_generate_directory_tree", description:"Generate a bounded directory tree with file sizes; symlinks are skipped.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",maxLength:2048},maxDepth:{type:"integer",minimum:0,maximum:12},maxEntries:{type:"integer",minimum:1,maximum:200}},required:["rootId"],additionalProperties:false} },
  { name:"phone_get_permissions", description:"Report Android runtime permissions, all-files access, notification permission, and counts of persisted SAF grants without exposing URI values.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_connection_info", description:"Report pairing presence and network connectivity without returning device credentials.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_performance_info", description:"Report bounded system/app memory, heap, processor, uptime, and process CPU metrics.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_directory_changes", description:"Compare bounded directory metadata snapshots since the previous call; tracks names, sizes, and modification times only.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",maxLength:2048},maxDepth:{type:"integer",minimum:0,maximum:8},maxEntries:{type:"integer",minimum:1,maximum:500}},required:["rootId"],additionalProperties:false} },
  { name:"phone_validate_json", description:"Validate a UTF-8 JSON document using strict JSON token parsing and report its top-level type.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",minLength:1,maxLength:2048}},required:["rootId","relativePath"],additionalProperties:false} },
  { name:"phone_file_exists", description:"Check whether a path exists inside an approved filesystem root.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",minLength:1,maxLength:2048}},required:["rootId","relativePath"],additionalProperties:false} },
  { name:"phone_file_hash", description:"Compute a SHA-256 hash for a readable file up to 1 MiB in an approved filesystem root.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",minLength:1,maxLength:2048}},required:["rootId","relativePath"],additionalProperties:false} },
  { name:"phone_compare_files", description:"Compare two readable files up to 1 MiB each within the same approved filesystem root.", inputSchema:{type:"object",properties:{rootId:{type:"string"},pathA:{type:"string",minLength:1,maxLength:2048},pathB:{type:"string",minLength:1,maxLength:2048}},required:["rootId","pathA","pathB"],additionalProperties:false} },
  { name:"phone_request_status", description:"Check the state/result of a request created with this MCP client credential.", inputSchema:{type:"object",properties:{requestId:{type:"string",minLength:36,maxLength:36}},required:["requestId"],additionalProperties:false} }
];
const authenticatedTools = [
  { name:"phone_multi_execution", description:"Run 1-5 supported device operations sequentially under one parent approval. Nested batches and server-only tools are rejected; stops on error by default and returns partial results.", inputSchema:{type:"object",properties:{operations:{type:"array",minItems:1,maxItems:5,items:{type:"object",properties:{tool:{type:"string"},arguments:{type:"object"}},required:["tool","arguments"],additionalProperties:false}},stopOnError:{type:"boolean"}},required:["operations"],additionalProperties:false} },
  { name:"phone_get_logs", description:"Read recent audit events for this authenticated MCP provider; admin sees all providers. Anonymous clients are denied.", inputSchema:{type:"object",properties:{limit:{type:"integer",minimum:1,maximum:100}},additionalProperties:false} },
  { name:"phone_get_pending_requests", description:"List pending requests belonging only to this authenticated provider; admin sees all providers. Anonymous clients are denied.", inputSchema:{type:"object",properties:{limit:{type:"integer",minimum:1,maximum:100}},additionalProperties:false} },
  { name:"phone_write_file", description:"Create a file or replace an existing file only when overwrite=true. Writes are limited to an approved app-accessible storage root and 1 MiB.", inputSchema:{type:"object",properties:{rootId:{type:"string",minLength:1,maxLength:64},relativePath:{type:"string",minLength:1,maxLength:2048},contentBase64:{type:"string",maxLength:1400000},overwrite:{type:"boolean"}},required:["rootId","relativePath","contentBase64"],additionalProperties:false} },
  { name:"phone_append_file", description:"Append up to 1 MiB to an existing file in an approved app-accessible storage root; resulting file is capped at 1 MiB.", inputSchema:{type:"object",properties:{rootId:{type:"string",minLength:1,maxLength:64},relativePath:{type:"string",minLength:1,maxLength:2048},contentBase64:{type:"string",maxLength:1400000}},required:["rootId","relativePath","contentBase64"],additionalProperties:false} },
  { name:"phone_create_directory", description:"Create one directory beneath an existing directory in an approved app-accessible storage root.", inputSchema:{type:"object",properties:{rootId:{type:"string",minLength:1,maxLength:64},relativePath:{type:"string",minLength:1,maxLength:2048}},required:["rootId","relativePath"],additionalProperties:false} },
  { name:"phone_copy_file", description:"Copy a file up to 1 MiB within the same approved storage root. Existing targets require overwrite=true.", inputSchema:{type:"object",properties:{rootId:{type:"string",minLength:1,maxLength:64},sourcePath:{type:"string",minLength:1,maxLength:2048},targetPath:{type:"string",minLength:1,maxLength:2048},overwrite:{type:"boolean"}},required:["rootId","sourcePath","targetPath"],additionalProperties:false} },
  { name:"phone_rename_file", description:"Rename or move an item within the same approved storage root. Existing targets are never overwritten.", inputSchema:{type:"object",properties:{rootId:{type:"string",minLength:1,maxLength:64},sourcePath:{type:"string",minLength:1,maxLength:2048},targetPath:{type:"string",minLength:1,maxLength:2048}},required:["rootId","sourcePath","targetPath"],additionalProperties:false} },
  { name:"phone_move_file", description:"Move a file or directory to another relative path within the same approved filesystem root. Existing targets are never overwritten.", inputSchema:{type:"object",properties:{rootId:{type:"string",minLength:1,maxLength:64},sourcePath:{type:"string",minLength:1,maxLength:2048},targetPath:{type:"string",minLength:1,maxLength:2048}},required:["rootId","sourcePath","targetPath"],additionalProperties:false} },
  { name:"phone_patch_json", description:"Merge top-level fields from a JSON object into an existing JSON object file up to 1 MiB; null values are stored, not deleted.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",minLength:1,maxLength:2048},patchJson:{type:"string",minLength:2,maxLength:65536}},required:["rootId","relativePath","patchJson"],additionalProperties:false} },
  { name:"phone_compress_files", description:"Create a ZIP from 1-50 regular files in one approved root; each file is at most 1 MiB and total input/output is capped at 10 MiB.", inputSchema:{type:"object",properties:{rootId:{type:"string"},paths:{type:"array",minItems:1,maxItems:50,items:{type:"string",minLength:1,maxLength:2048}},archivePath:{type:"string",minLength:1,maxLength:2048}},required:["rootId","paths","archivePath"],additionalProperties:false} },
  { name:"phone_extract_archive", description:"Extract a ZIP into a new directory using Zip Slip protection, 100-entry, 1 MiB-per-file, and 10 MiB expanded-size limits; existing destinations are never overwritten.", inputSchema:{type:"object",properties:{rootId:{type:"string"},archivePath:{type:"string",minLength:1,maxLength:2048},destinationPath:{type:"string",minLength:1,maxLength:2048}},required:["rootId","archivePath","destinationPath"],additionalProperties:false} },
  { name:"phone_edit_file", description:"Replace the complete contents of an existing file up to 1 MiB in an approved filesystem root.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",minLength:1,maxLength:2048},contentBase64:{type:"string",maxLength:1400000}},required:["rootId","relativePath","contentBase64"],additionalProperties:false} },
  { name:"phone_replace_text", description:"Replace every exact text match in a UTF-8 file up to 1 MiB; empty search strings are rejected.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",minLength:1,maxLength:2048},find:{type:"string",minLength:1,maxLength:65536},replacement:{type:"string",maxLength:65536}},required:["rootId","relativePath","find","replacement"],additionalProperties:false} },
  { name:"phone_insert_text", description:"Insert UTF-8 text at a Unicode code-point offset in an existing file up to 1 MiB.", inputSchema:{type:"object",properties:{rootId:{type:"string"},relativePath:{type:"string",minLength:1,maxLength:2048},offset:{type:"integer",minimum:0,maximum:1048576},text:{type:"string",maxLength:65536}},required:["rootId","relativePath","offset","text"],additionalProperties:false} },
];
const adminTools = [
  { name:"phone_create_mcp_client", description:"Create a named provider credential. The token is returned once; save it in that provider's MCP configuration. Admin credential required.", inputSchema:{type:"object",properties:{name:{type:"string",minLength:1,maxLength:48}},required:["name"],additionalProperties:false} },
  { name:"phone_list_mcp_clients", description:"List provider credentials without exposing token values. Admin credential required.", inputSchema:{type:"object",properties:{},additionalProperties:false} },
  { name:"phone_revoke_mcp_client", description:"Revoke a provider credential by clientId. Admin credential required.", inputSchema:{type:"object",properties:{clientId:{type:"string",minLength:36,maxLength:36}},required:["clientId"],additionalProperties:false} }
];
const mutatingOperations = new Set(["phone_write_file","phone_append_file","phone_create_directory","phone_copy_file","phone_rename_file","phone_move_file","phone_edit_file","phone_replace_text","phone_insert_text","phone_patch_json","phone_compress_files","phone_extract_archive","phone_multi_execution"]);
const operations = new Set(["phone_status","phone_list","phone_search","phone_stat","phone_read","phone_storage_info","phone_battery","phone_network_info","phone_app_list","phone_device_info","phone_media_list","phone_recent_files","phone_screen_info","phone_system_info","phone_file_exists","phone_file_hash","phone_compare_files","phone_read_file_range","phone_batch_stat","phone_file_preview","phone_folder_size","phone_generate_directory_tree","phone_validate_json","phone_multi_execution","phone_get_permissions","phone_connection_info","phone_performance_info","phone_directory_changes",...mutatingOperations]);
function send(res,status,body) { res.statusCode=status; res.setHeader("content-type","application/json; charset=utf-8"); res.setHeader("cache-control","no-store"); res.end(JSON.stringify(body)); }
function rpcError(id,code,message) { return {jsonrpc:"2.0",id:id??null,error:{code,message}}; }
async function authenticateMcp(req) {
  const pairing = readMcpPairingCode(req);
  if (pairing.present) {
    if (!pairing.code) return null;
    const sql = getDb(), hash = sha256(pairing.code);
    const rows = await sql`SELECT device_id FROM phone_bridge.devices
      WHERE enabled=true AND mcp_secret_hash=${hash} LIMIT 1`;
    if (!rows.length) return null;
    return {admin:false,anonymous:false,id:null,name:"Paired Phone URL",capability:true};
  }
  const supplied=bearer(req),master=process.env.MCP_ACCESS_TOKEN;
  if(!supplied)return {admin:false,anonymous:true,id:null,name:"Unpaired MCP setup"};
  if(!master)return null;
  if(constantTimeEqual(master,supplied))return {admin:true,anonymous:false,id:null,name:"MCP admin"};
  const sql=getDb(),hash=sha256(supplied);
  const rows=await sql`SELECT id,name FROM phone_bridge.mcp_clients
    WHERE token_hash=${hash} AND revoked_at IS NULL LIMIT 1`;
  if(!rows.length)return null;
  await sql`UPDATE phone_bridge.mcp_clients SET last_seen_at=now() WHERE id=${rows[0].id}`;
  return {admin:false,anonymous:false,id:rows[0].id,name:rows[0].name};
}
async function toolCall(name,args,client) {
  const sql=getDb();
  if(name==="phone_create_pairing_code"){
    if(!client.admin&&!client.anonymous)throw new Error("Admin credential required.");
    validateToolArguments(name,args);
    const code=randomBytes(10).toString("hex").toUpperCase(),expires=new Date(Date.now()+300000);
    if(client.anonymous){
      await sql.begin(async tx=>{
        await tx`SELECT pg_advisory_xact_lock(73194121)`;
        const active=await tx`SELECT device_id FROM phone_bridge.devices WHERE enabled=true LIMIT 1`;
        if(active.length)throw new Error("A phone is already paired. Public pairing-code creation is disabled.");
        const recent=await tx`SELECT count(*)::int AS count FROM phone_bridge.pairing_codes WHERE created_at>now()-interval '10 minutes'`;
        if(Number(recent[0].count)>=5)throw new Error("Pairing-code limit reached. Try again in a few minutes.");
        await tx`INSERT INTO phone_bridge.pairing_codes(code_hash,expires_at) VALUES(${sha256(code)},${expires})`;
      });
    } else {
      await sql`INSERT INTO phone_bridge.pairing_codes(code_hash,expires_at) VALUES(${sha256(code)},${expires})`;
    }
    const mcpBaseUrl = "https://phone-bridge-anonymousssssss.vercel.app/api/mcp";
    return {code,mcpUrl:`${mcpBaseUrl}?pairing_code=${code}`,expiresAt:expires.toISOString(),oneTime:true,
      instruction:"Enter this code in the Phone app. After pairing, configure ChatGPT with mcpUrl and Authentication: None. The code is consumed for pairing and then acts as the URL capability until the device is unpaired or the capability is rotated." ,capabilityActiveAfterPairing:true};
  }
  if(client.anonymous)throw new Error("A valid pairing code in the MCP URL is required. Pair this phone first.");
  if(name==="phone_create_mcp_client"){
    if(!client.admin)throw new Error("Admin credential required.");
    const a=validateToolArguments(name,args),providerName=a.name.trim();
    const token=randomBytes(32).toString("base64url");
    const rows=await sql`INSERT INTO phone_bridge.mcp_clients(name,token_hash)
      VALUES(${providerName},${sha256(token)}) RETURNING id,name,created_at`;
    return {clientId:rows[0].id,name:rows[0].name,token,createdAt:rows[0].created_at,
      warning:"Token is shown once. Store it in this provider's MCP configuration; it cannot be retrieved later."};
  }
  if(name==="phone_list_mcp_clients"){
    if(!client.admin)throw new Error("Admin credential required.");
    validateToolArguments(name,args);
    return await sql`SELECT id AS "clientId",name,created_at AS "createdAt",
      last_seen_at AS "lastSeenAt",revoked_at AS "revokedAt"
      FROM phone_bridge.mcp_clients ORDER BY created_at DESC LIMIT 100`;
  }
  if(name==="phone_revoke_mcp_client"){
    if(!client.admin)throw new Error("Admin credential required.");
    const a=validateToolArguments(name,args);
    const rows=await sql`UPDATE phone_bridge.mcp_clients SET revoked_at=COALESCE(revoked_at,now())
      WHERE id=${a.clientId}::uuid RETURNING id,name,revoked_at`;
    if(!rows.length)throw new Error("MCP client not found.");
    return {clientId:rows[0].id,name:rows[0].name,revokedAt:rows[0].revoked_at};
  }
  if(name==="phone_request_status"){
    const a=validateToolArguments(name,args);
    if(client.admin){
      await sql`UPDATE phone_bridge.requests SET state='expired',lease_expires_at=NULL,
        error_message='Request expired before completion',completed_at=now()
        WHERE id=${a.requestId}::uuid AND state IN ('queued','delivered','awaiting_approval','executing')
          AND expires_at<=now()`;
      const rows=await sql`SELECT id,state,result,error_message,created_at,completed_at
        FROM phone_bridge.requests WHERE id=${a.requestId}::uuid LIMIT 1`;
      if(!rows.length)throw new Error("Request not found.");
      return rows[0];
    }
    if(client.id===null){
      await sql`UPDATE phone_bridge.requests SET state='expired',lease_expires_at=NULL,
        error_message='Request expired before completion',completed_at=now()
        WHERE id=${a.requestId}::uuid AND client_id IS NULL
          AND device_id=(SELECT device_id FROM phone_bridge.devices WHERE enabled=true ORDER BY paired_at DESC LIMIT 1)
          AND state IN ('queued','delivered','awaiting_approval','executing') AND expires_at<=now()`;
      const rows=await sql`SELECT id,state,result,error_message,created_at,completed_at
        FROM phone_bridge.requests WHERE id=${a.requestId}::uuid AND client_id IS NULL
        AND device_id=(SELECT device_id FROM phone_bridge.devices WHERE enabled=true ORDER BY paired_at DESC LIMIT 1) LIMIT 1`;
      if(!rows.length)throw new Error("Request not found for this unauthenticated MCP session.");
      return rows[0];
    }
    await sql`UPDATE phone_bridge.requests SET state='expired',lease_expires_at=NULL,
      error_message='Request expired before completion',completed_at=now()
      WHERE id=${a.requestId}::uuid AND client_id=${client.id}
        AND state IN ('queued','delivered','awaiting_approval','executing') AND expires_at<=now()`;
    const rows=await sql`SELECT id,state,result,error_message,created_at,completed_at
      FROM phone_bridge.requests WHERE id=${a.requestId}::uuid AND client_id=${client.id} LIMIT 1`;
    if(!rows.length)throw new Error("Request not found for this MCP client.");
    return rows[0];
  }
  if(name==="phone_get_logs"){
    if(client.anonymous)throw new Error("Authentication required to read audit logs.");
    const a=validateToolArguments(name,args),limit=a.limit??50;
    const rows=client.admin
      ? await sql`SELECT a.id,a.action,a.outcome,a.request_id,a.created_at,COALESCE(c.name,'MCP admin / legacy') AS client_name FROM phone_bridge.audit_log a LEFT JOIN phone_bridge.mcp_clients c ON c.id=a.client_id WHERE a.device_id=(SELECT device_id FROM phone_bridge.devices WHERE enabled=true ORDER BY paired_at DESC LIMIT 1) ORDER BY a.id DESC LIMIT ${limit}`
      : client.id===null
        ? await sql`SELECT a.id,a.action,a.outcome,a.request_id,a.created_at,'Paired Phone URL' AS client_name FROM phone_bridge.audit_log a WHERE a.client_id IS NULL
          AND a.device_id=(SELECT device_id FROM phone_bridge.devices WHERE enabled=true ORDER BY paired_at DESC LIMIT 1)
          ORDER BY a.id DESC LIMIT ${limit}`
        : await sql`SELECT a.id,a.action,a.outcome,a.request_id,a.created_at,c.name AS client_name FROM phone_bridge.audit_log a LEFT JOIN phone_bridge.mcp_clients c ON c.id=a.client_id WHERE a.client_id=${client.id} ORDER BY a.id DESC LIMIT ${limit}`;
    return {logs:rows.map(row=>({id:row.id,action:row.action,outcome:row.outcome,requestId:row.request_id,createdAt:row.created_at,clientName:row.client_name}))};
  }
  if(name==="phone_get_pending_requests"){
    if(client.anonymous)throw new Error("Authentication required to list pending requests.");
    const a=validateToolArguments(name,args),limit=a.limit??50;
    const rows=client.admin
      ? await sql`SELECT id,tool_name,state,created_at,expires_at,approval_required FROM phone_bridge.requests WHERE device_id=(SELECT device_id FROM phone_bridge.devices WHERE enabled=true ORDER BY paired_at DESC LIMIT 1) AND state IN ('queued','delivered','awaiting_approval','executing') AND expires_at>now() ORDER BY created_at DESC LIMIT ${limit}`
      : client.id===null
        ? await sql`SELECT id,tool_name,state,created_at,expires_at,approval_required FROM phone_bridge.requests WHERE device_id=(SELECT device_id FROM phone_bridge.devices WHERE enabled=true ORDER BY paired_at DESC LIMIT 1)
          AND client_id IS NULL AND state IN ('queued','delivered','awaiting_approval','executing') AND expires_at>now()
          ORDER BY created_at DESC LIMIT ${limit}`
        : await sql`SELECT id,tool_name,state,created_at,expires_at,approval_required FROM phone_bridge.requests WHERE client_id=${client.id} AND state IN ('queued','delivered','awaiting_approval','executing') AND expires_at>now() ORDER BY created_at DESC LIMIT ${limit}`;
    return {requests:rows};
  }
  if(mutatingOperations.has(name)&&client.anonymous)throw new Error("Authentication required for file modifications.");
  if(!operations.has(name))throw new Error("Unknown tool.");
  const a=validateToolArguments(name,args);
  const devices=await sql`SELECT device_id FROM phone_bridge.devices WHERE enabled=true ORDER BY paired_at DESC LIMIT 1`;
  if(!devices.length)throw new Error("No phone paired. Call phone_create_pairing_code with the admin credential first.");
  const id=randomUUID(),expiry=new Date(Date.now()+600000),deviceId=devices[0].device_id;
  const inserted = await sql`INSERT INTO phone_bridge.requests(id,device_id,client_id,tool_name,arguments,state,approval_required,expires_at,authenticated_provider)
    VALUES(${id},${deviceId},${client.id},${name},${sql.json(a)},'queued',true,${expiry},${!client.anonymous})
    RETURNING approval_required`;
  await sql`INSERT INTO phone_bridge.audit_log(device_id,client_id,actor,action,request_id,outcome)
    VALUES(${deviceId},${client.id},'mcp',${name},${id},'queued')`;
  return buildQueuedRequestResponse({
    requestId: id,
    provider: client.name,
    expiresAt: expiry.toISOString(),
    approvalRequired: inserted[0]?.approval_required
  });
}
module.exports = async function handler(req,res) {
  if(req.method!=="POST"){res.setHeader("allow","POST");return send(res,405,{error:"Method not allowed"});}
  let client;
  try{client=await authenticateMcp(req);}catch{return send(res,503,{error:"Authentication service unavailable"});}
  if(!client)return send(res,401,{error:"Unauthorized"});
  let raw;try{raw=typeof req.body==="string"?req.body:JSON.stringify(req.body??{});}catch{return send(res,400,{error:"Invalid body"});}
  if(Buffer.byteLength(raw)>MAX_BODY)return send(res,413,{error:"Body too large"});
  let m;try{m=JSON.parse(raw);}catch{return send(res,400,rpcError(null,-32700,"Parse error"));}
  if(!m||m.jsonrpc!=="2.0"||typeof m.method!=="string")return send(res,400,rpcError(m&&m.id,-32600,"Invalid Request"));
  if(m.method.startsWith("notifications/")){res.statusCode=202;return res.end();}
  if(m.method==="initialize")return send(res,200,{jsonrpc:"2.0",id:m.id,result:{protocolVersion:["2025-06-18","2025-03-26","2024-11-05"].includes(m.params&&m.params.protocolVersion)?m.params.protocolVersion:"2025-06-18",capabilities:{tools:{}},serverInfo:{name:"phone-bridge",version:"0.2.0"}}});
  if(m.method==="ping")return send(res,200,{jsonrpc:"2.0",id:m.id,result:{}});
  if(m.method==="tools/list")return send(res,200,{jsonrpc:"2.0",id:m.id,result:{tools:client.anonymous?[publicTools[0]]:[...authenticatedTools,...(client.admin?adminTools:[]),...publicTools]}});
  if(m.method==="tools/call"){
    const name=m.params&&m.params.name,args=m.params&&m.params.arguments||{};
    try{const result=await toolCall(name,args,client);return send(res,200,{jsonrpc:"2.0",id:m.id,result:{content:[{type:"text",text:JSON.stringify(result)}]}});}
    catch(e){return send(res,200,{jsonrpc:"2.0",id:m.id,result:{isError:true,content:[{type:"text",text:e.message||"Operation failed."}]}});}
  }
  return send(res,200,rpcError(m.id,-32601,"Method not found"));
};
