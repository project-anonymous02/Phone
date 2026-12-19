const test = require("node:test");
const assert = require("node:assert/strict");
const { readMcpPairingCode } = require("../lib/mcp-capability");

test("missing pairing code is identified as setup mode", () => {
  assert.deepEqual(readMcpPairingCode({ url: "/api/mcp" }), { present: false, code: null });
});

test("valid URL pairing code is normalized", () => {
  const code = "abcdef0123456789ABCD";
  assert.deepEqual(readMcpPairingCode({ url: `/api/mcp?pairing_code=${code}` }), {
    present: true, code: code.toUpperCase()
  });
});

test("Vercel parsed query value is supported", () => {
  assert.deepEqual(readMcpPairingCode({ url: "/api/mcp", query: { pairing_code: "0123456789ABCDEFABCD" } }), {
    present: true, code: "0123456789ABCDEFABCD"
  });
});

test("malformed or duplicate pairing codes fail closed", () => {
  assert.deepEqual(readMcpPairingCode({ url: "/api/mcp?pairing_code=bad" }), { present: true, code: null });
  assert.deepEqual(readMcpPairingCode({ url: "/api/mcp?pairing_code=0123456789ABCDEFABCD&pairing_code=0123456789ABCDEFABCD" }), { present: true, code: null });
  assert.deepEqual(readMcpPairingCode({ url: "/api/mcp", query: { pairing_code: ["0123456789ABCDEFABCD"] } }), { present: true, code: null });
});
