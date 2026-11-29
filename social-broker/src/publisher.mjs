import { readBoundedResponseText } from "./http-utils.mjs";
import { decryptJson, encryptJson, randomToken, sha256, validateEncryptionKey } from "./crypto.mjs";
import { BrokerError } from "./broker.mjs";

const DRAFT_TTL_MS = 10 * 60 * 1000;
const APPROVAL_TTL_MS = 60 * 1000;
const MAX_VIDEO_BYTES = 1_000_000_000;

export class ProviderApiError extends Error {
  constructor(status, code = "provider_error") {
    super("La plataforma rechazó la publicación.");
    this.name = "ProviderApiError";
    this.status = status;
    this.code = code;
  }
}

/**
 * Publication is always a two-step user flow: preview -> explicit approval -> publish.
 * The approval is single-use, bound to one account and one immutable content hash.
 */
export class SocialPublishingService {
  constructor({
    broker,
    repository,
    encryptionKey,
    mediaSourceHosts = [],
    fetchImpl = fetch,
    now = () => Date.now(),
    sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
  }) {
    if (!broker || !repository) throw new Error("Broker and repository are required");
    validateEncryptionKey(encryptionKey);
    this.broker = broker;
    this.repository = repository;
    this.encryptionKey = encryptionKey;
    this.mediaSourceHosts = new Set(mediaSourceHosts.map(x => String(x).toLowerCase()));
    this.fetch = fetchImpl;
    this.now = now;
    this.sleep = sleep;
  }

  async createPreview({ sessionToken, accountId, content }) {
    const session = await this.broker.requireSession(sessionToken);
    if (!(await this.repository.consumeRateLimit(
      `publish-preview:${session.installationId}`, Math.floor(this.now() / 60_000), 10
    ))) throw new BrokerError("RATE_LIMITED", "Demasiadas vistas previas. Espera un minuto.", 429);
    const account = await this.broker.getAccountSummary({ sessionToken, accountId });
    const normalized = normalizeContent(account.provider, content, this.mediaSourceHosts);
    const contentHash = sha256(JSON.stringify(normalized));
    const draft = {
      id: randomToken(24),
      ownerId: session.ownerId,
      installationId: session.installationId,
      accountId,
      provider: account.provider,
      contentHash,
      encryptedContent: encryptJson(normalized, this.encryptionKey),
      idempotencyKey: randomToken(24),
      expiresAt: this.now() + DRAFT_TTL_MS,
      createdAt: this.now()
    };
    await this.repository.saveDraft(draft);
    return {
      draftId: draft.id,
      provider: account.provider,
      destination: account.displayName,
      content: normalized,
      contentHash,
      expiresAt: draft.expiresAt,
      requiresExplicitApproval: true
    };
  }

  async approveDraft({ sessionToken, draftId, contentHash, userConfirmed }) {
    if (userConfirmed !== true) throw new BrokerError("APPROVAL_REQUIRED", "La publicación necesita confirmación expresa.");
    const session = await this.broker.requireSession(sessionToken);
    if (!(await this.repository.consumeRateLimit(
      `publish-approval:${session.installationId}`, Math.floor(this.now() / 60_000), 10
    ))) throw new BrokerError("RATE_LIMITED", "Demasiadas aprobaciones. Espera un minuto.", 429);
    const draft = await this.repository.getDraft(draftId, session.ownerId, session.installationId);
    if (!draft || draft.expiresAt < this.now() || draft.provider !== session.provider) {
      throw new BrokerError("DRAFT_EXPIRED", "La vista previa no existe, ha caducado o pertenece a otro conector.");
    }
    if (!constantHashMatch(draft.contentHash, contentHash)) {
      throw new BrokerError("CONTENT_CHANGED", "El contenido ha cambiado desde la vista previa. Genera otra vista previa.");
    }
    const approvalId = randomToken(24);
    const approval = {
      id: approvalId,
      draftId: draft.id,
      ownerId: session.ownerId,
      installationId: session.installationId,
      accountId: draft.accountId,
      contentHash: draft.contentHash,
      idempotencyKey: draft.idempotencyKey,
      expiresAt: this.now() + APPROVAL_TTL_MS,
      approvedAt: this.now()
    };
    await this.repository.saveApproval(approval);
    return { approvalId, expiresAt: approval.expiresAt, singleUse: true };
  }

