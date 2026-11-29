/**
 * PostgreSQL adapter. Inject a pg-compatible Pool/Client; this module has no driver
 * dependency so the host chooses and pins its supported PostgreSQL client.
 */
export class PostgresBrokerRepository {
  constructor(pool) {
    if (!pool || typeof pool.query !== "function") throw new Error("A PostgreSQL-compatible pool is required");
    this.pool = pool;
  }

  async consumeRateLimit(bucketKey, windowStart, limit) {
    const r = await this.pool.query(
      `INSERT INTO social_api_rate_limits (bucket_key, window_start, request_count)
       VALUES ($1,$2,1)
       ON CONFLICT (bucket_key, window_start) DO UPDATE
       SET request_count = social_api_rate_limits.request_count + 1
       RETURNING request_count`,
      [bucketKey, windowStart]
    );
    return Number(r.rows[0]?.request_count || 0) <= limit;
  }

  async createTransaction(v) {
    await this.pool.query(
      `INSERT INTO social_oauth_transactions
       (state_hash, owner_id, provider, installation_id, redirect_uri, encrypted_code_verifier, expires_at, created_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8)`,
      [v.stateHash, v.ownerId, v.provider, v.installationId, v.redirectUri,
        v.encryptedCodeVerifier, new Date(v.expiresAt), new Date(v.createdAt)]
    );
  }

  async consumeTransaction(stateHash) {
    const r = await this.pool.query(
      `DELETE FROM social_oauth_transactions WHERE state_hash=$1 AND expires_at > NOW()
       RETURNING state_hash, owner_id, provider, installation_id, redirect_uri,
                 encrypted_code_verifier, expires_at, created_at`,
      [stateHash]
    );
    const x = r.rows[0];
    return x ? {
      stateHash: x.state_hash, ownerId: x.owner_id, provider: x.provider,
      installationId: x.installation_id, redirectUri: x.redirect_uri,
      encryptedCodeVerifier: x.encrypted_code_verifier,
      expiresAt: new Date(x.expires_at).getTime(),
      createdAt: new Date(x.created_at).getTime()
    } : null;
  }

  async saveAccount(v) {
    const result = await this.pool.query(
      `INSERT INTO social_accounts
       (id, owner_id, installation_id, provider, provider_account_id, display_name, scopes,
        encrypted_tokens, created_at, updated_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10)
       ON CONFLICT (owner_id, provider, provider_account_id) DO UPDATE SET
       installation_id=EXCLUDED.installation_id, display_name=EXCLUDED.display_name,
       scopes=EXCLUDED.scopes, encrypted_tokens=EXCLUDED.encrypted_tokens, updated_at=EXCLUDED.updated_at
       RETURNING id`,
      [v.id, v.ownerId, v.installationId, v.provider, v.providerAccountId, v.displayName,
        v.scopes, v.encryptedTokens, new Date(v.createdAt), new Date(v.updatedAt)]
    );
    return result.rows[0]?.id || v.id;
  }

  async getAccount(id, ownerId, installationId) {
    const r = await this.pool.query(
      `SELECT * FROM social_accounts WHERE id=$1 AND owner_id=$2 AND installation_id=$3 LIMIT 1`, [id, ownerId, installationId]
    );
    return r.rows[0] ? mapAccount(r.rows[0]) : null;
  }

  async listAccounts(ownerId, installationId) {
    const r = await this.pool.query(
      `SELECT id, owner_id, installation_id, provider, provider_account_id, display_name,
              scopes, created_at, updated_at
       FROM social_accounts WHERE owner_id=$1 AND installation_id=$2 ORDER BY created_at DESC`, [ownerId, installationId]
    );
    return r.rows.map(x => ({
      id: x.id, ownerId: x.owner_id, installationId: x.installation_id,
      provider: x.provider, providerAccountId: x.provider_account_id,
      displayName: x.display_name, scopes: x.scopes,
      createdAt: new Date(x.created_at).getTime(), updatedAt: new Date(x.updated_at).getTime()
    }));
  }

  async deleteAccount(id, ownerId, installationId) {
    const r = await this.pool.query(
      `DELETE FROM social_accounts WHERE id=$1 AND owner_id=$2 AND installation_id=$3 RETURNING id`, [id, ownerId, installationId]
    );
    return r.rowCount === 1;
  }

  async createAppCode(v) {
    await this.pool.query(
      `INSERT INTO social_app_codes (code_hash, owner_id, installation_id, account_id, expires_at)
       VALUES ($1,$2,$3,$4,$5)`,
      [v.codeHash, v.ownerId, v.installationId, v.accountId, new Date(v.expiresAt)]
    );
  }

  async consumeAppCode(codeHash, ownerId, installationId) {
    const r = await this.pool.query(
      `DELETE FROM social_app_codes WHERE code_hash=$1 AND owner_id=$2 AND installation_id=$3 AND expires_at > NOW()
       RETURNING owner_id, installation_id, account_id, expires_at`, [codeHash, ownerId, installationId]
    );
    const x = r.rows[0];
    return x ? {
      ownerId: x.owner_id, installationId: x.installation_id, accountId: x.account_id,
      expiresAt: new Date(x.expires_at).getTime()
    } : null;
  }

  async createSession(v) {
    await this.pool.query(
      `INSERT INTO social_app_sessions (token_hash, owner_id, installation_id, account_id, expires_at)
       VALUES ($1,$2,$3,$4,$5)`,
      [v.tokenHash, v.ownerId, v.installationId, v.accountId, new Date(v.expiresAt)]
    );
  }

