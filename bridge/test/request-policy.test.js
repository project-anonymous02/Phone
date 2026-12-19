const test = require("node:test");
const assert = require("node:assert/strict");
const { isAcknowledgementState, isTerminalResultState } = require("../lib/request-policy");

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


test("queued request response reflects database auto-approval", () => {
  const { buildQueuedRequestResponse } = require("../lib/request-policy");
  const response = buildQueuedRequestResponse({
    requestId: "request-1",
    provider: "Paired Phone URL",
    expiresAt: "2026-12-19T12:00:00.000Z",
    approvalRequired: false
  });
  assert.equal(response.approvalRequired, false);
  assert.match(response.message, /Full Access is enabled/);
});

test("queued request response preserves manual approval when required", () => {
  const { buildQueuedRequestResponse } = require("../lib/request-policy");
  const response = buildQueuedRequestResponse({
    requestId: "request-2",
    provider: "Provider",
    expiresAt: "2026-12-19T12:00:00.000Z",
    approvalRequired: true
  });
  assert.equal(response.approvalRequired, true);
  assert.match(response.message, /must receive and approve/);
});

test("queued request response fails closed when database approval state is missing", () => {
  const { buildQueuedRequestResponse } = require("../lib/request-policy");
  const response = buildQueuedRequestResponse({
    requestId: "request-3",
    provider: "Provider",
    expiresAt: "2026-12-19T12:00:00.000Z"
  });
  assert.equal(response.approvalRequired, true);
});
