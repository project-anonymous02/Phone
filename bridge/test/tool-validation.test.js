const test=require("node:test");
const assert=require("node:assert/strict");
const {validateToolArguments}=require("../lib/tool-validation");

test("accepts bounded app-root reads",()=>assert.deepEqual(validateToolArguments("phone_read",{rootId:"internal_files",relativePath:"notes/a.txt",offset:0,length:1024}),{rootId:"internal_files",relativePath:"notes/a.txt",offset:0,length:1024}));
test("accepts SAF root listing without documentId",()=>assert.deepEqual(validateToolArguments("phone_list",{treeId:"content://provider/tree/documents"}),{treeId:"content://provider/tree/documents"}));
test("rejects path traversal and mixed selectors",()=>{
 for(const relativePath of ["../secret","folder/../secret","/etc/passwd","folder\\secret"])assert.throws(()=>validateToolArguments("phone_list",{rootId:"internal_files",relativePath}));
 assert.throws(()=>validateToolArguments("phone_stat",{rootId:"internal_files",relativePath:"",treeId:"content://x/tree/y",documentId:"y"}));
});
test("bounds search/read and rejects extra fields",()=>{
 assert.throws(()=>validateToolArguments("phone_search",{rootId:"internal_files",query:"x".repeat(129)}));
 assert.throws(()=>validateToolArguments("phone_search",{rootId:"internal_files",query:"abc",maxDepth:13}));
 assert.throws(()=>validateToolArguments("phone_search",{rootId:"internal_files",query:"abc",shell:true}));
 assert.throws(()=>validateToolArguments("phone_read",{rootId:"internal_files",relativePath:"a",length:1048577}));
});
test("validates provider credential administration arguments",()=>{
 assert.deepEqual(validateToolArguments("phone_create_mcp_client",{name:"ChatGPT"}),{name:"ChatGPT"});
 assert.throws(()=>validateToolArguments("phone_create_mcp_client",{name:" "}));
 assert.throws(()=>validateToolArguments("phone_revoke_mcp_client",{clientId:"bad"}));
});


test("validates device information tools without arguments",()=>{
  for(const name of ["phone_storage_info","phone_battery","phone_network_info","phone_device_info","phone_screen_info","phone_system_info"]){
    assert.deepEqual(validateToolArguments(name,{}),{});
    assert.throws(()=>validateToolArguments(name,{extra:true}),/Unknown argument/);
  }
});

test("bounds device list and media queries",()=>{
  assert.deepEqual(validateToolArguments("phone_app_list",{limit:100}),{limit:100});
  assert.deepEqual(validateToolArguments("phone_recent_files",{limit:1}),{limit:1});
  assert.deepEqual(validateToolArguments("phone_media_list",{mediaType:"video",limit:20}),{mediaType:"video",limit:20});
  assert.throws(()=>validateToolArguments("phone_app_list",{limit:101}),/limit/);
  assert.throws(()=>validateToolArguments("phone_media_list",{mediaType:"document"}),/mediaType/);
});


test("validates bounded app-root file mutations",()=>{
 assert.deepEqual(validateToolArguments("phone_write_file",{rootId:"shared_storage",relativePath:"Download/new.txt",contentBase64:"SGVsbG8="}),{rootId:"shared_storage",relativePath:"Download/new.txt",contentBase64:"SGVsbG8="});
 assert.deepEqual(validateToolArguments("phone_create_directory",{rootId:"shared_storage",relativePath:"Download/new-folder"}),{rootId:"shared_storage",relativePath:"Download/new-folder"});
 assert.deepEqual(validateToolArguments("phone_copy_file",{rootId:"shared_storage",sourcePath:"Download/a.txt",targetPath:"Download/b.txt"}),{rootId:"shared_storage",sourcePath:"Download/a.txt",targetPath:"Download/b.txt"});
 assert.throws(()=>validateToolArguments("phone_write_file",{rootId:"shared_storage",relativePath:"../x",contentBase64:"QQ=="}));
 assert.throws(()=>validateToolArguments("phone_write_file",{rootId:"shared_storage",relativePath:"a",contentBase64:"%%%"}));
 assert.throws(()=>validateToolArguments("phone_rename_file",{rootId:"shared_storage",sourcePath:"a",targetPath:"b",overwrite:true}));
});


