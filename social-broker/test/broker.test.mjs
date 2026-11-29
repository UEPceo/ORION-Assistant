import test from "node:test";
import assert from "node:assert/strict";
import { SocialOAuthBroker, MemoryBrokerRepository, BrokerError } from "../src/broker.mjs";

const key = Buffer.alloc(32, 7);
const appLinkBaseUrl = "https://orion.example.com";
function config(provider = "YOUTUBE") {
  return {
    [provider]: {
      provider,
      authorizationEndpoint: provider === "TIKTOK"
        ? "https://www.tiktok.com/v2/auth/authorize/"
        : "https://accounts.google.com/o/oauth2/v2/auth",
      tokenEndpoint: provider === "TIKTOK"
        ? "https://open.tiktokapis.com/v2/oauth/token/"
        : "https://oauth2.googleapis.com/token",
      profileEndpoint: provider === "TIKTOK"
        ? "https://open.tiktokapis.com/v2/user/info/?fields=open_id,display_name"
        : "https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true",
      clientId: "test-client",
      clientSecret: "test-secret",
      redirectUri: "https://broker.example.com/oauth/youtube/callback",
      scopes: provider === "TIKTOK" ? ["user.info.basic", "video.publish"] : ["openid", "https://www.googleapis.com/auth/youtube.upload"],
      scopeSeparator: provider === "TIKTOK" ? "," : " ",
      tokenMethod: "POST",
      tokenFormat: "form"
    }
  };
}
function jsonResponse(value, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: { "content-type": "application/json" } });
}

test("App Link base URL rejects a callback path to prevent duplicated return paths", () => {
  assert.throws(() => new SocialOAuthBroker({
    repository: new MemoryBrokerRepository(),
    providerConfigurations: config(),
    encryptionKey: key,
    appLinkBaseUrl: appLinkBaseUrl + "/social/connected"
  }), /HTTPS origin without path/);
});

test("OAuth state is single-use, hashed at rest and produces a short-lived app handoff", async () => {
  const repository = new MemoryBrokerRepository();
  const calls = [];
  const broker = new SocialOAuthBroker({
    repository, providerConfigurations: config(), encryptionKey: key, appLinkBaseUrl,
    now: () => 1_000_000,
    fetchImpl: async (url, init) => {
      calls.push({ url: String(url), init });
      if (String(url).startsWith("https://oauth2.googleapis.com/token")) {
        return jsonResponse({ access_token: "provider-access-secret", refresh_token: "provider-refresh-secret", expires_in: 3600, scope: "youtube.upload" });
      }
      return jsonResponse({ items: [{ id: "channel-123", snippet: { title: "ORION Channel" } }] });
    }
  });
  const start = await broker.beginConnection({ ownerId: "owner-0001", provider: "YOUTUBE", installationId: "install-0001" });
  const authUrl = new URL(start.authorizationUrl);
  const state = authUrl.searchParams.get("state");
  assert.ok(state);
  assert.equal(authUrl.searchParams.get("code_challenge_method"), "S256");
  assert.ok(repository.transactions.has((await import("../src/crypto.mjs")).sha256(state)));
  assert.equal(JSON.stringify([...repository.transactions.values()]).includes(state), false);
  assert.equal(JSON.stringify([...repository.transactions.values()]).includes("test-secret"), false);

  const callback = await broker.completeProviderCallback({ provider: "YOUTUBE", state, code: "authorization-code" });
  assert.equal(new URL(callback.redirectUrl).origin, appLinkBaseUrl);
  assert.equal(new URL(callback.redirectUrl).pathname, "/social/connected");
  assert.ok(callback.accountId);

  const handoffCode = new URL(callback.redirectUrl).searchParams.get("code");
  const session = await broker.exchangeAppCode({ ownerId: "owner-0001", installationId: "install-0001", code: handoffCode });
  assert.equal(session.expiresIn, 900);
  assert.equal(await broker.getValidAccessToken({ sessionToken: session.sessionToken, accountId: session.accountId }), "provider-access-secret");

  const listed = await broker.listAccounts(session.sessionToken);
  assert.equal(listed.length, 1);
  assert.equal(listed[0].displayName, "ORION Channel");
  assert.equal(JSON.stringify(listed).includes("provider-access-secret"), false);
  assert.equal(JSON.stringify(listed).includes("provider-refresh-secret"), false);

  await assert.rejects(
    broker.exchangeAppCode({ ownerId: "owner-0001", installationId: "install-0001", code: handoffCode }),
    error => error instanceof BrokerError && error.code === "INVALID_APP_CODE"
  );
});

