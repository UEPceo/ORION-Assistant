import { BrokerError } from "./broker.mjs";
import { sha256 } from "./crypto.mjs";

const MAX_BODY_BYTES = 16 * 1024;

export function createSocialBrokerHandler({ broker, publisher, authenticateAppRequest }) {
  if (!broker) throw new Error("Broker is required");
  const authenticate = authenticateAppRequest || authenticateInstallation;

  return async function handle(request, response) {
    setSecurityHeaders(response);
    try {
      const url = new URL(request.url || "/", "https://orion.invalid");
      const method = request.method || "GET";

      const callback = url.pathname.match(/^\/oauth\/(instagram|tiktok|youtube|facebook)\/callback$/);
      if (method === "GET" && callback) {
        const provider = callback[1].toUpperCase();
        const result = await broker.completeProviderCallback({
          provider,
          state: url.searchParams.get("state"),
          code: url.searchParams.get("code"),
          error: url.searchParams.get("error")
        });
        response.writeHead(302, { location: result.redirectUrl, "cache-control": "no-store" });
        response.end();
        return;
      }

      if (method === "POST" && url.pathname === "/v1/social/session/refresh") {
        const identity = await authenticate(request);
        const body = await readJsonBody(request);
        const result = await broker.refreshSession({
          ownerId: identity.ownerId,
          installationId: identity.installationId,
          accountId: body.accountId
        });
        return sendJson(response, 200, result);
      }

      if (method === "POST" && url.pathname === "/v1/social/session/exchange") {
        const identity = await authenticate(request);
        const body = await readJsonBody(request);
        const result = await broker.exchangeAppCode({
          ownerId: identity.ownerId,
          installationId: identity.installationId,
          code: body.code
        });
        return sendJson(response, 200, result);
      }

      if (method === "POST" && /^\/v1\/social\/(instagram|tiktok|youtube|facebook)\/connect$/.test(url.pathname)) {
        const identity = await authenticate(request);
        const provider = url.pathname.split("/")[3].toUpperCase();
        const result = await broker.beginConnection({
          ownerId: identity.ownerId,
          installationId: identity.installationId,
          provider
        });
        return sendJson(response, 200, result);
      }

      if (method === "POST" && url.pathname === "/v1/social/publish/preview") {
        if (!publisher) throw new BrokerError("PUBLISHING_UNAVAILABLE", "La publicación aún no está configurada.", 503);
        const body = await readJsonBody(request);
        const result = await publisher.createPreview({
          sessionToken: bearer(request),
          accountId: body.accountId,
          content: body.content
        });
        return sendJson(response, 200, result);
      }

      if (method === "POST" && url.pathname === "/v1/social/publish/approve") {
        if (!publisher) throw new BrokerError("PUBLISHING_UNAVAILABLE", "La publicación aún no está configurada.", 503);
        const body = await readJsonBody(request);
        const result = await publisher.approveDraft({
          sessionToken: bearer(request),
          draftId: body.draftId,
          contentHash: body.contentHash,
          userConfirmed: body.userConfirmed === true
        });
        return sendJson(response, 200, result);
      }

      const publishStatus = url.pathname.match(/^\/v1\/social\/publish\/([A-Za-z0-9_-]{24,64})\/status$/);
      if (method === "GET" && publishStatus) {
        if (!publisher) throw new BrokerError("PUBLISHING_UNAVAILABLE", "La publicación aún no está configurada.", 503);
        const result = await publisher.getPublishStatus({
          sessionToken: bearer(request),
          idempotencyKey: publishStatus[1]
        });
        return sendJson(response, 200, result);
      }

      if (method === "POST" && url.pathname === "/v1/social/publish") {
        if (!publisher) throw new BrokerError("PUBLISHING_UNAVAILABLE", "La publicación aún no está configurada.", 503);
        const body = await readJsonBody(request);
        const result = await publisher.publish({
          sessionToken: bearer(request),
          approvalId: body.approvalId
        });
        return sendJson(response, 200, result);
      }

      if (method === "GET" && url.pathname === "/v1/social/accounts") {
        const token = bearer(request);
        return sendJson(response, 200, { accounts: await broker.listAccounts(token) });
      }

      const disconnect = url.pathname.match(/^\/v1\/social\/accounts\/([A-Za-z0-9_-]{8,128})$/);
      if (method === "DELETE" && disconnect) {
        const token = bearer(request);
        return sendJson(response, 200, await broker.disconnect({
          sessionToken: token,
          accountId: disconnect[1]
        }));
      }

      return sendJson(response, 404, { error: "NOT_FOUND", message: "Ruta no disponible." });
    } catch (error) {
      const status = error instanceof BrokerError ? error.status : 500;
      const code = error instanceof BrokerError ? error.code : "INTERNAL_ERROR";
      const message = error instanceof BrokerError ? error.message : "No se pudo completar la solicitud.";
      return sendJson(response, status, { error: code, message });
    }
  };
}

/**
 * Device-local identity bootstrap. The 256-bit installation secret is generated once
 * on Android and kept in Android Keystore-encrypted app storage. It is never a provider
 * credential. A stolen installation secret grants access to that installation's accounts.
 */
export async function authenticateInstallation(request) {
  const secret = request.headers?.["x-orion-installation"];
  if (typeof secret !== "string" || !/^[A-Za-z0-9_-]{40,128}$/.test(secret)) {
    throw new BrokerError("INSTALLATION_UNAUTHORIZED", "Instalación no autorizada.", 401);
  }
  return {
    ownerId: sha256("owner:" + secret),
    installationId: sha256("installation:" + secret)
  };
}

function bearer(request) {
  const value = request.headers?.authorization || "";
  const match = value.match(/^Bearer ([A-Za-z0-9_-]{32,128})$/);
  if (!match) throw new BrokerError("UNAUTHORIZED", "Sesión no válida.", 401);
  return match[1];
}

async function readJsonBody(request) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) throw new BrokerError("BODY_TOO_LARGE", "Solicitud demasiado grande.", 413);
    chunks.push(chunk);
  }
  if (!size) return {};
  try {
    const value = JSON.parse(Buffer.concat(chunks).toString("utf8"));
    if (!value || typeof value !== "object" || Array.isArray(value)) throw new Error("invalid");
    return value;
  } catch {
    throw new BrokerError("INVALID_JSON", "Cuerpo JSON no válido.");
  }
}

function sendJson(response, status, value) {
  response.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store",
    "pragma": "no-cache"
  });
  response.end(JSON.stringify(value));
}

function setSecurityHeaders(response) {
  response.setHeader("x-content-type-options", "nosniff");
  response.setHeader("referrer-policy", "no-referrer");
  response.setHeader("cache-control", "no-store");
  response.setHeader("content-security-policy", "default-src 'none'; frame-ancestors 'none'");
}