  async publish({ sessionToken, approvalId }) {
    const session = await this.broker.requireSession(sessionToken);
    if (!(await this.repository.consumeRateLimit(
      `publish-execute:${session.installationId}`, Math.floor(this.now() / 60_000), 5
    ))) throw new BrokerError("RATE_LIMITED", "Has alcanzado el límite de publicaciones por minuto.", 429);
    const approval = await this.repository.getApproval(approvalId);
    if (!approval || approval.ownerId !== session.ownerId ||
        approval.installationId !== session.installationId ||
        approval.expiresAt < this.now()) {
      throw new BrokerError("APPROVAL_INVALID", "La aprobación no existe, ha caducado o no pertenece a esta instalación.");
    }
    const draft = await this.repository.getDraft(
      approval.draftId, session.ownerId, session.installationId
    );
    if (!draft || draft.expiresAt < this.now() || draft.provider !== session.provider ||
        draft.accountId !== approval.accountId ||
        !constantHashMatch(draft.contentHash, approval.contentHash)) {
      throw new BrokerError("DRAFT_INVALID", "La vista previa ya no está disponible.");
    }

    const existing = await this.repository.getReceipt(draft.idempotencyKey);
    if (existing) return existing;

    const consumed = await this.repository.consumeApproval(approvalId);
    if (!consumed) {
      const raced = await this.repository.getReceipt(draft.idempotencyKey);
      if (raced) return raced;
      throw new BrokerError("APPROVAL_ALREADY_USED", "Esta aprobación ya se ha utilizado.");
    }

    const account = await this.broker.getAccountSummary({ sessionToken, accountId: draft.accountId });
    const accessToken = await this.broker.getValidAccessToken({ sessionToken, accountId: draft.accountId });
    const pendingReceipt = {
      ownerId: session.ownerId,
      accountId: draft.accountId,
      idempotencyKey: draft.idempotencyKey,
      status: "PENDING",
      externalId: null,
      canonicalUrl: null,
      result: { provider: draft.provider },
      createdAt: this.now()
    };
    const created = await this.repository.createReceiptIfAbsent(draft.idempotencyKey, pendingReceipt);
    if (!created) return (await this.repository.getReceipt(draft.idempotencyKey)) || pendingReceipt;

    const content = decryptJson(draft.encryptedContent, this.encryptionKey);
    let receipt;
    try {
      const result = await this.publishProvider({
        provider: draft.provider,
        providerAccountId: account.providerAccountId,
        accessToken,
        content
      });
      receipt = {
        ...pendingReceipt,
        status: result.status || "PUBLISHED",
        externalId: result.externalId || null,
        canonicalUrl: result.canonicalUrl || null,
        result: { provider: draft.provider, message: result.message || "Solicitud aceptada por la plataforma." }
      };
    } catch (error) {
      const definiteRejection = error instanceof ProviderApiError && error.status >= 400 && error.status < 500;
      receipt = {
        ...pendingReceipt,
        status: definiteRejection ? "FAILED" : "UNKNOWN",
        result: {
          provider: draft.provider,
          message: definiteRejection
            ? "La plataforma rechazó la publicación; revisa permisos y contenido."
            : "No se pudo confirmar el resultado. No se reintentará automáticamente."
        }
      };
    }
    await this.repository.saveReceipt(draft.idempotencyKey, receipt);
    await this.repository.deleteDraft(draft.id);
    return receipt;
  }


  async getPublishStatus({ sessionToken, idempotencyKey }) {
    const session = await this.broker.requireSession(sessionToken);
    if (!(await this.repository.consumeRateLimit(
      `tiktok-status:${session.installationId}`, Math.floor(this.now() / 60_000), 20
    ))) throw new BrokerError("RATE_LIMITED", "Límite de consultas de estado alcanzado. Espera un minuto.", 429);
    if (!/^[A-Za-z0-9_-]{24,64}$/.test(String(idempotencyKey || ""))) {
      throw new BrokerError("INVALID_RECEIPT_ID", "Identificador de publicación no válido.");
    }
    const receipt = await this.repository.getReceipt(idempotencyKey);
    if (!receipt || receipt.ownerId !== session.ownerId ||
        receipt.result?.provider !== session.provider) {
      throw new BrokerError("RECEIPT_NOT_FOUND", "Publicación no encontrada.", 404);
    }
    if (receipt.status !== "PENDING" || receipt.result?.provider !== "TIKTOK") return receipt;
    const account = await this.broker.getAccountSummary({
      sessionToken,
      accountId: receipt.accountId
    });
    const accessToken = await this.broker.getValidAccessToken({
      sessionToken,
      accountId: receipt.accountId
    });
    const publishId = receipt.externalId;
    if (!publishId) return receipt;
    const result = await this.requestJson("https://open.tiktokapis.com/v2/post/publish/status/fetch/", {
      method: "POST",
      headers: { authorization: `Bearer ${accessToken}`, "content-type": "application/json; charset=UTF-8" },
      body: JSON.stringify({ publish_id: publishId })
    });
    const status = result.data?.status;
    let updated = receipt;
    if (status === "PUBLISH_COMPLETE") {
      const publicIds = result.data?.publicaly_available_post_id || [];
      updated = {
        ...receipt,
        status: "PUBLISHED",
        externalId: publicIds[0] ? String(publicIds[0]) : publishId,
        result: { provider: "TIKTOK", message: "TikTok ha completado la publicación." }
      };
    } else if (status === "FAILED") {
      updated = {
        ...receipt,
        status: "FAILED",
        result: { provider: "TIKTOK", message: "TikTok no pudo publicar el contenido." }
      };
    } else {
      updated = {
        ...receipt,
        status: "PENDING",
        result: {
          provider: "TIKTOK",
          message: status === "PROCESSING_DOWNLOAD"
            ? "TikTok está descargando el vídeo."
            : "TikTok sigue procesando el contenido."
        }
      };
    }
    await this.repository.saveReceipt(idempotencyKey, updated);
    return updated;
  }

