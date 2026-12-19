const test = require("node:test");
const assert = require("node:assert/strict");
const { validateToolArguments } = require("../lib/tool-validation");

test("accepts bounded app-root file requests", () => {
  assert.deepEqual(validateToolArguments("phone_read", {
    rootId: "internal_files", relativePath: "notes/readme.txt", offset: 0, length: 1024
  }), { rootId: "internal_files", relativePath: "notes/readme.txt", offset: 0, length: 1024 });
});

test("accepts listing the root of a granted SAF tree", () => {
  assert.deepEqual(validateToolArguments("phone_list", { treeId: "content://provider/tree/primary%3ADocuments" }), {
    treeId: "content://provider/tree/primary%3ADocuments"
  });
});

test("rejects root traversal and absolute paths", () => {
  for (const relativePath of ["../secret", "folder/../secret", "/etc/passwd", "folder\\secret"]) {
    assert.throws(() => validateToolArguments("phone_list", { rootId: "internal_files", relativePath }));
  }
});

test("requires exactly one app root or SAF tree", () => {
  assert.throws(() => validateToolArguments("phone_stat", { rootId: "internal_files", relativePath: "", treeId: "content://x/tree/y", documentId: "y" }));
  assert.throws(() => validateToolArguments("phone_stat", { rootId: "internal_files" }));
  assert.throws(() => validateToolArguments("phone_stat", { treeId: "content://x/tree/y" }));
});

test("bounds search and rejects unexpected arguments", () => {
  assert.throws(() => validateToolArguments("phone_search", { rootId: "internal_files", query: "x".repeat(129) }));
  assert.throws(() => validateToolArguments("phone_search", { rootId: "internal_files", query: "abc", maxDepth: 13 }));
  assert.throws(() => validateToolArguments("phone_search", { rootId: "internal_files", query: "abc", shell: true }));
});

test("bounds read length and offset", () => {
  assert.throws(() => validateToolArguments("phone_read", { rootId: "internal_files", relativePath: "a", length: 1048577 }));
  assert.throws(() => validateToolArguments("phone_read", { rootId: "internal_files", relativePath: "a", length: 5, offset: -1 }));
});

test("validates request status UUID", () => {
  assert.doesNotThrow(() => validateToolArguments("phone_request_status", { requestId: "123e4567-e89b-42d3-a456-426614174000" }));
  assert.throws(() => validateToolArguments("phone_request_status", { requestId: "not-a-uuid" }));
});
