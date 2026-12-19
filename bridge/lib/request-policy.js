const ACK_STATES = new Set(["awaiting_approval", "executing"]);
const RESULT_STATES = new Set(["completed", "denied", "failed"]);

function isAcknowledgementState(value) {
  return ACK_STATES.has(value);
}

function isTerminalResultState(value) {
  return RESULT_STATES.has(value);
}

function buildQueuedRequestResponse({ requestId, provider, expiresAt, approvalRequired }) {
  // Fail closed if the database did not return an explicit boolean.
  const requiresApproval = approvalRequired !== false;
  return {
    requestId,
    state: "queued",
    approvalRequired: requiresApproval,
    provider,
    expiresAt,
    message: requiresApproval
      ? "Queued. Phone must receive and approve this operation. Check phone_request_status."
      : "Queued. Full Access is enabled; the phone can execute this operation without per-request approval. Check phone_request_status."
  };
}

module.exports = { isAcknowledgementState, isTerminalResultState, buildQueuedRequestResponse };