test("validates bounded file append and overwrite controls",()=>{
 assert.deepEqual(validateToolArguments("phone_append_file",{rootId:"shared_storage",relativePath:"Download/a.txt",contentBase64:"QQ=="}),{rootId:"shared_storage",relativePath:"Download/a.txt",contentBase64:"QQ=="});
 assert.deepEqual(validateToolArguments("phone_write_file",{rootId:"shared_storage",relativePath:"Download/a.txt",contentBase64:"QQ==",overwrite:true}),{rootId:"shared_storage",relativePath:"Download/a.txt",contentBase64:"QQ==",overwrite:true});
 assert.throws(()=>validateToolArguments("phone_append_file",{rootId:"shared_storage",relativePath:"../a.txt",contentBase64:"QQ=="}));
 assert.throws(()=>validateToolArguments("phone_append_file",{rootId:"shared_storage",relativePath:"a.txt",contentBase64:"QQ==",overwrite:true}));
});


test("validates bounded file inspection tools",()=>{
 assert.deepEqual(validateToolArguments("phone_file_exists",{rootId:"shared_storage",relativePath:"Download/a.txt"}),{rootId:"shared_storage",relativePath:"Download/a.txt"});
 assert.deepEqual(validateToolArguments("phone_file_hash",{rootId:"shared_storage",relativePath:"Download/a.txt"}),{rootId:"shared_storage",relativePath:"Download/a.txt"});
 assert.deepEqual(validateToolArguments("phone_compare_files",{rootId:"shared_storage",pathA:"Download/a.txt",pathB:"Download/b.txt"}),{rootId:"shared_storage",pathA:"Download/a.txt",pathB:"Download/b.txt"});
 assert.throws(()=>validateToolArguments("phone_compare_files",{rootId:"shared_storage",pathA:"../a",pathB:"b"}));
});

test("validates bounded UTF-8 edit tools",()=>{
 assert.deepEqual(validateToolArguments("phone_edit_file",{rootId:"shared_storage",relativePath:"Download/a.txt",contentBase64:"QQ=="}),{rootId:"shared_storage",relativePath:"Download/a.txt",contentBase64:"QQ=="});
 assert.deepEqual(validateToolArguments("phone_replace_text",{rootId:"shared_storage",relativePath:"Download/a.txt",find:"old",replacement:"new"}),{rootId:"shared_storage",relativePath:"Download/a.txt",find:"old",replacement:"new"});
 assert.deepEqual(validateToolArguments("phone_insert_text",{rootId:"shared_storage",relativePath:"Download/a.txt",offset:2,text:"hi"}),{rootId:"shared_storage",relativePath:"Download/a.txt",offset:2,text:"hi"});
 assert.throws(()=>validateToolArguments("phone_replace_text",{rootId:"shared_storage",relativePath:"a",find:"",replacement:"x"}));
 assert.throws(()=>validateToolArguments("phone_insert_text",{rootId:"shared_storage",relativePath:"a",offset:-1,text:"x"}));
});


test("validates bounded range reads and batch stat",()=>{
 assert.deepEqual(validateToolArguments("phone_read_file_range",{rootId:"shared_storage",relativePath:"Download/a.txt",offset:5,length:10}),{rootId:"shared_storage",relativePath:"Download/a.txt",offset:5,length:10});
 assert.deepEqual(validateToolArguments("phone_batch_stat",{rootId:"shared_storage",paths:["Download/a.txt","Download/b.txt"]}),{rootId:"shared_storage",paths:["Download/a.txt","Download/b.txt"]});
 assert.throws(()=>validateToolArguments("phone_batch_stat",{rootId:"shared_storage",paths:["../secret"]}));
 assert.throws(()=>validateToolArguments("phone_batch_stat",{rootId:"shared_storage",paths:Array(51).fill("a")}));
});

test("validates bounded file preview and directory scans",()=>{
 assert.deepEqual(validateToolArguments("phone_file_preview",{rootId:"shared_storage",relativePath:"Download/a.txt"}),{rootId:"shared_storage",relativePath:"Download/a.txt"});
 assert.deepEqual(validateToolArguments("phone_folder_size",{rootId:"shared_storage",maxDepth:12,maxEntries:2000}),{rootId:"shared_storage",maxDepth:12,maxEntries:2000});
 assert.deepEqual(validateToolArguments("phone_generate_directory_tree",{rootId:"shared_storage",maxDepth:5,maxEntries:200}),{rootId:"shared_storage",maxDepth:5,maxEntries:200});
 assert.throws(()=>validateToolArguments("phone_folder_size",{rootId:"shared_storage",maxEntries:2001}));
 assert.throws(()=>validateToolArguments("phone_generate_directory_tree",{rootId:"shared_storage",maxEntries:201}));
});


