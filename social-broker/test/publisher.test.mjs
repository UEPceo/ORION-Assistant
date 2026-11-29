import test from "node:test";
import assert from "node:assert/strict";
import { MemoryBrokerRepository } from "../src/broker.mjs";
import { SocialPublishingService } from "../src/publisher.mjs";

const key = Buffer.alloc(32, 9);
const sessionToken = "session-token-abcdefghijklmnopqrstuvwxyz-123456";
const accountId = "social-account-1234567890";

function setup(fetchImpl = async () => new Response(JSON.stringify({ id: "page_1_post_2" }), {
  status: 200, headers: { "content-type": "application/json" }
})) {
  const repository = new MemoryBrokerRepository();
  const broker = {
    async requireSession() {
      return { ownerId: "owner-0001", installationId: "install-0001", accountId, provider: "FACEBOOK" };
    },
    async getAccountSummary() {
      return {
        id: accountId, ownerId: "owner-0001", installationId: "install-0001",
        provider: "FACEBOOK", providerAccountId: "page_123", displayName: "PescaIA Página"
      };
    },
    async getValidAccessToken() { return "provider-token-secret"; }
  };
  const publisher = new SocialPublishingService({
    broker, repository, encryptionKey: key, fetchImpl, now: () => 1_000_000
  });
  return { repository, publisher };
}

test("Facebook publishing requires a matching explicit approval and publishes once", async () => {
  let calls = 0;
  const { repository, publisher } = setup(async (url, init) => {
    calls++;
    assert.match(String(url), /graph\.facebook\.com\/v27\.0\/page_123\/feed/);
    assert.equal(init.method, "POST");
    assert.equal(new URLSearchParams(init.body).get("message"), "Aviso de pesca responsable");
    return new Response(JSON.stringify({ id: "page_123_post_456" }), {
      status: 200, headers: { "content-type": "application/json" }
    });
  });
  const preview = await publisher.createPreview({
    sessionToken, accountId,
    content: { type: "TEXT", text: "Aviso de pesca responsable" }
  });
  assert.equal(preview.requiresExplicitApproval, true);
  assert.equal(preview.destination, "PescaIA Página");
  assert.equal(repository.publishDrafts.size, 1);

  await assert.rejects(
    publisher.approveDraft({
      sessionToken, draftId: preview.draftId, contentHash: preview.contentHash, userConfirmed: false
    }),
    error => error.code === "APPROVAL_REQUIRED"
  );
  await assert.rejects(
    publisher.approveDraft({
      sessionToken, draftId: preview.draftId, contentHash: "tampered", userConfirmed: true
    }),
    error => error.code === "CONTENT_CHANGED"
  );

  const approval = await publisher.approveDraft({
    sessionToken, draftId: preview.draftId, contentHash: preview.contentHash, userConfirmed: true
  });
  const receipt = await publisher.publish({ sessionToken, approvalId: approval.approvalId });
  assert.equal(receipt.status, "PUBLISHED");
  assert.equal(receipt.externalId, "page_123_post_456");
  assert.equal(calls, 1);
  assert.equal(repository.publishDrafts.size, 0);
  await assert.rejects(
    publisher.publish({ sessionToken, approvalId: approval.approvalId }),
    error => error.code === "APPROVAL_INVALID"
  );
});

test("media-based connectors reject unapproved or non-allowlisted media hosts", async () => {
  const { publisher } = setup();
  await assert.rejects(
    publisher.createPreview({
      sessionToken, accountId,
      content: { type: "VIDEO", title: "Reel", mediaUrl: "https://cdn.example.net/video.mp4", privacyLevel: "SELF_ONLY" }
    }),
    error => error.code === "MEDIA_HOST_NOT_ALLOWED"
  );
});

test("media source URLs reject cleartext and user-info URLs", async () => {
  const { publisher } = setup();
  await assert.rejects(
    publisher.createPreview({
      sessionToken, accountId,
      content: { type: "LINK", text: "x", linkUrl: "http://example.com" }
    }),
    error => error.code === "INVALID_MEDIA_URL"
  );
});


