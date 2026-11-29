import { readBoundedResponseText } from "./http-utils.mjs";
import { encryptJson, decryptJson, randomToken, sha256, validateEncryptionKey } from "./crypto.mjs";

const MAX_CODE_AGE_MS = 5 * 60 * 1000;
const MAX_APP_CODE_AGE_MS = 60 * 1000;
const MAX_ACCESS_TOKEN_LIFETIME_MS = 24 * 60 * 60 * 1000;
const SAFE_PROVIDER_ERRORS = new Set(["invalid_grant", "invalid_scope", "access_denied", "unauthorized_client"]);

export class BrokerError extends Error {
  constructor(code, message, status = 400) {
    super(message);
    this.name = "BrokerError";
    this.code = code;
    this.status = status;
  }
}

/**
 * Repository contract is intentionally explicit so production must inject durable,
 * transactional storage. Memory storage is only for tests and local simulations.
 */
export class MemoryBrokerRepository {
  transactions = new Map();
  accounts = new Map();
  appCodes = new Map();
  sessions = new Map();
  publishDrafts = new Map();
  publishApprovals = new Map();
  publishReceipts = new Map();
  rateLimits = new Map();

  async consumeRateLimit(bucketKey, windowStart, limit) {
    const key = `${bucketKey}:${windowStart}`;
    const count = (this.rateLimits.get(key) || 0) + 1;
    this.rateLimits.set(key, count);
    return count <= limit;
  }
  async createTransaction(value) { this.transactions.set(value.stateHash, structuredClone(value)); }
  async consumeTransaction(stateHash) {
    const value = this.transactions.get(stateHash);
    this.transactions.delete(stateHash);
    return value ? structuredClone(value) : null;
  }
  async saveAccount(value) { this.accounts.set(value.id, structuredClone(value)); return value.id; }
  async getAccount(id, ownerId, installationId) {
    const value = this.accounts.get(id);
    return value && value.ownerId === ownerId &&
      (!installationId || value.installationId === installationId) ? structuredClone(value) : null;
  }
  async listAccounts(ownerId, installationId) {
    return [...this.accounts.values()].filter(x => x.ownerId === ownerId &&
      (!installationId || x.installationId === installationId))
      .map(({ encryptedTokens, ...x }) => structuredClone(x));
  }
  async deleteAccount(id, ownerId, installationId) {
    const value = this.accounts.get(id);
    if (!value || value.ownerId !== ownerId ||
        (installationId && value.installationId !== installationId)) return false;
    this.accounts.delete(id);
    return true;
  }
  async createAppCode(value) { this.appCodes.set(value.codeHash, structuredClone(value)); }
  async consumeAppCode(codeHash, ownerId, installationId) {
    const value = this.appCodes.get(codeHash);
    if (!value || value.ownerId !== ownerId || value.installationId !== installationId) return null;
    this.appCodes.delete(codeHash);
    return structuredClone(value);
  }
  async createSession(value) { this.sessions.set(value.tokenHash, structuredClone(value)); }
  async getSession(tokenHash) {
    const value = this.sessions.get(tokenHash);
    return value ? structuredClone(value) : null;
  }
  async revokeSession(tokenHash) { this.sessions.delete(tokenHash); }
  async saveDraft(value) { this.publishDrafts.set(value.id, structuredClone(value)); }
  async getDraft(id, ownerId, installationId) {
    const value = this.publishDrafts.get(id);
    return value && value.ownerId === ownerId && value.installationId === installationId
      ? structuredClone(value) : null;
  }
  async deleteDraft(id) { this.publishDrafts.delete(id); }
  async saveApproval(value) { this.publishApprovals.set(value.id, structuredClone(value)); }
  async getApproval(id) {
    const value = this.publishApprovals.get(id);
    return value ? structuredClone(value) : null;
  }
  async consumeApproval(id) {
    const value = this.publishApprovals.get(id);
    this.publishApprovals.delete(id);
    return value ? structuredClone(value) : null;
  }
  async createReceiptIfAbsent(key, value) {
    if (this.publishReceipts.has(key)) return false;
    this.publishReceipts.set(key, structuredClone(value));
    return true;
  }
  async saveReceipt(key, value) { this.publishReceipts.set(key, structuredClone(value)); }
  async getReceipt(key) {
    const value = this.publishReceipts.get(key);
    return value ? structuredClone(value) : null;
  }
}