test("validates strict JSON and patch bounds",()=>{
 assert.deepEqual(validateToolArguments("phone_validate_json",{rootId:"shared_storage",relativePath:"Download/data.json"}),{rootId:"shared_storage",relativePath:"Download/data.json"});
 assert.deepEqual(validateToolArguments("phone_patch_json",{rootId:"shared_storage",relativePath:"Download/data.json",patchJson:"{\"enabled\":true}"}),{rootId:"shared_storage",relativePath:"Download/data.json",patchJson:"{\"enabled\":true}"});
 assert.throws(()=>validateToolArguments("phone_patch_json",{rootId:"shared_storage",relativePath:"data.json",patchJson:""}));
});

test("validates safe bounded ZIP paths and file counts",()=>{
 assert.deepEqual(validateToolArguments("phone_compress_files",{rootId:"shared_storage",paths:["Download/a.txt"],archivePath:"Download/a.zip"}),{rootId:"shared_storage",paths:["Download/a.txt"],archivePath:"Download/a.zip"});
 assert.deepEqual(validateToolArguments("phone_extract_archive",{rootId:"shared_storage",archivePath:"Download/a.zip",destinationPath:"Download/extracted"}),{rootId:"shared_storage",archivePath:"Download/a.zip",destinationPath:"Download/extracted"});
 assert.throws(()=>validateToolArguments("phone_extract_archive",{rootId:"shared_storage",archivePath:"../a.zip",destinationPath:"Download/out"}));
 assert.throws(()=>validateToolArguments("phone_compress_files",{rootId:"shared_storage",paths:Array(51).fill("a"),archivePath:"a.zip"}));
 assert.throws(()=>validateToolArguments("phone_compress_files",{rootId:"shared_storage",paths:["a","a"],archivePath:"a.zip"}));
});


test("validates provider-scoped diagnostics limits",()=>{
 assert.deepEqual(validateToolArguments("phone_get_logs",{limit:20}),{limit:20});
 assert.deepEqual(validateToolArguments("phone_get_pending_requests",{}),{});
 assert.throws(()=>validateToolArguments("phone_get_logs",{limit:101}));
});

test("validates Android diagnostics and bounded directory snapshots",()=>{
 assert.deepEqual(validateToolArguments("phone_get_permissions",{}),{});
 assert.deepEqual(validateToolArguments("phone_connection_info",{}),{});
 assert.deepEqual(validateToolArguments("phone_performance_info",{}),{});
 assert.deepEqual(validateToolArguments("phone_directory_changes",{rootId:"shared_storage",maxDepth:8,maxEntries:500}),{rootId:"shared_storage",maxDepth:8,maxEntries:500});
 assert.throws(()=>validateToolArguments("phone_directory_changes",{rootId:"shared_storage",maxEntries:501}));
});


test("validates one-level sequential batches and rejects nested/server-only tools",()=>{
 assert.deepEqual(validateToolArguments("phone_multi_execution",{operations:[{tool:"phone_status",arguments:{}},{tool:"phone_battery",arguments:{}}]}),{operations:[{tool:"phone_status",arguments:{}},{tool:"phone_battery",arguments:{}}]});
 assert.deepEqual(validateToolArguments("phone_multi_execution",{operations:[{tool:"phone_write_file",arguments:{rootId:"shared_storage",relativePath:"Download/a.txt",contentBase64:"QQ=="}}],stopOnError:true}),{operations:[{tool:"phone_write_file",arguments:{rootId:"shared_storage",relativePath:"Download/a.txt",contentBase64:"QQ=="}}],stopOnError:true});
 assert.throws(()=>validateToolArguments("phone_multi_execution",{operations:[{tool:"phone_multi_execution",arguments:{operations:[]}}]}));
 assert.throws(()=>validateToolArguments("phone_multi_execution",{operations:[{tool:"phone_get_logs",arguments:{}}]}));
 assert.throws(()=>validateToolArguments("phone_multi_execution",{operations:Array(6).fill({tool:"phone_status",arguments:{}})}));
 assert.throws(()=>validateToolArguments("phone_multi_execution",{operations:[{tool:"phone_battery",arguments:{unexpected:true}}]}));
});


test("validates same-root move without overwrite controls",()=>{
 assert.deepEqual(validateToolArguments("phone_move_file",{rootId:"shared_storage",sourcePath:"Download/a.txt",targetPath:"Documents/a.txt"}),{rootId:"shared_storage",sourcePath:"Download/a.txt",targetPath:"Documents/a.txt"});
 assert.throws(()=>validateToolArguments("phone_move_file",{rootId:"shared_storage",sourcePath:"../a.txt",targetPath:"Documents/a.txt"}));
 assert.throws(()=>validateToolArguments("phone_move_file",{rootId:"shared_storage",sourcePath:"Download/a.txt",targetPath:"Documents/a.txt",overwrite:true}));
});
