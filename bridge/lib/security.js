const { createHash, timingSafeEqual } = require("node:crypto");
function sha256(value) { return createHash("sha256").update(value, "utf8").digest("hex"); }
function constantTimeEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const left = Buffer.from(a), right = Buffer.from(b);
  if (left.length !== right.length) { timingSafeEqual(left, Buffer.alloc(left.length)); return false; }
  return timingSafeEqual(left, right);
}
function bearer(req) {
  const value = req.headers.authorization;
  if (typeof value !== "string" || !value.startsWith("Bearer ")) return null;
  const token = value.slice(7).trim();
  return token.length >= 32 && token.length <= 512 ? token : null;
}
function validDeviceId(value) { return typeof value === "string" && /^[A-Za-z0-9._-]{1,64}$/.test(value); }
module.exports = { sha256, constantTimeEqual, bearer, validDeviceId };
