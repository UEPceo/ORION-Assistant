import test from "node:test";
import assert from "node:assert/strict";
import { PostgresBrokerRepository } from "../src/postgres-repository.mjs";

test("PostgreSQL draft persistence stores the encryptedContent envelope", async () => {
  let captured;
  const pool = {
    async query(sql, values) {
      captured = { sql, values };
      return { rows: [], rowCount: 1 };
    }
  };
  const repository = new PostgresBrokerRepository(pool);
  const encryptedContent = {
    version: 1,
    iv: "base64-iv",
    ciphertext: "base64-ciphertext",
    tag: "base64-tag"
  };
  await repository.saveDraft({
    id: "draft-12345678",
    ownerId: "owner-12345678",
    installationId: "install-12345678",
    accountId: "account-12345678",
    provider: "YOUTUBE",
    contentHash: "sha256-hash",
    encryptedContent,
    idempotencyKey: "idempotency-12345678",
    expiresAt: 2_000_000,
    createdAt: 1_000_000
  });
  assert.match(captured.sql, /encrypted_content/);
  assert.equal(captured.values[6], encryptedContent);
  assert.notEqual(captured.values[6], undefined);
});

test("PostgreSQL draft retrieval maps encrypted_content back to encryptedContent", async () => {
  const encryptedContent = { version: 1, ciphertext: "ciphertext" };
  const pool = {
    async query() {
      return {
        rows: [{
          id: "draft-12345678",
          owner_id: "owner-12345678",
          installation_id: "install-12345678",
          account_id: "account-12345678",
          provider: "YOUTUBE",
          content_hash: "sha256-hash",
          encrypted_content: encryptedContent,
          idempotency_key: "idempotency-12345678",
          expires_at: new Date(2_000_000),
          created_at: new Date(1_000_000)
        }]
      };
    }
  };
  const draft = await new PostgresBrokerRepository(pool).getDraft(
    "draft-12345678", "owner-12345678", "install-12345678"
  );
  assert.deepEqual(draft.encryptedContent, encryptedContent);
});