test("OAuth callback rejects provider mismatch and state replay", async () => {
  const repository = new MemoryBrokerRepository();
  const broker = new SocialOAuthBroker({
    repository, providerConfigurations: config(), encryptionKey: key, appLinkBaseUrl,
    fetchImpl: async () => jsonResponse({})
  });
  const start = await broker.beginConnection({ ownerId: "owner-0001", provider: "YOUTUBE", installationId: "install-0001" });
  const state = new URL(start.authorizationUrl).searchParams.get("state");
  await assert.rejects(
    broker.completeProviderCallback({ provider: "TIKTOK", state, code: "code" }),
    error => error instanceof BrokerError && error.code === "PROVIDER_MISMATCH"
  );
  await assert.rejects(
    broker.completeProviderCallback({ provider: "YOUTUBE", state: "wrong-state", code: "code" }),
    error => error instanceof BrokerError && error.code === "INVALID_STATE"
  );
});

test("TikTok refresh rotates and persists refresh token server-side", async () => {
  const repository = new MemoryBrokerRepository();
  let now = 1_000_000;
  const bodies = [];
  let tokenExchange = true;
  const broker = new SocialOAuthBroker({
    repository, providerConfigurations: config("TIKTOK"), encryptionKey: key, appLinkBaseUrl,
    now: () => now,
    fetchImpl: async (url, init) => {
      if (String(url).includes("/oauth/token/")) {
        const body = new URLSearchParams(init.body);
        bodies.push(body);
        if (tokenExchange) {
          tokenExchange = false;
          return jsonResponse({ access_token: "tiktok-access-1", refresh_token: "tiktok-refresh-1", expires_in: 1, refresh_expires_in: 86400, scope: "user.info.basic,video.publish" });
        }
        return jsonResponse({ access_token: "tiktok-access-2", refresh_token: "tiktok-refresh-2", expires_in: 7200, refresh_expires_in: 86400, scope: "user.info.basic,video.publish" });
      }
      return jsonResponse({ data: { user: { open_id: "tt-user-1", display_name: "Creator" } } });
    }
  });
  const start = await broker.beginConnection({ ownerId: "owner-0001", provider: "TIKTOK", installationId: "install-0001" });
  const state = new URL(start.authorizationUrl).searchParams.get("state");
  const callback = await broker.completeProviderCallback({ provider: "TIKTOK", state, code: "tt-code" });
  const code = new URL(callback.redirectUrl).searchParams.get("code");
  const session = await broker.exchangeAppCode({ ownerId: "owner-0001", installationId: "install-0001", code });
  now += 2_000;
  assert.equal(await broker.getValidAccessToken({ sessionToken: session.sessionToken, accountId: session.accountId }), "tiktok-access-2");
  assert.equal(bodies[1].get("refresh_token"), "tiktok-refresh-1");
  const stored = await repository.getAccount(session.accountId, "owner-0001");
  const { decryptJson } = await import("../src/crypto.mjs");
  const tokens = decryptJson(stored.encryptedTokens, key);
  assert.equal(tokens.refreshToken, "tiktok-refresh-2");
});

test("session and account ownership are enforced", async () => {
  const repository = new MemoryBrokerRepository();
  const broker = new SocialOAuthBroker({
    repository, providerConfigurations: config(), encryptionKey: key, appLinkBaseUrl
  });
  await assert.rejects(broker.listAccounts("unknown"), error => error.code === "UNAUTHORIZED");
  await assert.rejects(
    broker.exchangeAppCode({ ownerId: "owner-other", installationId: "install-0001", code: "missing" }),
    error => error.code === "INVALID_APP_CODE"
  );
});

