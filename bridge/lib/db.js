const postgres = require("postgres");
let client;
function getDb() {
  if (!process.env.DATABASE_URL) throw new Error("DATABASE_URL is not configured.");
  if (!client) client = postgres(process.env.DATABASE_URL, {
    max: 1, idle_timeout: 20, connect_timeout: 10, ssl: "require", prepare: false
  });
  return client;
}
module.exports = { getDb };
