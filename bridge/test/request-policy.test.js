const test = require("node:test");
const assert = require("node:assert/strict");
const { isAcknowledgementState, isTerminalResultState, canStartExecution } = require("../lib/request-policy");

test("only known device acknowledgement states are accepted", () => {
  assert.equal(isAcknowledgementState("awaiting_approval"), true);
  assert.equal(isAcknowledgementState("executing"), true);
  for (const value of ["queued", "delivered", "completed", "denied", "failed", "expired", "approved", null]) {
    assert.equal(isAcknowledgementState(value), false);
  }
});

test("only terminal request outcomes are accepted as results", () => {
  for (const value of ["completed", "denied", "failed"]) {
    assert.equal(isTerminalResultState(value), true);
  }
  for (const value of ["queued", "delivered", "awaiting_approval", "executing", "expired", "unknown", null]) {
    assert.equal(isTerminalResultState(value), false);
  }
});


test("execution requires explicit server permission unless the user-approved state was reached", () => {
  assert.equal(canStartExecution("delivered", false), true);
  assert.equal(canStartExecution("delivered", true), false);
  assert.equal(canStartExecution("awaiting_approval", true), true);
  assert.equal(canStartExecution("queued", false), false);
  assert.equal(canStartExecution("executing", false), false);
  assert.equal(canStartExecution("delivered", null), false);
});