test("TikTok Direct Post stays pending until status endpoint confirms publication", async () => {
  const repository = new MemoryBrokerRepository();
  const broker = {
    async requireSession() {
      return { ownerId: "owner-0001", installationId: "install-0001", accountId, provider: "TIKTOK" };
    },
    async getAccountSummary() {
      return {
        id: accountId, ownerId: "owner-0001", installationId: "install-0001",
        provider: "TIKTOK", providerAccountId: "tt-user-1", displayName: "Creator"
      };
    },
    async getValidAccessToken() { return "tiktok-token"; }
  };
  let statusCalls = 0;
  const publisher = new SocialPublishingService({
    broker, repository, encryptionKey: key, mediaSourceHosts: ["media.example.com"],
    fetchImpl: async (url, init) => {
      if (String(url).includes("creator_info/query")) {
        return new Response(JSON.stringify({
          data: { privacy_level_options: ["SELF_ONLY"] },
          error: { code: "ok", message: "" }
        }), { status: 200 });
      }
      if (String(url).includes("video/init")) {
        const payload = JSON.parse(init.body);
        assert.equal(payload.post_info.brand_content_toggle, true);
        assert.equal(payload.post_info.brand_organic_toggle, false);
        assert.equal(payload.post_info.is_aigc, true);
        return new Response(JSON.stringify({
          data: { publish_id: "v_pub_url~v2.123456789" },
          error: { code: "ok", message: "" }
        }), { status: 200 });
      }
      if (String(url).includes("status/fetch")) {
        statusCalls++;
        return new Response(JSON.stringify({
          data: { status: "PUBLISH_COMPLETE", publicaly_available_post_id: ["post-123"] },
          error: { code: "ok", message: "" }
        }), { status: 200 });
      }
      throw new Error("Unexpected TikTok endpoint");
    }
  });
  const preview = await publisher.createPreview({
    sessionToken, accountId,
    content: {
      type: "VIDEO",
      mediaUrl: "https://media.example.com/clip.mp4",
      title: "Pesca responsable",
      privacyLevel: "SELF_ONLY",
      brandContentToggle: true,
      brandOrganicToggle: false,
      isAigc: true
    }
  });
  const approval = await publisher.approveDraft({
    sessionToken, draftId: preview.draftId, contentHash: preview.contentHash, userConfirmed: true
  });
  const pending = await publisher.publish({ sessionToken, approvalId: approval.approvalId });
  assert.equal(pending.status, "PENDING");
  assert.ok(pending.idempotencyKey);
  const completed = await publisher.getPublishStatus({
    sessionToken, idempotencyKey: pending.idempotencyKey
  });
  assert.equal(completed.status, "PUBLISHED");
  assert.equal(completed.externalId, "post-123");
  assert.equal(statusCalls, 1);
});


test("Instagram image publishing waits for container readiness before publishing", async () => {
  const repository = new MemoryBrokerRepository();
  const broker = {
    async requireSession() { return { ownerId: "owner-0001", installationId: "install-0001", accountId, provider: "INSTAGRAM" }; },
    async getAccountSummary() {
      return { id: accountId, ownerId: "owner-0001", installationId: "install-0001",
        provider: "INSTAGRAM", providerAccountId: "ig-user-1", displayName: "PescaIA" };
    },
    async getValidAccessToken() { return "instagram-token"; }
  };
  const calls = [];
  const publisher = new SocialPublishingService({
    broker, repository, encryptionKey: key, mediaSourceHosts: ["media.example.com"],
    sleep: async () => {},
    fetchImpl: async (url, init) => {
      calls.push(String(url));
      if (String(url).endsWith("/media")) return new Response(JSON.stringify({ id: "container-1" }), { status: 200 });
      if (String(url).includes("container-1?fields=status_code")) return new Response(JSON.stringify({ status_code: "FINISHED" }), { status: 200 });
      if (String(url).endsWith("/media_publish")) return new Response(JSON.stringify({ id: "ig-media-1" }), { status: 200 });
      if (String(url).includes("ig-media-1?fields=id,permalink")) {
        return new Response(JSON.stringify({ id: "ig-media-1", permalink: "https://www.instagram.com/p/abc123/" }), { status: 200 });
      }
      throw new Error("Unexpected Instagram endpoint");
    }
  });
  const preview = await publisher.createPreview({
    sessionToken, accountId,
    content: { type: "IMAGE", mediaUrl: "https://media.example.com/post.jpg", caption: "Pesca responsable" }
  });
  const approval = await publisher.approveDraft({
    sessionToken, draftId: preview.draftId, contentHash: preview.contentHash, userConfirmed: true
  });
  const receipt = await publisher.publish({ sessionToken, approvalId: approval.approvalId });
  assert.equal(receipt.status, "PUBLISHED");
  assert.equal(receipt.canonicalUrl, "https://www.instagram.com/p/abc123/");
  assert.ok(calls.some(url => url.endsWith("/media_publish")));
});