test("provider configuration and HTTPS app link are mandatory", () => {
  assert.throws(() => new SocialOAuthBroker({
    repository: new MemoryBrokerRepository(), providerConfigurations: {}, encryptionKey: key, appLinkBaseUrl: "http://orion.example.com"
  }), /HTTPS/);
});


test("Facebook links only Pages where the user can create or manage content", async () => {
  const repository = new MemoryBrokerRepository();
  const facebookConfig = {
    FACEBOOK: {
      provider: "FACEBOOK",
      authorizationEndpoint: "https://www.facebook.com/v27.0/dialog/oauth",
      tokenEndpoint: "https://graph.facebook.com/v27.0/oauth/access_token",
      profileEndpoint: "https://graph.facebook.com/v27.0/me?fields=id,name",
      clientId: "meta-client",
      clientSecret: "meta-secret",
      redirectUri: "https://broker.example.com/oauth/facebook/callback",
      scopes: ["pages_show_list", "pages_read_engagement", "pages_manage_posts"],
      scopeSeparator: ",",
      graphApiVersion: "v27.0"
    }
  };
  const broker = new SocialOAuthBroker({
    repository, providerConfigurations: facebookConfig, encryptionKey: key, appLinkBaseUrl,
    fetchImpl: async (url) => {
      if (String(url).includes("/oauth/access_token")) {
        return jsonResponse({ access_token: "facebook-user-token", expires_in: 3600, scope: "pages_show_list,pages_manage_posts" });
      }
      return jsonResponse({
        data: [
          { id: "page-content-1", name: "PescaIA Página", access_token: "page-token-1", tasks: ["CREATE_CONTENT"] },
          { id: "page-read-only", name: "Página sin publicación", access_token: "page-token-2", tasks: ["ANALYZE"] }
        ]
      });
    }
  });
  const start = await broker.beginConnection({ ownerId: "owner-0001", provider: "FACEBOOK", installationId: "install-0001" });
  const state = new URL(start.authorizationUrl).searchParams.get("state");
  const callback = await broker.completeProviderCallback({ provider: "FACEBOOK", state, code: "facebook-code" });
  const code = new URL(callback.redirectUrl).searchParams.get("code");
  const session = await broker.exchangeAppCode({ ownerId: "owner-0001", installationId: "install-0001", code });
  const accounts = await broker.listAccounts(session.sessionToken);
  assert.equal(accounts.length, 1);
  assert.equal(accounts[0].providerAccountId, "page-content-1");
  assert.equal(accounts[0].displayName, "PescaIA Página");
});


test("OAuth connect attempts are rate limited per installation", async () => {
  const repository = new MemoryBrokerRepository();
  const broker = new SocialOAuthBroker({
    repository, providerConfigurations: config(), encryptionKey: key, appLinkBaseUrl,
    now: () => 1_000_000
  });
  for (let index = 0; index < 5; index++) {
    await broker.beginConnection({
      ownerId: "owner-0001", provider: "YOUTUBE", installationId: "install-0001"
    });
  }
  await assert.rejects(
    broker.beginConnection({
      ownerId: "owner-0001", provider: "YOUTUBE", installationId: "install-0001"
    }),
    error => error.code === "RATE_LIMITED" && error.status === 429
  );
});


test("session renewal requires the same installation and returns a short-lived session", async () => {
  const repository = new MemoryBrokerRepository();
  await repository.saveAccount({
    id: "account-12345678",
    ownerId: "owner-0001",
    installationId: "install-0001",
    provider: "YOUTUBE",
    providerAccountId: "channel-1",
    displayName: "Test channel",
    scopes: [],
    encryptedTokens: {},
    createdAt: 1_000_000,
    updatedAt: 1_000_000
  });
  const broker = new SocialOAuthBroker({
    repository, providerConfigurations: config(), encryptionKey: key, appLinkBaseUrl,
    now: () => 1_000_000
  });
  const refreshed = await broker.refreshSession({
    ownerId: "owner-0001",
    installationId: "install-0001",
    accountId: "account-12345678"
  });
  assert.equal(refreshed.expiresIn, 900);
  const session = await broker.requireSession(refreshed.sessionToken);
  assert.equal(session.ownerId, "owner-0001");
  assert.equal(session.installationId, "install-0001");
  await assert.rejects(
    broker.refreshSession({
      ownerId: "owner-0001",
      installationId: "another-install",
      accountId: "account-12345678"
    }),
    error => error.code === "ACCOUNT_NOT_FOUND"
  );
});