export class SocialOAuthBroker {
  constructor({
    repository,
    providerConfigurations,
    encryptionKey,
    fetchImpl = fetch,
    now = () => Date.now(),
    appLinkBaseUrl
  }) {
    if (!repository) throw new Error("A durable broker repository is required");
    validateEncryptionKey(encryptionKey);
    if (!appLinkBaseUrl || !isHttps(appLinkBaseUrl)) throw new Error("A verified HTTPS app link base URL is required");
    const appLinkUrl = new URL(appLinkBaseUrl);
    if (appLinkUrl.pathname !== "/" || appLinkUrl.search || appLinkUrl.hash) {
      throw new Error("The app link base URL must be an HTTPS origin without path, query or fragment");
    }
    this.repository = repository;
    this.providers = providerConfigurations || {};
    this.encryptionKey = encryptionKey;
    this.fetch = fetchImpl;
    this.now = now;
    this.appLinkBaseUrl = appLinkUrl.origin;
  }

  async beginConnection({ ownerId, provider, installationId }) {
    requireIdentity(ownerId, "ownerId");
    requireIdentity(installationId, "installationId");
    const config = this.provider(provider);
    const rateWindow = Math.floor(this.now() / (10 * 60 * 1000));
    if (!(await this.repository.consumeRateLimit(`oauth-connect:${installationId}`, rateWindow, 5))) {
      throw new BrokerError("RATE_LIMITED", "Demasiados intentos de conexión. Espera unos minutos.", 429);
    }
    const state = randomToken(32);
    const codeVerifier = randomToken(48);
    const expiresAt = this.now() + MAX_CODE_AGE_MS;
    await this.repository.createTransaction({
      stateHash: sha256(state),
      ownerId,
      provider,
      installationId,
      redirectUri: config.redirectUri,
      encryptedCodeVerifier: encryptJson({ codeVerifier }, this.encryptionKey),
      expiresAt,
      createdAt: this.now()
    });
    const url = new URL(config.authorizationEndpoint);
    const params = {
      response_type: "code",
      client_id: config.clientId,
      redirect_uri: config.redirectUri,
      scope: config.scopes.join(config.scopeSeparator),
      state
    };
    if (provider === "YOUTUBE") params.access_type = "offline", params.prompt = "consent";
    if (provider === "INSTAGRAM") {
      params.force_authentication = "1";
      params.enable_fb_login = "0";
    }
    if (provider === "TIKTOK") {
      params.client_key = config.clientId;
      delete params.client_id;
      params.code_challenge = sha256(codeVerifier);
      params.code_challenge_method = "S256";
    } else if (provider === "YOUTUBE") {
      params.code_challenge = sha256(codeVerifier);
      params.code_challenge_method = "S256";
    }
    for (const [key, value] of Object.entries(params)) url.searchParams.set(key, value);
    return { provider, authorizationUrl: url.toString(), expiresAt };
  }