  async publishProvider({ provider, providerAccountId, accessToken, content }) {
    switch (provider) {
      case "FACEBOOK": return this.publishFacebook(providerAccountId, accessToken, content);
      case "INSTAGRAM": return this.publishInstagram(providerAccountId, accessToken, content);
      case "TIKTOK": return this.publishTikTok(accessToken, content);
      case "YOUTUBE": return this.publishYouTube(accessToken, content);
      default: throw new BrokerError("PROVIDER_UNSUPPORTED", "Este proveedor no admite publicaciones.");
    }
  }

  async publishFacebook(pageId, accessToken, content) {
    const url = new URL(`https://graph.facebook.com/v27.0/${encodeURIComponent(pageId)}/feed`);
    const body = new URLSearchParams({ message: content.text, access_token: accessToken });
    if (content.linkUrl) body.set("link", content.linkUrl);
    const result = await this.requestJson(url, {
      method: "POST",
      headers: { "content-type": "application/x-www-form-urlencoded", accept: "application/json" },
      body
    });
    if (!result.id) throw new ProviderApiError(502, "missing_post_id");
    return {
      status: "PUBLISHED",
      externalId: result.id,
      canonicalUrl: `https://www.facebook.com/${encodeURIComponent(result.id)}`,
      message: "Publicación creada en la página."
    };
  }

