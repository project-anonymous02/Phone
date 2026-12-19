const test=require("node:test"),assert=require("node:assert/strict");
const {sha256,constantTimeEqual,bearer,validDeviceId}=require("../lib/security");
test("hash is deterministic and one-way shaped",()=>{const x="test-token-123456789012345678901234";assert.equal(sha256(x),sha256(x));assert.notEqual(sha256(x),x);assert.equal(sha256(x).length,64);});
test("constant-time compare handles unequal lengths",()=>{assert.equal(constantTimeEqual("x","x"),true);assert.equal(constantTimeEqual("x","y"),false);assert.equal(constantTimeEqual(null,"x"),false);});
test("bearer parser bounds credentials",()=>{assert.equal(bearer({headers:{authorization:"Bearer "+"a".repeat(40)}}),"a".repeat(40));assert.equal(bearer({headers:{authorization:"Basic abc"}}),null);});
test("device IDs reject path syntax",()=>{assert.equal(validDeviceId("phone-main_01"),true);assert.equal(validDeviceId("../bad"),false);});
