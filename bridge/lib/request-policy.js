const ACK_STATES = new Set(["awaiting_approval", "executing"]);
const RESULT_STATES = new Set(["completed", "denied", "failed"]);

function isAcknowledgementState(value) { return ACK_STATES.has(value); }
function isTerminalResultState(value) { return RESULT_STATES.has(value); }

function canAcknowledge({ currentState, nextState, approvalRequired, fullAccessEnabled, approved }) {
  if (nextState === "awaiting_approval") {
    return currentState === "delivered" && approvalRequired === true && fullAccessEnabled === false;
  }
  if (nextState !== "executing") return false;
  if (currentState === "executing") return true;
  if (currentState === "delivered") {
    return approvalRequired === false && fullAccessEnabled === true;
  }
  return currentState === "awaiting_approval" && approvalRequired === true && approved === true;
}

function canAcceptResult({ currentState, resultState, approvalRequired }) {
  if (resultState === "denied") return currentState === "awaiting_approval" && approvalRequired === true;
  return (resultState === "completed" || resultState === "failed") && currentState === "executing";
}

function buildQueuedRequestResponse({ requestId, provider, expiresAt, approvalRequired }) {
  const requiresApproval = approvalRequired !== false;
  return {
    requestId, state: "queued", approvalRequired: requiresApproval, provider, expiresAt,
    message: requiresApproval
      ? "Queued. Phone must receive and approve this operation. Check phone_request_status."
      : "Queued. Full Access is enabled; the phone can execute this operation without per-request approval. Check phone_request_status."
  };
}

module.exports = { isAcknowledgementState, isTerminalResultState, canAcknowledge, canAcceptResult, buildQueuedRequestResponse };
