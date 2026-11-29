import { createServer } from "node:http";
import { Pool } from "pg";
import { createSocialBrokerRuntime } from "./src/runtime.mjs";

const databaseUrl = process.env.DATABASE_URL;
if (!databaseUrl) throw new Error("DATABASE_URL is required.");
if (!process.env.TOKEN_ENCRYPTION_KEY) throw new Error("TOKEN_ENCRYPTION_KEY is required.");
if (!process.env.ORION_APP_LINK_BASE_URL) throw new Error("ORION_APP_LINK_BASE_URL is required.");

const pool = new Pool({
  connectionString: databaseUrl,
  max: Number(process.env.PG_POOL_MAX || 5),
  idleTimeoutMillis: 30_000,
  connectionTimeoutMillis: 10_000,
  ssl: process.env.PGSSLMODE === "disable" ? false : { rejectUnauthorized: true }
});

const { handler } = createSocialBrokerRuntime({ pool });
const server = createServer(async (request, response) => {
  if (request.method === "GET" && request.url === "/healthz") {
    try {
      await pool.query("SELECT 1");
      response.writeHead(200, { "content-type": "application/json", "cache-control": "no-store" });
      response.end(JSON.stringify({ status: "ok" }));
    } catch {
      response.writeHead(503, { "content-type": "application/json", "cache-control": "no-store" });
      response.end(JSON.stringify({ status: "unavailable" }));
    }
    return;
  }
  await handler(request, response);
});

server.requestTimeout = 120_000;
server.headersTimeout = 65_000;
server.keepAliveTimeout = 5_000;

const port = Number(process.env.PORT || 8080);
server.listen(port, "0.0.0.0", () => {
  process.stdout.write(`ORION Social Broker listening on port ${port}\n`);
});

async function shutdown() {
  server.close(async () => {
    await pool.end();
    process.exit(0);
  });
}
process.on("SIGTERM", shutdown);
process.on("SIGINT", shutdown);
