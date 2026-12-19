const ACK_STATES = new Set(["awaiting_approval", "executing"]);
const RESULT_STATES = new Set(["completed", "denied", "failed"]);

function isAcknowledgementState(value) {
  return ACK_STATES.has(value);
}

function isTerminalResultState(value) {
  return RESULT_STATES.has(value);
}

module.exports = { isAcknowledgementState, isTerminalResultState };