test("disconnect scopes account lookup to the authenticated installation", async () => {
  const repository = new MemoryBrokerRepository();
  const { encryptJson, sha256 } = await import("../src/crypto.mjs");
  const ownerId = "owner-0001";
  const installationId = "install-0001";
  const accountId = "account-12345678";
  const sessionToken = "session-token-with-more-than-32-characters";
  const encryptedTokens = encryptJson({
    accessToken: "provider-access-token",
    refreshToken: null,
    tokenType: "Bearer",
    accessExpiresAt: 9_999_999,
    refreshExpiresAt: null
  }, key);
  await repository.saveAccount({
    id: accountId, ownerId, installationId, provider: "YOUTUBE",
    providerAccountId: "channel-1", displayName: "Test channel",
    scopes: ["youtube.upload"], encryptedTokens,
    createdAt: 1_000_000, updatedAt: 1_000_000
  });
  await repository.createSession({
    tokenHash: sha256(sessionToken), ownerId, installationId, accountId,
    expiresAt: 9_999_999
  });

  const originalGetAccount = repository.getAccount.bind(repository);
  repository.getAccount = async (id, requestedOwnerId, requestedInstallationId) => {
    assert.equal(requestedInstallationId, installationId,
      "disconnect must include the authenticated installation ID");
    return originalGetAccount(id, requestedOwnerId, requestedInstallationId);
  };

  const broker = new SocialOAuthBroker({
    repository, providerConfigurations: config(), encryptionKey: key, appLinkBaseUrl,
    now: () => 1_000_000,
    fetchImpl: async () => new Response("{}", { status: 200 })
  });
  const result = await broker.disconnect({ sessionToken, accountId });
  assert.deepEqual(result, { disconnected: true });
  assert.equal(await originalGetAccount(accountId, ownerId, installationId), null);
});


test("a social session is restricted to its connected provider", async () => {
  const repository = new MemoryBrokerRepository();
  const { encryptJson, sha256 } = await import("../src/crypto.mjs");
  const ownerId = "owner-0001";
  const installationId = "install-0001";
  const youtubeId = "youtube-account-123";
  const tiktokId = "tiktok-account-123";
  const sessionToken = "provider-bound-session-token-long-enough";
  const encryptedTokens = encryptJson({
    accessToken: "provider-token",
    refreshToken: null,
    tokenType: "Bearer",
    accessExpiresAt: 9_999_999,
    refreshExpiresAt: null
  }, key);
  for (const account of [
    { id: youtubeId, provider: "YOUTUBE", providerAccountId: "channel-1", displayName: "YouTube" },
    { id: tiktokId, provider: "TIKTOK", providerAccountId: "creator-1", displayName: "TikTok" }
  ]) {
    await repository.saveAccount({
      ...account, ownerId, installationId, scopes: [], encryptedTokens,
      createdAt: 1_000_000, updatedAt: 1_000_000
    });
  }
  await repository.createSession({
    tokenHash: sha256(sessionToken), ownerId, installationId,
    accountId: youtubeId, expiresAt: 9_999_999
  });
  const broker = new SocialOAuthBroker({
    repository, providerConfigurations: config(), encryptionKey: key, appLinkBaseUrl,
    now: () => 1_000_000
  });

  const accounts = await broker.listAccounts(sessionToken);
  assert.deepEqual(accounts.map(account => account.provider), ["YOUTUBE"]);
  await assert.rejects(
    broker.getAccountSummary({ sessionToken, accountId: tiktokId }),
    error => error.code === "ACCOUNT_NOT_FOUND"
  );
  await assert.rejects(
    broker.getValidAccessToken({ sessionToken, accountId: tiktokId }),
    error => error.code === "ACCOUNT_NOT_FOUND"
  );
  await assert.rejects(
    broker.disconnect({ sessionToken, accountId: tiktokId }),
    error => error.code === "ACCOUNT_NOT_FOUND"
  );
});
