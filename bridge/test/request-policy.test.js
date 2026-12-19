const test = require("node:test");
const assert = require("node:assert/strict");
const { isAcknowledgementState, isTerminalResultState, canAcknowledge, canAcceptResult } = require("../lib/request-policy");

test("only known device acknowledgement states are accepted", () => {
  assert.equal(isAcknowledgementState("awaiting_approval"), true);
  assert.equal(isAcknowledgementState("executing"), true);
  for (const value of ["queued", "delivered", "completed", "denied", "failed", "expired", "approved", null]) assert.equal(isAcknowledgementState(value), false);
});

test("only terminal request outcomes are accepted as results", () => {
  for (const value of ["completed", "denied", "failed"]) assert.equal(isTerminalResultState(value), true);
  for (const value of ["queued", "delivered", "awaiting_approval", "executing", "expired", "unknown", null]) assert.equal(isTerminalResultState(value), false);
});

test("queued response fails closed and reflects database approval mode", () => {
  const { buildQueuedRequestResponse } = require("../lib/request-policy");
  assert.equal(buildQueuedRequestResponse({requestId:"1",provider:"p",expiresAt:"x",approvalRequired:false}).approvalRequired,false);
  assert.equal(buildQueuedRequestResponse({requestId:"2",provider:"p",expiresAt:"x",approvalRequired:true}).approvalRequired,true);
  assert.equal(buildQueuedRequestResponse({requestId:"3",provider:"p",expiresAt:"x"}).approvalRequired,true);
});

test("manual mode cannot transition directly from delivered to executing", () => {
  assert.equal(canAcknowledge({currentState:"delivered",nextState:"executing",approvalRequired:true,fullAccessEnabled:false}),false);
  assert.equal(canAcknowledge({currentState:"delivered",nextState:"awaiting_approval",approvalRequired:true,fullAccessEnabled:false}),true);
});

test("Full Access must be enabled on the server to execute without approval", () => {
  assert.equal(canAcknowledge({currentState:"delivered",nextState:"executing",approvalRequired:false,fullAccessEnabled:true}),true);
  assert.equal(canAcknowledge({currentState:"delivered",nextState:"executing",approvalRequired:false,fullAccessEnabled:false}),false);
  assert.equal(canAcknowledge({currentState:"delivered",nextState:"executing",approvalRequired:true,fullAccessEnabled:true}),false);
});

test("manual execution requires an explicit approval from awaiting_approval", () => {
  const base={currentState:"awaiting_approval",nextState:"executing",approvalRequired:true,fullAccessEnabled:false};
  assert.equal(canAcknowledge({...base,approved:false}),false);
  assert.equal(canAcknowledge({...base,approved:true}),true);
});

test("terminal results are accepted only after the matching decision state", () => {
  assert.equal(canAcceptResult({currentState:"awaiting_approval",resultState:"denied",approvalRequired:true}),true);
  assert.equal(canAcceptResult({currentState:"delivered",resultState:"denied",approvalRequired:true}),false);
  assert.equal(canAcceptResult({currentState:"awaiting_approval",resultState:"completed",approvalRequired:true}),false);
  assert.equal(canAcceptResult({currentState:"executing",resultState:"completed",approvalRequired:true}),true);
  assert.equal(canAcceptResult({currentState:"executing",resultState:"failed",approvalRequired:false}),true);
});
