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
      return { ownerId: "owner-0001", installationId: "install-0001", accountId };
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
      return { ownerId: "owner-0001", installationId: "install-0001", accountId };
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
    fetchImpl: async (url) => {
      if (String(url).includes("creator_info/query")) {
        return new Response(JSON.stringify({
          data: { privacy_level_options: ["SELF_ONLY"] },
          error: { code: "ok", message: "" }
        }), { status: 200 });
      }
      if (String(url).includes("video/init")) {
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
      privacyLevel: "SELF_ONLY"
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