  async getSession(tokenHash) {
    const r = await this.pool.query(
      `SELECT owner_id, installation_id, account_id, expires_at
       FROM social_app_sessions WHERE token_hash=$1 AND expires_at > NOW() LIMIT 1`, [tokenHash]
    );
    const x = r.rows[0];
    return x ? {
      ownerId: x.owner_id, installationId: x.installation_id, accountId: x.account_id,
      expiresAt: new Date(x.expires_at).getTime()
    } : null;
  }

  async revokeSession(tokenHash) {
    await this.pool.query(`DELETE FROM social_app_sessions WHERE token_hash=$1`, [tokenHash]);
  }

  async saveDraft(v) {
    await this.pool.query(
      `INSERT INTO social_publish_drafts
       (id, owner_id, installation_id, account_id, provider, content_hash, encrypted_content, idempotency_key, expires_at, created_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10)`,
      [v.id, v.ownerId, v.installationId, v.accountId, v.provider, v.contentHash,
        v.encryptedContent, v.idempotencyKey, new Date(v.expiresAt), new Date(v.createdAt)]
    );
  }

  async getDraft(id, ownerId, installationId) {
    const r = await this.pool.query(
      `SELECT * FROM social_publish_drafts
       WHERE id=$1 AND owner_id=$2 AND installation_id=$3 LIMIT 1`,
      [id, ownerId, installationId]
    );
    const x = r.rows[0];
    return x ? {
      id: x.id, ownerId: x.owner_id, installationId: x.installation_id,
      accountId: x.account_id, provider: x.provider, contentHash: x.content_hash,
      encryptedContent: x.encrypted_content, idempotencyKey: x.idempotency_key,
      expiresAt: new Date(x.expires_at).getTime(), createdAt: new Date(x.created_at).getTime()
    } : null;
  }

  async deleteDraft(id) {
    await this.pool.query(`DELETE FROM social_publish_drafts WHERE id=$1`, [id]);
  }

  async saveApproval(v) {
    await this.pool.query(
      `INSERT INTO social_publish_approvals
       (id, draft_id, owner_id, installation_id, account_id, content_hash, idempotency_key, expires_at, approved_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9)`,
      [v.id, v.draftId, v.ownerId, v.installationId, v.accountId, v.contentHash, v.idempotencyKey,
        new Date(v.expiresAt), new Date(v.approvedAt)]
    );
  }

  async getApproval(id) {
    const r = await this.pool.query(
      `SELECT * FROM social_publish_approvals WHERE id=$1 LIMIT 1`, [id]
    );
    const x = r.rows[0];
    return x ? {
      id: x.id, draftId: x.draft_id, ownerId: x.owner_id, installationId: x.installation_id,
      accountId: x.account_id, contentHash: x.content_hash,
      idempotencyKey: x.idempotency_key,
      expiresAt: new Date(x.expires_at).getTime(),
      approvedAt: new Date(x.approved_at).getTime()
    } : null;
  }

  async consumeApproval(id) {
    const r = await this.pool.query(
      `DELETE FROM social_publish_approvals WHERE id=$1 AND expires_at > NOW()
       RETURNING draft_id, owner_id, installation_id, account_id, content_hash, idempotency_key, expires_at, approved_at`,
      [id]
    );
    const x = r.rows[0];
    return x ? {
      id, draftId: x.draft_id, ownerId: x.owner_id, installationId: x.installation_id, accountId: x.account_id,
      contentHash: x.content_hash, idempotencyKey: x.idempotency_key,
      expiresAt: new Date(x.expires_at).getTime(), approvedAt: new Date(x.approved_at).getTime()
    } : null;
  }

  async createReceiptIfAbsent(key, v) {
    const r = await this.pool.query(
      `INSERT INTO social_publish_receipts
       (idempotency_key, owner_id, account_id, status, external_id, canonical_url, result, created_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8)
       ON CONFLICT (idempotency_key) DO NOTHING RETURNING idempotency_key`,
      [key, v.ownerId, v.accountId, v.status, v.externalId || null, v.canonicalUrl || null,
        v.result || {}, new Date(v.createdAt)]
    );
    return r.rowCount === 1;
  }

  async saveReceipt(key, v) {
    await this.pool.query(
      `INSERT INTO social_publish_receipts
       (idempotency_key, owner_id, account_id, status, external_id, canonical_url, result, created_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8)
       ON CONFLICT (idempotency_key) DO UPDATE SET status=EXCLUDED.status,
       external_id=EXCLUDED.external_id, canonical_url=EXCLUDED.canonical_url, result=EXCLUDED.result`,
      [key, v.ownerId, v.accountId, v.status, v.externalId || null, v.canonicalUrl || null,
        v.result || {}, new Date(v.createdAt)]
    );
  }

  async getReceipt(key) {
    const r = await this.pool.query(
      `SELECT * FROM social_publish_receipts WHERE idempotency_key=$1 LIMIT 1`, [key]
    );
    const x = r.rows[0];
    return x ? {
      idempotencyKey: key, ownerId: x.owner_id, accountId: x.account_id, status: x.status,
      externalId: x.external_id, canonicalUrl: x.canonical_url,
      result: x.result, createdAt: new Date(x.created_at).getTime()
    } : null;
  }
}

function mapAccount(x) {
  return {
    id: x.id, ownerId: x.owner_id, installationId: x.installation_id,
    provider: x.provider, providerAccountId: x.provider_account_id,
    displayName: x.display_name, scopes: x.scopes, encryptedTokens: x.encrypted_tokens,
    createdAt: new Date(x.created_at).getTime(), updatedAt: new Date(x.updated_at).getTime()
  };
}
