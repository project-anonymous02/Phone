const ACK_STATES = new Set(["awaiting_approval", "executing"]);
const RESULT_STATES = new Set(["completed", "denied", "failed"]);

function isAcknowledgementState(value) {
  return ACK_STATES.has(value);
}

function isTerminalResultState(value) {
  return RESULT_STATES.has(value);
}

// A delivered job may start without a user decision only when the server's
// current policy explicitly says approval is not required. A job that reached
// awaiting_approval can start only after the device user approved it.
function canStartExecution(state, approvalRequired) {
  return state === "awaiting_approval" || (state === "delivered" && approvalRequired === false);
}

module.exports = { isAcknowledgementState, isTerminalResultState, canStartExecution };