  async completeProviderCallback({ provider, state, code, error }) {
    if (error) throw new BrokerError("PROVIDER_DENIED", "La autorización fue cancelada o denegada.");
    if (!state || !code || code.length > 4096) throw new BrokerError("INVALID_CALLBACK", "Respuesta OAuth no válida.");
    const transaction = await this.repository.consumeTransaction(sha256(state));
    if (!transaction) throw new BrokerError("INVALID_STATE", "La solicitud OAuth no existe o ya fue utilizada.");
    if (transaction.provider !== provider) throw new BrokerError("PROVIDER_MISMATCH", "El proveedor no coincide con la solicitud.");
    if (transaction.expiresAt < this.now()) throw new BrokerError("EXPIRED_STATE", "La solicitud OAuth ha caducado.");
    const config = this.provider(provider);
    if (transaction.redirectUri !== config.redirectUri) throw new BrokerError("REDIRECT_MISMATCH", "La URI de retorno no coincide.");
    const { codeVerifier } = decryptJson(transaction.encryptedCodeVerifier, this.encryptionKey);
    const tokens = await this.exchangeAuthorizationCode(config, code, codeVerifier);
    const identities = await this.fetchIdentities(config, tokens.access_token);
    if (!identities.length) throw new BrokerError("IDENTITY_MISSING", "El proveedor no devolvió una cuenta o destino publicable.", 502);

    let primaryAccountId = null;
    for (const identity of identities) {
      const providerAccountId = identity?.id || identity?.user_id;
      if (!providerAccountId) continue;
      const accountId = randomToken(24);
      const accountAccessToken = identity.accessToken || tokens.access_token;
      const expiresIn = boundedSeconds(tokens.expires_in, MAX_ACCESS_TOKEN_LIFETIME_MS / 1000);
      const refreshExpiresIn = boundedSeconds(tokens.refresh_expires_in, 180 * 24 * 60 * 60);
      const account = {
        id: accountId,
        ownerId: transaction.ownerId,
        installationId: transaction.installationId,
        provider,
        providerAccountId: String(providerAccountId),
        displayName: String(identity.name || identity.username || identity.title || providerAccountId).slice(0, 160),
        scopes: String(tokens.scope || config.scopes.join(config.scopeSeparator)).split(/[ ,]+/).filter(Boolean),
        encryptedTokens: encryptJson({
          accessToken: accountAccessToken,
          refreshToken: tokens.refresh_token || null,
          tokenType: tokens.token_type || "Bearer",
          accessExpiresAt: this.now() + expiresIn * 1000,
          refreshExpiresAt: tokens.refresh_token ? this.now() + refreshExpiresIn * 1000 : null
        }, this.encryptionKey),
        createdAt: this.now(),
        updatedAt: this.now()
      };
      const storedAccountId = await this.repository.saveAccount(account) || accountId;
      if (!primaryAccountId) primaryAccountId = storedAccountId;
    }
    if (!primaryAccountId) throw new BrokerError("IDENTITY_MISSING", "No se encontró un destino válido para conectar.", 502);

    const appCode = randomToken(32);
    await this.repository.createAppCode({
      codeHash: sha256(appCode),
      ownerId: transaction.ownerId,
      installationId: transaction.installationId,
      accountId: primaryAccountId,
      expiresAt: this.now() + MAX_APP_CODE_AGE_MS
    });
    const returnUrl = new URL(`${this.appLinkBaseUrl}/social/connected`);
    returnUrl.searchParams.set("code", appCode);
    returnUrl.searchParams.set("provider", provider.toLowerCase());
    return { redirectUrl: returnUrl.toString(), accountId: primaryAccountId };
  }

  async exchangeAppCode({ ownerId, installationId, code }) {
    if (!code || code.length > 256) throw new BrokerError("INVALID_APP_CODE", "Código de conexión no válido.");
    const value = await this.repository.consumeAppCode(sha256(code), ownerId, installationId);
    if (!value || value.expiresAt < this.now() || value.ownerId !== ownerId ||
        value.installationId !== installationId) {
      throw new BrokerError("INVALID_APP_CODE", "El código de conexión ha caducado o no pertenece a esta instalación.");
    }
    const sessionToken = randomToken(32);
    await this.repository.createSession({
      tokenHash: sha256(sessionToken),
      ownerId,
      installationId,
      accountId: value.accountId,
      expiresAt: this.now() + 15 * 60 * 1000
    });
    return { sessionToken, expiresIn: 900, accountId: value.accountId };
  }

