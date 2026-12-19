function readMcpPairingCode(req) {
  const url = new URL(req.url || "/api/mcp", "https://phone.invalid");
  const urlValues = url.searchParams.getAll("pairing_code");
  const queryValue = req.query && req.query.pairing_code;
  if (urlValues.length > 1 || Array.isArray(queryValue)) return {present:true,code:null};
  const raw = typeof queryValue === "string" ? queryValue : urlValues[0];
  if (raw === undefined) return {present:false,code:null};
  return {present:true,code:/^[A-F0-9]{20}$/i.test(raw) ? raw.toUpperCase() : null};
}
module.exports = { readMcpPairingCode };
