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