test("YouTube resumable upload uses only Google upload host and a bounded video stream", async () => {
  const repository = new MemoryBrokerRepository();
  const broker = {
    async requireSession() { return { ownerId: "owner-0001", installationId: "install-0001", accountId, provider: "YOUTUBE" }; },
    async getAccountSummary() {
      return { id: accountId, ownerId: "owner-0001", installationId: "install-0001",
        provider: "YOUTUBE", providerAccountId: "channel-1", displayName: "ORION Channel" };
    },
    async getValidAccessToken() { return "youtube-token"; }
  };
  const calls = [];
  const publisher = new SocialPublishingService({
    broker, repository, encryptionKey: key, mediaSourceHosts: ["media.example.com"],
    fetchImpl: async (url, init = {}) => {
      calls.push({ url: String(url), init });
      if (String(url).includes("uploadType=resumable")) {
        return new Response("", {
          status: 200,
          headers: { location: "https://www.googleapis.com/upload/youtube/v3/videos?upload_id=abc" }
        });
      }
      if (String(url).startsWith("https://media.example.com/")) {
        return new Response(new Uint8Array([1, 2, 3, 4]), {
          status: 200, headers: { "content-type": "video/mp4", "content-length": "4" }
        });
      }
      if (String(url).includes("upload_id=abc")) {
        return new Response(JSON.stringify({ id: "youtube-video-1" }), { status: 200 });
      }
      throw new Error("Unexpected YouTube endpoint");
    }
  });
  const preview = await publisher.createPreview({
    sessionToken, accountId,
    content: {
      type: "VIDEO", mediaUrl: "https://media.example.com/clip.mp4",
      title: "Surfcasting", description: "Consejos", privacyStatus: "private", mimeType: "video/mp4"
    }
  });
  const approval = await publisher.approveDraft({
    sessionToken, draftId: preview.draftId, contentHash: preview.contentHash, userConfirmed: true
  });
  const receipt = await publisher.publish({ sessionToken, approvalId: approval.approvalId });
  assert.equal(receipt.status, "PUBLISHED");
  assert.equal(receipt.externalId, "youtube-video-1");
  assert.ok(calls.some(call => call.init.method === "PUT" && call.url.includes("www.googleapis.com")));
});


test("publish approvals and receipts cannot cross provider sessions", async () => {
  const repository = new MemoryBrokerRepository();
  let activeProvider = "FACEBOOK";
  const broker = {
    async requireSession() {
      return { ownerId: "owner-0001", installationId: "install-0001", accountId, provider: activeProvider };
    },
    async getAccountSummary() {
      return { id: accountId, ownerId: "owner-0001", installationId: "install-0001",
        provider: "FACEBOOK", providerAccountId: "page_123", displayName: "PescaIA Página" };
    },
    async getValidAccessToken() { return "provider-token"; }
  };
  const publisher = new SocialPublishingService({
    broker, repository, encryptionKey: key, now: () => 1_000_000
  });
  const preview = await publisher.createPreview({
    sessionToken, accountId,
    content: { type: "TEXT", text: "Aviso de pesca responsable" }
  });
  activeProvider = "YOUTUBE";
  await assert.rejects(
    publisher.approveDraft({
      sessionToken, draftId: preview.draftId, contentHash: preview.contentHash, userConfirmed: true
    }),
    error => error.code === "DRAFT_EXPIRED"
  );
  await repository.saveReceipt("receipt-cross-provider-123456", {
    ownerId: "owner-0001", accountId, status: "PUBLISHED",
    externalId: "page-post-1", canonicalUrl: null,
    result: { provider: "FACEBOOK" }, createdAt: 1_000_000
  });
  await assert.rejects(
    publisher.getPublishStatus({ sessionToken, idempotencyKey: "receipt-cross-provider-123456" }),
    error => error.code === "RECEIPT_NOT_FOUND"
  );
});
