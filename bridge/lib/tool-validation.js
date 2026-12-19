const UUID_PATTERN=/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const ROOT_ID_PATTERN=/^[A-Za-z0-9._-]{1,64}$/;
function object(value){if(!value||typeof value!=="object"||Array.isArray(value))throw new Error("Arguments must be an object.");return value;}
function keys(value,allowed){for(const key of Object.keys(value))if(!allowed.includes(key))throw new Error(`Unknown argument: ${key}`);}
function rootPath(value){
 if(value.treeId!==undefined||value.documentId!==undefined)throw new Error("Do not mix app roots and SAF tree arguments.");
 if(typeof value.rootId!=="string"||!ROOT_ID_PATTERN.test(value.rootId))throw new Error("A valid rootId is required.");
 if(typeof value.relativePath!=="string"||value.relativePath.length>2048)throw new Error("relativePath must be a string up to 2048 characters.");
 if(value.relativePath.startsWith("/")||value.relativePath.includes("\\")||value.relativePath.split("/").some(part=>part===".."||part==="."))throw new Error("relativePath must remain relative to the selected root.");
}
const BATCHABLE_DEVICE_TOOLS = new Set([
 "phone_status","phone_list","phone_search","phone_stat","phone_read",
 "phone_storage_info","phone_battery","phone_network_info","phone_app_list","phone_device_info",
 "phone_media_list","phone_recent_files","phone_screen_info","phone_system_info",
 "phone_write_file","phone_append_file","phone_create_directory","phone_copy_file","phone_rename_file","phone_move_file",
 "phone_file_exists","phone_file_hash","phone_compare_files","phone_edit_file","phone_replace_text","phone_insert_text",
 "phone_read_file_range","phone_batch_stat","phone_file_preview","phone_folder_size","phone_generate_directory_tree",
 "phone_validate_json","phone_patch_json","phone_compress_files","phone_extract_archive",
 "phone_get_permissions","phone_connection_info","phone_performance_info","phone_directory_changes"
]);
function safeRelativePath(value,label){
 if(typeof value!=="string"||!value||value.length>2048||value.startsWith("/")||value.includes("\\")||value.split("/").some(x=>x===""||x==="."||x===".."))throw new Error(label+" must be a safe relative path.");
 return value;
}
function safTree(value,documentRequired){
 if(value.rootId!==undefined||value.relativePath!==undefined)throw new Error("Do not mix app roots and SAF tree arguments.");
 if(typeof value.treeId!=="string"||!value.treeId.trim()||value.treeId.length>2048)throw new Error("A valid granted treeId is required.");
 if(documentRequired&&(typeof value.documentId!=="string"||!value.documentId.trim()||value.documentId.length>4096))throw new Error("A valid documentId is required.");
 if(!documentRequired&&value.documentId!==undefined&&(typeof value.documentId!=="string"||value.documentId.length>4096))throw new Error("documentId must be a string up to 4096 characters.");
}
function validateToolArguments(name,args){
 const a=object(args);
 if(name==="phone_create_pairing_code"||name==="phone_status"||name==="phone_list_mcp_clients"){keys(a,[]);return a;}
 if(name==="phone_create_mcp_client"){
  keys(a,["name"]);
  if(typeof a.name!=="string"||!a.name.trim()||a.name.trim().length>48||!/^[A-Za-z0-9][A-Za-z0-9 _.-]{0,47}$/.test(a.name.trim()))throw new Error("name must be 1-48 safe letters, numbers, spaces, dots, underscores, or dashes.");
  return {name:a.name.trim()};
 }
 if(name==="phone_revoke_mcp_client"){
  keys(a,["clientId"]);
  if(typeof a.clientId!=="string"||!UUID_PATTERN.test(a.clientId))throw new Error("clientId must be a valid UUID.");
  return a;
 }
 if(name==="phone_request_status"){
  keys(a,["requestId"]);
  if(typeof a.requestId!=="string"||!UUID_PATTERN.test(a.requestId))throw new Error("requestId must be a valid UUID.");
  return a;
 }
 if(name==="phone_list"||name==="phone_stat"||name==="phone_read"||name==="phone_read_file_range"){
  keys(a,["rootId","relativePath","treeId","documentId","offset","length"]);
  const hasApp=a.rootId!==undefined||a.relativePath!==undefined,hasSaf=a.treeId!==undefined||a.documentId!==undefined;
  if(hasApp===hasSaf)throw new Error("Provide exactly one storage root or granted SAF tree.");
  if(hasApp)rootPath(a);else safTree(a,name!=="phone_list");
  if(name==="phone_read"||name==="phone_read_file_range"){
   if(!Number.isSafeInteger(a.length)||a.length<1||a.length>1048576)throw new Error("length must be between 1 and 1 MiB.");
   if(a.offset!==undefined&&(!Number.isSafeInteger(a.offset)||a.offset<0))throw new Error("offset must be a non-negative safe integer.");
  }else if(a.offset!==undefined||a.length!==undefined)throw new Error("offset and length are only valid for phone_read.");
  return a;
 }
 const fileTools=new Set(["phone_write_file","phone_append_file","phone_create_directory"]);
 if(fileTools.has(name)){
  keys(a,["rootId","relativePath","contentBase64","overwrite"]);
  if(typeof a.rootId!=="string"||!ROOT_ID_PATTERN.test(a.rootId))throw new Error("A valid rootId is required.");
  if(typeof a.relativePath!=="string"||!a.relativePath||a.relativePath.length>2048||a.relativePath.startsWith("/")||a.relativePath.includes("\\")||a.relativePath.split("/").some(x=>x===".."||x==="."))throw new Error("relativePath must be a safe relative path.");
  if(name!=="phone_create_directory"){
   if(typeof a.contentBase64!=="string"||a.contentBase64.length>1400000||!/^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/.test(a.contentBase64))throw new Error("contentBase64 must be valid Base64 up to 1 MiB.");
  } else if(a.contentBase64!==undefined)throw new Error("contentBase64 is not valid for directory creation.");
  if(a.overwrite!==undefined&&(typeof a.overwrite!=="boolean"||name!=="phone_write_file"))throw new Error("overwrite is only supported as a boolean for phone_write_file.");
  return a;
 }
 if(name==="phone_copy_file"||name==="phone_rename_file"||name==="phone_move_file"){
  keys(a,["rootId","sourcePath","targetPath","overwrite"]);
  if(typeof a.rootId!=="string"||!ROOT_ID_PATTERN.test(a.rootId))throw new Error("A valid rootId is required.");
  for(const key of ["sourcePath","targetPath"]){const v=a[key];if(typeof v!=="string"||!v||v.length>2048||v.startsWith("/")||v.includes("\\")||v.split("/").some(x=>x===".."||x==="."))throw new Error(key+" must be a safe relative path.");}
  if(a.overwrite!==undefined&&(typeof a.overwrite!=="boolean"||name!=="phone_copy_file"))throw new Error("overwrite is only supported as a boolean for phone_copy_file.");
  return a;
 }
 if(name==="phone_multi_execution"){
  keys(a,["operations","stopOnError"]);
  if(!Array.isArray(a.operations)||a.operations.length<1||a.operations.length>5)throw new Error("operations must contain 1 to 5 items.");
  if(a.stopOnError!==undefined&&typeof a.stopOnError!=="boolean")throw new Error("stopOnError must be a boolean.");
  for(const item of a.operations){
   if(!item||typeof item!=="object"||Array.isArray(item))throw new Error("Each batch item must be an object.");
   keys(item,["tool","arguments"]);
   if(typeof item.tool!=="string"||!BATCHABLE_DEVICE_TOOLS.has(item.tool))throw new Error("Batch contains an unsupported or server-only tool.");
   if(!item.arguments||typeof item.arguments!=="object"||Array.isArray(item.arguments))throw new Error("Each batch item requires an arguments object.");
   validateToolArguments(item.tool,item.arguments);
  }
  return a;
 }
 if(name==="phone_get_logs"||name==="phone_get_pending_requests"){
  keys(a,["limit"]);
  if(a.limit!==undefined&&(!Number.isSafeInteger(a.limit)||a.limit<1||a.limit>100))throw new Error("limit must be between 1 and 100.");
  return a;
 }
 if(name==="phone_get_permissions"||name==="phone_connection_info"||name==="phone_performance_info"){
  keys(a,[]); return a;
 }
 if(name==="phone_directory_changes"){
  keys(a,["rootId","relativePath","maxDepth","maxEntries"]);
  if(typeof a.rootId!=="string"||!ROOT_ID_PATTERN.test(a.rootId))throw new Error("A valid rootId is required.");
  if(a.relativePath!==undefined)rootPath(a);
  if(a.maxDepth!==undefined&&(!Number.isSafeInteger(a.maxDepth)||a.maxDepth<0||a.maxDepth>8))throw new Error("maxDepth must be between 0 and 8.");
  if(a.maxEntries!==undefined&&(!Number.isSafeInteger(a.maxEntries)||a.maxEntries<1||a.maxEntries>500))throw new Error("maxEntries must be between 1 and 500.");
  return a;
 }
 if(name==="phone_validate_json"){
  keys(a,["rootId","relativePath"]); rootPath(a); return a;
 }
 if(name==="phone_patch_json"){
  keys(a,["rootId","relativePath","patchJson"]); rootPath(a);
  if(typeof a.patchJson!=="string"||a.patchJson.length<2||a.patchJson.length>65536)throw new Error("patchJson must be a JSON object string up to 64 KiB.");
  return a;
 }
 if(name==="phone_compress_files"){
  keys(a,["rootId","paths","archivePath"]);
  if(typeof a.rootId!=="string"||!ROOT_ID_PATTERN.test(a.rootId))throw new Error("A valid rootId is required.");
  safeRelativePath(a.archivePath,"archivePath");
  if(!Array.isArray(a.paths)||a.paths.length<1||a.paths.length>50)throw new Error("paths must contain 1 to 50 source files.");
  const seen=new Set(); for(const path of a.paths){safeRelativePath(path,"Each source path");if(seen.has(path))throw new Error("Duplicate source paths are not allowed.");seen.add(path);}
  return a;
 }
 if(name==="phone_extract_archive"){
  keys(a,["rootId","archivePath","destinationPath"]);
  if(typeof a.rootId!=="string"||!ROOT_ID_PATTERN.test(a.rootId))throw new Error("A valid rootId is required.");
  safeRelativePath(a.archivePath,"archivePath"); safeRelativePath(a.destinationPath,"destinationPath");
  if(a.archivePath===a.destinationPath)throw new Error("Archive and destination paths must differ.");
  return a;
 }
 if(name==="phone_batch_stat"){
  keys(a,["rootId","paths"]);
  if(typeof a.rootId!=="string"||!ROOT_ID_PATTERN.test(a.rootId))throw new Error("A valid rootId is required.");
  if(!Array.isArray(a.paths)||a.paths.length<1||a.paths.length>50)throw new Error("paths must contain 1 to 50 relative paths.");
  for(const v of a.paths){if(typeof v!=="string"||!v||v.length>2048||v.startsWith("/")||v.includes("\\")||v.split("/").some(x=>x===".."||x==="."||x===""))throw new Error("Each path must be a safe relative path.");}
  return a;
 }
 if(name==="phone_file_preview"){
  keys(a,["rootId","relativePath"]); rootPath(a); return a;
 }
 if(name==="phone_folder_size"||name==="phone_generate_directory_tree"){
  keys(a,["rootId","relativePath","maxDepth","maxEntries"]);
  if(typeof a.rootId!=="string"||!ROOT_ID_PATTERN.test(a.rootId))throw new Error("A valid rootId is required.");
  if(a.relativePath!==undefined)rootPath(a);
  if(a.maxDepth!==undefined&&(!Number.isSafeInteger(a.maxDepth)||a.maxDepth<0||a.maxDepth>12))throw new Error("maxDepth must be between 0 and 12.");
  const maximum=name==="phone_folder_size"?2000:200;
  if(a.maxEntries!==undefined&&(!Number.isSafeInteger(a.maxEntries)||a.maxEntries<1||a.maxEntries>maximum))throw new Error("maxEntries is outside the supported bound.");
  return a;
 }
 if(name==="phone_file_exists"||name==="phone_file_hash"){
  keys(a,["rootId","relativePath"]); rootPath(a); return a;
 }
 if(name==="phone_compare_files"){
  keys(a,["rootId","pathA","pathB"]);
  if(typeof a.rootId!=="string"||!ROOT_ID_PATTERN.test(a.rootId))throw new Error("A valid rootId is required.");
  for(const key of ["pathA","pathB"]){const v=a[key];if(typeof v!=="string"||!v||v.length>2048||v.startsWith("/")||v.includes("\\")||v.split("/").some(x=>x===".."||x==="."||x===""))throw new Error(key+" must be a safe relative path.");}
  return a;
 }
 if(name==="phone_edit_file"){
  keys(a,["rootId","relativePath","contentBase64"]); rootPath(a);
  if(typeof a.contentBase64!=="string"||a.contentBase64.length>1400000||!/^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/.test(a.contentBase64))throw new Error("contentBase64 must be valid Base64 up to 1 MiB.");
  return a;
 }
 if(name==="phone_replace_text"){
  keys(a,["rootId","relativePath","find","replacement"]); rootPath(a);
  if(typeof a.find!=="string"||!a.find||a.find.length>65536||typeof a.replacement!=="string"||a.replacement.length>65536)throw new Error("find and replacement must be strings up to 65536 characters; find cannot be empty.");
  return a;
 }
 if(name==="phone_insert_text"){
  keys(a,["rootId","relativePath","offset","text"]); rootPath(a);
  if(!Number.isSafeInteger(a.offset)||a.offset<0||a.offset>1048576||typeof a.text!=="string"||a.text.length>65536)throw new Error("offset must be a non-negative integer and text must be at most 65536 characters.");
  return a;
 }
 const noArgDeviceTools=new Set(["phone_storage_info","phone_battery","phone_network_info","phone_device_info","phone_screen_info","phone_system_info"]);
 if(noArgDeviceTools.has(name)){keys(a,[]);return a;}
 if(name==="phone_app_list"||name==="phone_recent_files"){
  keys(a,["limit"]); if(a.limit!==undefined&&(!Number.isSafeInteger(a.limit)||a.limit<1||a.limit>100))throw new Error("limit must be between 1 and 100."); return a;
 }
 if(name==="phone_media_list"){
  keys(a,["mediaType","limit"]); if(a.mediaType!==undefined&&!['image','video','audio'].includes(a.mediaType))throw new Error("mediaType must be image, video, or audio.");
  if(a.limit!==undefined&&(!Number.isSafeInteger(a.limit)||a.limit<1||a.limit>100))throw new Error("limit must be between 1 and 100."); return a;
 }
 if(name==="phone_search"){
  keys(a,["rootId","treeId","query","maxDepth","maxResults"]);
  const hasRoot=a.rootId!==undefined,hasTree=a.treeId!==undefined;
  if(hasRoot===hasTree)throw new Error("Provide exactly one rootId or treeId.");
  if(hasRoot){if(typeof a.rootId!=="string"||!ROOT_ID_PATTERN.test(a.rootId))throw new Error("Invalid rootId.");}
  else if(typeof a.treeId!=="string"||!a.treeId.trim()||a.treeId.length>2048)throw new Error("Invalid granted treeId.");
  if(typeof a.query!=="string"||a.query.trim().length<1||a.query.length>128)throw new Error("query must contain 1 to 128 characters.");
  if(a.maxDepth!==undefined&&(!Number.isSafeInteger(a.maxDepth)||a.maxDepth<0||a.maxDepth>12))throw new Error("maxDepth must be between 0 and 12.");
  if(a.maxResults!==undefined&&(!Number.isSafeInteger(a.maxResults)||a.maxResults<1||a.maxResults>200))throw new Error("maxResults must be between 1 and 200.");
  return a;
 }
 throw new Error("Unknown tool.");
}
module.exports={validateToolArguments,UUID_PATTERN};