  async publishInstagram(igUserId, accessToken, content) {
    const base = `https://graph.instagram.com/v27.0/${encodeURIComponent(igUserId)}`;
    const createBody = new URLSearchParams({ caption: content.caption || "" });
    if (content.type === "IMAGE") createBody.set("image_url", content.mediaUrl);
    else {
      createBody.set("media_type", "REELS");
      createBody.set("video_url", content.mediaUrl);
    }
    const container = await this.requestJson(`${base}/media`, {
      method: "POST",
      headers: { authorization: `Bearer ${accessToken}`, "content-type": "application/x-www-form-urlencoded" },
      body: createBody
    });
    if (!container.id) throw new ProviderApiError(502, "missing_container_id");

    let finished = false;
    for (let attempt = 0; attempt < 20; attempt++) {
      const status = await this.requestJson(
        `https://graph.instagram.com/v27.0/${encodeURIComponent(container.id)}?fields=status_code`,
        { method: "GET", headers: { authorization: `Bearer ${accessToken}` } }
      );
      if (status.status_code === "FINISHED") { finished = true; break; }
      if (status.status_code === "ERROR" || status.status_code === "EXPIRED") {
        throw new ProviderApiError(422, "media_processing_failed");
      }
      await this.sleep(1500);
    }
    if (!finished) throw new Error("Instagram media processing outcome is not yet confirmed.");

    const published = await this.requestJson(`${base}/media_publish`, {
      method: "POST",
      headers: { authorization: `Bearer ${accessToken}`, "content-type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ creation_id: container.id })
    });
    if (!published.id) throw new ProviderApiError(502, "missing_media_id");
    const details = await this.requestJson(
      `https://graph.instagram.com/v27.0/${encodeURIComponent(published.id)}?fields=id,permalink`,
      { method: "GET", headers: { authorization: `Bearer ${accessToken}` } }
    );
    return {
      status: "PUBLISHED",
      externalId: published.id,
      canonicalUrl: details.permalink || null,
      message: "Contenido publicado en Instagram."
    };
  }

  async publishTikTok(accessToken, content) {
    const creator = await this.requestJson("https://open.tiktokapis.com/v2/post/publish/creator_info/query/", {
      method: "POST",
      headers: { authorization: `Bearer ${accessToken}`, "content-type": "application/json; charset=UTF-8" },
      body: "{}"
    });
    const allowed = creator.data?.privacy_level_options || [];
    if (!allowed.includes(content.privacyLevel)) {
      throw new ProviderApiError(422, "privacy_level_not_allowed");
    }
    const result = await this.requestJson("https://open.tiktokapis.com/v2/post/publish/video/init/", {
      method: "POST",
      headers: { authorization: `Bearer ${accessToken}`, "content-type": "application/json; charset=UTF-8" },
      body: JSON.stringify({
        post_info: {
          title: content.title,
          privacy_level: content.privacyLevel,
          disable_comment: content.disableComment,
          disable_duet: content.disableDuet,
          disable_stitch: content.disableStitch,
          brand_content_toggle: content.brandContentToggle,
          brand_organic_toggle: content.brandOrganicToggle,
          is_aigc: content.isAigc
        },
        source_info: {
          source: "PULL_FROM_URL",
          video_url: content.mediaUrl
        }
      })
    });
    if (!result.data?.publish_id) throw new ProviderApiError(502, "missing_publish_id");
    return {
      status: "PENDING",
      externalId: result.data.publish_id,
      canonicalUrl: null,
      message: "TikTok ha aceptado la solicitud; el procesamiento continúa en la plataforma."
    };
  }

  async publishYouTube(accessToken, content) {
    const metadata = {
      snippet: { title: content.title, description: content.description || "" },
      status: { privacyStatus: content.privacyStatus }
    };
    const init = await this.fetch("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status", {
      method: "POST",
      redirect: "error",
      headers: {
        authorization: `Bearer ${accessToken}`,
        "content-type": "application/json; charset=UTF-8",
        "x-upload-content-type": content.mimeType
      },
      body: JSON.stringify(metadata),
      signal: AbortSignal.timeout(30_000)
    });
    if (!init.ok) throw new ProviderApiError(init.status, "youtube_upload_init_failed");
    const uploadUrl = init.headers.get("location");
    let uploadUri;
    try { uploadUri = new URL(uploadUrl); } catch { throw new ProviderApiError(502, "invalid_upload_location"); }
    if (uploadUri.protocol !== "https:" || uploadUri.hostname !== "www.googleapis.com" ||
        !uploadUri.pathname.startsWith("/upload/youtube/v3/videos") ||
        uploadUri.username || uploadUri.password) {
      throw new ProviderApiError(502, "invalid_upload_location");
    }

    const source = await this.fetch(content.mediaUrl, {
      method: "GET", redirect: "error", signal: AbortSignal.timeout(60_000)
    });
    if (!source.ok || !source.body) throw new ProviderApiError(source.status || 502, "media_source_unavailable");
    const sourceMime = (source.headers.get("content-type") || "").split(";")[0].trim();
    if (sourceMime && !sourceMime.startsWith("video/")) throw new ProviderApiError(415, "media_source_not_video");
    const contentLength = Number(source.headers.get("content-length") || 0);
    if (contentLength > MAX_VIDEO_BYTES) throw new ProviderApiError(413, "video_too_large");
    let streamedBytes = 0;
    const boundedBody = source.body.pipeThrough(new TransformStream({
      transform(chunk, controller) {
        streamedBytes += chunk.byteLength;
        if (streamedBytes > MAX_VIDEO_BYTES) throw new Error("Video exceeds broker upload limit.");
        controller.enqueue(chunk);
      }
    }));
    const upload = await this.fetch(uploadUri.toString(), {
      method: "PUT",
      redirect: "error",
      headers: { "content-type": content.mimeType },
      body: boundedBody,
      duplex: "half",
      signal: AbortSignal.timeout(10 * 60_000)
    });
    const text = await readBoundedResponseText(upload, 64 * 1024);
    let result = {};
    try { result = JSON.parse(text); } catch { /* handled below */ }
    if (!upload.ok || !result.id) throw new ProviderApiError(upload.status || 502, "youtube_upload_failed");
    return {
      status: "PUBLISHED",
      externalId: result.id,
      canonicalUrl: `https://www.youtube.com/watch?v=${encodeURIComponent(result.id)}`,
      message: "Vídeo subido al canal de YouTube."
    };
  }

  async requestJson(url, init) {
    const response = await this.fetch(url, {
      ...init,
      redirect: "error",
      signal: AbortSignal.timeout(30_000)
    });
    const text = await readBoundedResponseText(response, 1024 * 1024);
    let value;
    try { value = JSON.parse(text); } catch { throw new ProviderApiError(response.status || 502, "invalid_provider_response"); }
    const providerError = value.error && typeof value.error === "object"
      ? value.error.code && value.error.code !== "ok"
      : Boolean(value.error);
    if (!response.ok || providerError) throw new ProviderApiError(response.status || 502, "provider_rejected");
    return value;
  }
}

function normalizeContent(provider, input, mediaSourceHosts) {
  if (!input || typeof input !== "object" || Array.isArray(input)) {
    throw new BrokerError("INVALID_CONTENT", "Contenido de publicación no válido.");
  }
  const type = String(input.type || "").toUpperCase();
  const text = String(input.text || "");
  const caption = String(input.caption || "");
  const title = String(input.title || "");
  const description = String(input.description || "");
  const mediaUrl = input.mediaUrl ? validateMediaUrl(input.mediaUrl, mediaSourceHosts) : null;

  if (provider === "FACEBOOK") {
    if (!["TEXT", "LINK"].includes(type) || !text.trim() || text.length > 10_000) {
      throw new BrokerError("INVALID_CONTENT", "Facebook admite publicaciones de texto o enlace en esta fase.");
    }
    const linkUrl = type === "LINK" ? validateHttpsUrl(input.linkUrl) : null;
    return { type, text, linkUrl };
  }
  if (provider === "INSTAGRAM") {
    if (!["IMAGE", "VIDEO"].includes(type) || !mediaUrl || caption.length > 2_200) {
      throw new BrokerError("INVALID_CONTENT", "Instagram requiere una imagen o vídeo y un texto de hasta 2.200 caracteres.");
    }
    return { type, mediaUrl, caption };
  }
  if (provider === "TIKTOK") {
    if (type !== "VIDEO" || !mediaUrl || !title.trim() || title.length > 2_200) {
      throw new BrokerError("INVALID_CONTENT", "TikTok requiere un vídeo y un texto de hasta 2.200 caracteres.");
    }
    const privacyLevel = String(input.privacyLevel || "");
    if (!privacyLevel) throw new BrokerError("INVALID_CONTENT", "Selecciona la privacidad de TikTok.");
    return {
      type, mediaUrl, title, privacyLevel,
      disableComment: input.disableComment === true,
      disableDuet: input.disableDuet === true,
      disableStitch: input.disableStitch === true,
      brandContentToggle: input.brandContentToggle === true,
      brandOrganicToggle: input.brandOrganicToggle === true,
      isAigc: input.isAigc === true
    };
  }
  if (provider === "YOUTUBE") {
    if (type !== "VIDEO" || !mediaUrl || !title.trim() || title.length > 100 ||
        description.length > 5_000) {
      throw new BrokerError("INVALID_CONTENT", "YouTube requiere un vídeo, un título de hasta 100 caracteres y una descripción de hasta 5.000.");
    }
    const privacyStatus = String(input.privacyStatus || "private");
    if (!["public", "private", "unlisted"].includes(privacyStatus)) {
      throw new BrokerError("INVALID_CONTENT", "Privacidad de YouTube no válida.");
    }
    const mimeType = String(input.mimeType || "video/mp4");
    if (!mimeType.startsWith("video/")) throw new BrokerError("INVALID_CONTENT", "El archivo debe ser un vídeo.");
    return { type, mediaUrl, title, description, privacyStatus, mimeType };
  }
  throw new BrokerError("PROVIDER_UNSUPPORTED", "Proveedor no compatible.");
}

function validateMediaUrl(value, allowlist) {
  const url = validateHttpsUrl(value);
  if (!allowlist.has(url.hostname.toLowerCase())) {
    throw new BrokerError("MEDIA_HOST_NOT_ALLOWED", "El dominio del archivo multimedia no está autorizado.");
  }
  return url.toString();
}

function validateHttpsUrl(value) {
  try {
    const url = new URL(value);
    if (url.protocol !== "https:" || !url.hostname || url.username || url.password ||
        (url.port && url.port !== "443") || url.hash) throw new Error("invalid");
    return url;
  } catch {
    throw new BrokerError("INVALID_MEDIA_URL", "La dirección multimedia debe ser HTTPS y válida.");
  }
}

function constantHashMatch(a, b) {
  return typeof a === "string" && typeof b === "string" && a.length === b.length &&
    Buffer.from(a).equals(Buffer.from(b));
}
