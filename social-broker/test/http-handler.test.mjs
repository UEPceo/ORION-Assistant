import test from "node:test";
import assert from "node:assert/strict";
import { Readable } from "node:stream";
import { createSocialBrokerHandler, authenticateInstallation } from "../src/http-handler.mjs";

function responseRecorder() {
  return {
    headers: {},
    status: 0,
    body: "",
    setHeader(key, value) { this.headers[key] = value; },
    writeHead(status, headers = {}) { this.status = status; Object.assign(this.headers, headers); },
    end(body = "") { this.body = body; }
  };
}

test("installation identity is derived from a high-entropy installation secret", async () => {
  const identity = await authenticateInstallation({
    headers: { "x-orion-installation": "a".repeat(43) }
  });
  assert.equal(identity.ownerId.length, 43);
  assert.equal(identity.installationId.length, 43);
  assert.notEqual(identity.ownerId, identity.installationId);
  await assert.rejects(
    authenticateInstallation({ headers: { "x-orion-installation": "short" } }),
    error => error.code === "INSTALLATION_UNAUTHORIZED"
  );
});

test("connect route requires installation identity and returns provider URL", async () => {
  let received;
  const handler = createSocialBrokerHandler({
    broker: {
      async beginConnection(value) {
        received = value;
        return { authorizationUrl: "https://provider.example/authorize", expiresAt: 123 };
      }
    }
  });
  const req = {
    method: "POST",
    url: "/v1/social/youtube/connect",
    headers: { "x-orion-installation": "b".repeat(43) },
    async *[Symbol.asyncIterator]() {}
  };
  const res = responseRecorder();
  await handler(req, res);
  assert.equal(res.status, 200);
  assert.equal(JSON.parse(res.body).authorizationUrl, "https://provider.example/authorize");
  assert.equal(received.provider, "YOUTUBE");
  assert.equal(received.ownerId.length, 43);
});

test("callback route redirects only to the broker-provided verified app link", async () => {
  const handler = createSocialBrokerHandler({
    broker: {
      async completeProviderCallback(input) {
        assert.equal(input.provider, "INSTAGRAM");
        return { redirectUrl: "https://orion.example.com/social/connected?code=opaque" };
      }
    }
  });
  const req = {
    method: "GET",
    url: "/oauth/instagram/callback?state=state&code=code",
    headers: {},
    async *[Symbol.asyncIterator]() {}
  };
  const res = responseRecorder();
  await handler(req, res);
  assert.equal(res.status, 302);
  assert.equal(res.headers.location, "https://orion.example.com/social/connected?code=opaque");
  assert.equal(res.headers["cache-control"], "no-store");
});

test("unknown routes fail closed", async () => {
  const handler = createSocialBrokerHandler({ broker: {} });
  const req = { method: "POST", url: "/anything", headers: {}, async *[Symbol.asyncIterator]() {} };
  const res = responseRecorder();
  await handler(req, res);
  assert.equal(res.status, 404);
});