  async refreshSession({ ownerId, installationId, accountId }) {
    requireIdentity(ownerId, "ownerId");
    requireIdentity(installationId, "installationId");
    const rateWindow = Math.floor(this.now() / (10 * 60 * 1000));
    if (!(await this.repository.consumeRateLimit(`session-refresh:${installationId}`, rateWindow, 20))) {
      throw new BrokerError("RATE_LIMITED", "Demasiadas renovaciones de sesión. Espera unos minutos.", 429);
    }
    const account = await this.repository.getAccount(accountId, ownerId, installationId);
    if (!account) throw new BrokerError("ACCOUNT_NOT_FOUND", "Cuenta no encontrada.", 404);
    const token = randomToken(32);
    const expiresAt = this.now() + 15 * 60 * 1000;
    await this.repository.createSession({
      tokenHash: sha256(token), ownerId, installationId, accountId, expiresAt
    });
    return { sessionToken: token, expiresIn: 900, accountId };
  }

  async getValidAccessToken({ sessionToken, accountId }) {
    const session = await this.requireSession(sessionToken);
    const account = await this.repository.getAccount(accountId, session.ownerId, session.installationId);
    if (!account || account.provider !== session.provider) {
      throw new BrokerError("ACCOUNT_NOT_FOUND", "Cuenta no encontrada.", 404);
    }
    const tokens = decryptJson(account.encryptedTokens, this.encryptionKey);
    if (tokens.accessExpiresAt > this.now() + 60_000) return tokens.accessToken;
    const refreshCredential = account.provider === "INSTAGRAM" ? tokens.accessToken : tokens.refreshToken;
    if (!refreshCredential) throw new BrokerError("REAUTH_REQUIRED", "Es necesario volver a conectar esta cuenta.", 401);
    const refreshed = await this.refreshProviderTokens(account.provider, refreshCredential);
    if (!refreshed.access_token) throw new BrokerError("REFRESH_FAILED", "No se pudo renovar la autorización.", 401);
    const next = {
      accessToken: refreshed.access_token,
      refreshToken: refreshed.refresh_token || tokens.refreshToken,
      tokenType: refreshed.token_type || tokens.tokenType || "Bearer",
      accessExpiresAt: this.now() + boundedSeconds(refreshed.expires_in, 3600) * 1000,
      refreshExpiresAt: refreshed.refresh_expires_in
        ? this.now() + boundedSeconds(refreshed.refresh_expires_in, 180 * 24 * 60 * 60) * 1000
        : tokens.refreshExpiresAt
    };
    await this.repository.saveAccount({
      ...account,
      encryptedTokens: encryptJson(next, this.encryptionKey),
      scopes: String(refreshed.scope || account.scopes.join(" ")).split(/[ ,]+/).filter(Boolean),
      updatedAt: this.now()
    });
    return next.accessToken;
  }

  async refreshProviderTokens(provider, refreshToken) {
    const config = this.provider(provider);
    if (provider === "INSTAGRAM") {
      const url = new URL("https://graph.instagram.com/refresh_access_token");
      url.search = new URLSearchParams({ grant_type: "ig_refresh_token", access_token: refreshToken }).toString();
      return this.requestJson(url, { method: "GET", headers: { accept: "application/json" } });
    }
    if (provider === "FACEBOOK") {
      throw new BrokerError("REAUTH_REQUIRED", "Facebook requiere volver a autorizar esta conexión.", 401);
    }
    const body = new URLSearchParams({ grant_type: "refresh_token", refresh_token: refreshToken });
    if (provider === "TIKTOK") {
      body.set("client_key", config.clientId);
      body.set("client_secret", config.clientSecret);
    } else {
      body.set("client_id", config.clientId);
      body.set("client_secret", config.clientSecret);
    }
    return this.requestJson(config.tokenEndpoint, {
      method: "POST",
      headers: { "content-type": "application/x-www-form-urlencoded", accept: "application/json" },
      body
    });
  }

