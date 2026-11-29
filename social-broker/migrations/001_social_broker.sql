-- Apply only to a dedicated ORION broker database/schema after explicit infrastructure approval.
-- Do not run this migration against PescaIA or any existing production database.
CREATE TABLE IF NOT EXISTS social_oauth_transactions (
  state_hash TEXT PRIMARY KEY,
  owner_id TEXT NOT NULL,
  provider TEXT NOT NULL CHECK (provider IN ('INSTAGRAM','TIKTOK','YOUTUBE','FACEBOOK')),
  installation_id TEXT NOT NULL,
  redirect_uri TEXT NOT NULL,
  encrypted_code_verifier JSONB NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS social_oauth_transactions_expiry_idx
  ON social_oauth_transactions (expires_at);

CREATE TABLE IF NOT EXISTS social_accounts (
  id TEXT PRIMARY KEY,
  owner_id TEXT NOT NULL,
  installation_id TEXT NOT NULL,
  provider TEXT NOT NULL CHECK (provider IN ('INSTAGRAM','TIKTOK','YOUTUBE','FACEBOOK')),
  provider_account_id TEXT NOT NULL,
  display_name TEXT NOT NULL,
  scopes TEXT[] NOT NULL DEFAULT '{}',
  encrypted_tokens JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL,
  UNIQUE (owner_id, provider, provider_account_id)
);
CREATE INDEX IF NOT EXISTS social_accounts_owner_idx
  ON social_accounts (owner_id, created_at DESC);

CREATE TABLE IF NOT EXISTS social_app_codes (
  code_hash TEXT PRIMARY KEY,
  owner_id TEXT NOT NULL,
  installation_id TEXT NOT NULL,
  account_id TEXT NOT NULL REFERENCES social_accounts(id) ON DELETE CASCADE,
  expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS social_app_codes_expiry_idx ON social_app_codes (expires_at);

CREATE TABLE IF NOT EXISTS social_app_sessions (
  token_hash TEXT PRIMARY KEY,
  owner_id TEXT NOT NULL,
  installation_id TEXT NOT NULL,
  account_id TEXT NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS social_app_sessions_expiry_idx ON social_app_sessions (expires_at);

CREATE TABLE IF NOT EXISTS social_publish_drafts (
  id TEXT PRIMARY KEY,
  owner_id TEXT NOT NULL,
  installation_id TEXT NOT NULL,
  account_id TEXT NOT NULL REFERENCES social_accounts(id) ON DELETE CASCADE,
  provider TEXT NOT NULL CHECK (provider IN ('INSTAGRAM','TIKTOK','YOUTUBE','FACEBOOK')),
  content_hash TEXT NOT NULL,
  encrypted_content JSONB NOT NULL,
  idempotency_key TEXT NOT NULL UNIQUE,
  expires_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS social_publish_drafts_expiry_idx
  ON social_publish_drafts (expires_at);

CREATE TABLE IF NOT EXISTS social_publish_approvals (
  id TEXT PRIMARY KEY,
  draft_id TEXT NOT NULL REFERENCES social_publish_drafts(id) ON DELETE CASCADE,
  owner_id TEXT NOT NULL,
  installation_id TEXT NOT NULL,
  account_id TEXT NOT NULL REFERENCES social_accounts(id) ON DELETE CASCADE,
  content_hash TEXT NOT NULL,
  idempotency_key TEXT NOT NULL UNIQUE,
  expires_at TIMESTAMPTZ NOT NULL,
  approved_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS social_publish_approvals_expiry_idx ON social_publish_approvals (expires_at);

CREATE TABLE IF NOT EXISTS social_publish_receipts (
  idempotency_key TEXT PRIMARY KEY,
  owner_id TEXT NOT NULL,
  account_id TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('PENDING','PUBLISHED','FAILED','UNKNOWN')),
  external_id TEXT,
  canonical_url TEXT,
  result JSONB NOT NULL DEFAULT '{}',
  created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS social_publish_receipts_owner_idx
  ON social_publish_receipts (owner_id, created_at DESC);

CREATE TABLE IF NOT EXISTS social_api_rate_limits (
  bucket_key TEXT NOT NULL,
  window_start BIGINT NOT NULL,
  request_count INTEGER NOT NULL,
  PRIMARY KEY (bucket_key, window_start)
);
CREATE INDEX IF NOT EXISTS social_api_rate_limits_window_idx
  ON social_api_rate_limits (window_start);

-- Operational hygiene: expired one-time state and sessions can be pruned periodically.
-- Deletion is safe because these records are short-lived and contain only hashes/encrypted verifiers.