  async getAccountSummary({ sessionToken, accountId }) {
    const session = await this.requireSession(sessionToken);
    const account = await this.repository.getAccount(accountId, session.ownerId, session.installationId);
    if (!account || account.provider !== session.provider) {
      throw new BrokerError("ACCOUNT_NOT_FOUND", "Cuenta no encontrada.", 404);
    }
    const { encryptedTokens, ...safe } = account;
    return safe;
  }

  async listAccounts(sessionToken) {
    const session = await this.requireSession(sessionToken);
    const accounts = await this.repository.listAccounts(session.ownerId, session.installationId);
    return accounts.filter(account => account.provider === session.provider);
  }

  async disconnect({ sessionToken, accountId }) {
    const session = await this.requireSession(sessionToken);
    const account = await this.repository.getAccount(
      accountId, session.ownerId, session.installationId
    );
    if (!account || account.provider !== session.provider) {
      throw new BrokerError("ACCOUNT_NOT_FOUND", "Cuenta no encontrada.", 404);
    }
    const tokens = decryptJson(account.encryptedTokens, this.encryptionKey);
    await this.revokeProviderToken(account.provider, tokens.accessToken);
    await this.repository.deleteAccount(accountId, session.ownerId, session.installationId);
    return { disconnected: true };
  }

  async requireSession(sessionToken) {
    if (!sessionToken || sessionToken.length > 256) throw new BrokerError("UNAUTHORIZED", "Sesión no válida.", 401);
    const session = await this.repository.getSession(sha256(sessionToken));
    if (!session || session.expiresAt < this.now()) throw new BrokerError("UNAUTHORIZED", "La sesión ha caducado.", 401);
    const anchorAccount = await this.repository.getAccount(
      session.accountId, session.ownerId, session.installationId
    );
    if (!anchorAccount) throw new BrokerError("UNAUTHORIZED", "La sesión ya no está vinculada a una cuenta activa.", 401);
    return { ...session, provider: anchorAccount.provider };
  }

  async exchangeAuthorizationCode(config, code, codeVerifier) {
    const body = new URLSearchParams({
      client_id: config.clientId,
      client_secret: config.clientSecret,
      code,
      redirect_uri: config.redirectUri
    });
    let endpoint = config.tokenEndpoint;
    let init;
    if (config.provider === "FACEBOOK") {
      const url = new URL(endpoint);
      url.search = body.toString();
      url.searchParams.set("grant_type", "authorization_code");
      endpoint = url.toString();
      init = { method: "GET", headers: { accept: "application/json" } };
    } else {
      body.set("grant_type", "authorization_code");
      if (config.provider === "TIKTOK") {
        body.set("client_key", config.clientId);
        body.delete("client_id");
        body.set("code_verifier", codeVerifier);
      } else if (config.provider === "YOUTUBE" && codeVerifier) {
        body.set("code_verifier", codeVerifier);
      }
      if (config.provider === "INSTAGRAM") {
        body.set("client_id", config.clientId);
      }
      init = {
        method: "POST",
        headers: { "content-type": "application/x-www-form-urlencoded", accept: "application/json" },
        body
      };
    }
    const result = await this.requestJson(endpoint, init);
    if (result.error || !result.access_token) throw providerFailure(result);
    if (config.provider === "INSTAGRAM" && result.access_token) {
      const longLivedUrl = new URL("https://graph.instagram.com/access_token");
      longLivedUrl.search = new URLSearchParams({
        grant_type: "ig_exchange_token",
        client_secret: config.clientSecret,
        access_token: result.access_token
      }).toString();
      const longLived = await this.requestJson(longLivedUrl, { method: "GET", headers: { accept: "application/json" } });
      if (longLived.access_token) return { ...result, ...longLived };
    }
    return result;
  }

  async fetchIdentities(config, accessToken) {
    if (config.provider === "FACEBOOK") {
      const url = new URL("https://graph.facebook.com/" + config.graphApiVersion + "/me/accounts");
      url.searchParams.set("fields", "id,name,access_token,tasks");
      url.searchParams.set("access_token", accessToken);
      const result = await this.requestJson(url, { method: "GET", headers: { accept: "application/json" } });
      const pages = Array.isArray(result.data) ? result.data : [];
      return pages
        .filter(page => Array.isArray(page.tasks) &&
          (page.tasks.includes("CREATE_CONTENT") || page.tasks.includes("MANAGE")))
        .filter(page => page.id && page.access_token)
        .map(page => ({ id: page.id, name: page.name, accessToken: page.access_token }));
    }

    const url = new URL(config.profileEndpoint);
    if (config.provider === "FACEBOOK") url.searchParams.set("access_token", accessToken);
    const result = await this.requestJson(url, {
      method: "GET",
      headers: { authorization: `Bearer ${accessToken}`, accept: "application/json" }
    });
    if (result.error) throw providerFailure(result);
    if (config.provider === "YOUTUBE") {
      const channel = result.items?.[0];
      return channel ? [{ id: channel.id, title: channel.snippet?.title }] : [];
    }
    if (config.provider === "TIKTOK") {
      return result.data?.user
        ? [{ id: result.data.user.open_id, name: result.data.user.display_name }] : [];
    }
    return result?.id || result?.user_id ? [result] : [];
  }

  async revokeProviderToken(provider, accessToken) {
    const config = this.provider(provider);
    if (!config.revokeEndpoint) return;
    const url = new URL(config.revokeEndpoint);
    if (provider === "YOUTUBE") url.searchParams.set("token", accessToken);
    const response = await this.fetch(url, {
      method: provider === "YOUTUBE" ? "POST" : "POST",
      headers: { "content-type": "application/x-www-form-urlencoded", accept: "application/json" },
      body: provider === "TIKTOK"
        ? new URLSearchParams({ client_key: config.clientId, client_secret: config.clientSecret, token: accessToken })
        : new URLSearchParams({ token: accessToken })
    });
    if (!response.ok && response.status !== 400) throw new BrokerError("REVOKE_FAILED", "El proveedor no pudo revocar el acceso.", 502);
  }

  provider(provider) {
    const config = this.providers[provider];
    if (!config) throw new BrokerError("PROVIDER_NOT_CONFIGURED", "El proveedor aún no está configurado.", 503);
    if (!isHttps(config.authorizationEndpoint) || !isHttps(config.tokenEndpoint) ||
        !isHttps(config.redirectUri) || !config.clientId || !config.clientSecret) {
      throw new BrokerError("PROVIDER_CONFIGURATION_INVALID", "La configuración OAuth del proveedor no es válida.", 503);
    }
    return config;
  }

  async requestJson(url, init) {
    const response = await this.fetch(url, { ...init, redirect: "error", signal: AbortSignal.timeout(15000) });
    const body = await readBoundedResponseText(response, 1024 * 1024);
    let value;
    try { value = JSON.parse(body); } catch { throw new BrokerError("PROVIDER_BAD_RESPONSE", "Respuesta no válida del proveedor.", 502); }
    if (!response.ok) throw providerFailure(value, response.status);
    return value;
  }
}

function providerFailure(value, status = 502) {
  const rawCode = String(value?.error?.code || value?.error || value?.error_description || "provider_error");
  const code = SAFE_PROVIDER_ERRORS.has(rawCode) ? rawCode : "provider_error";
  return new BrokerError("PROVIDER_" + code.toUpperCase(), "El proveedor rechazó la operación de autenticación.", status);
}

function boundedSeconds(value, fallback) {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? Math.min(Math.floor(n), 365 * 24 * 60 * 60) : fallback;
}

function requireIdentity(value, field) {
  if (typeof value !== "string" || value.length < 8 || value.length > 160) {
    throw new BrokerError("INVALID_IDENTITY", `${field} no es válido.`);
  }
}

function isHttps(value) {
  try {
    const url = new URL(value);
    return url.protocol === "https:" && Boolean(url.hostname) &&
      !url.username && !url.password && (!url.port || url.port === "443") &&
      !url.search && !url.hash;
  } catch { return false; }
}
