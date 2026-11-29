# ORION Social OAuth Broker (source only)

This service is source code only. It has not been deployed and must not be deployed to Vercel
without the exact authorization phrase established by the owner and a separate approval of
the specific operation.

## Implemented source

- Server-side OAuth code exchange for Instagram, TikTok, YouTube and Facebook.
- Single-use OAuth state, PKCE for TikTok and Google, short-lived one-time Android handoff.
- Provider access/refresh tokens encrypted with AES-256-GCM before persistence.
- Installation-bound identities and short-lived opaque app sessions.
- TikTok refresh-token rotation and Instagram long-lived token refresh.
- Facebook Page discovery restricted to Pages with CREATE_CONTENT or MANAGE tasks.
- Account listing, account disconnect and owner/installation isolation.
- Preview -> explicit user approval -> publish flow, one-use approval, immutable content hash,
  idempotency receipt and UNKNOWN outcome on ambiguous network results.
- Publisher adapters:
  - Facebook Page text/link posts.
  - Instagram image and Reel container/publish flow.
  - TikTok Direct Post using PULL_FROM_URL, creator privacy validation and status polling.
  - YouTube resumable video upload.
- Node HTTP handler, PostgreSQL repository adapter, dedicated SQL migration and Node tests.
- Android OAuth handoff, connection/disconnection controls, publish preview and confirmation UI.

## Local zero-cost development stack

A local Docker Compose stack is provided for development and integration testing. It runs PostgreSQL and the broker on loopback-only ports; it does not create cloud resources, deploy to Vercel or contact provider APIs unless provider credentials are deliberately configured.

1. Copy the template: `cp social-broker/.env.example social-broker/.env`.
2. Generate a local database password with `openssl rand -hex 24` and a 32-byte encryption key with `openssl rand -base64 32`; place them in the local `.env`. Never commit this file.
3. Set `ORION_APP_LINK_BASE_URL` to the verified HTTPS origin only (no path, query or fragment) before testing real OAuth; the broker appends `/social/connected`. The placeholder in the template is not a working callback.
4. Start the local stack from the repository root:

   ```sh
   docker compose --env-file social-broker/.env -f social-broker/compose.yaml up --build -d
   ```

5. Apply the migration once:

   ```sh
   docker compose --env-file social-broker/.env -f social-broker/compose.yaml exec -T db sh -lc 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < social-broker/migrations/001_social_broker.sql
   ```

6. Check health at `http://127.0.0.1:8787/healthz`. The database is bound only to `127.0.0.1:55432` by default.
7. Stop the services with `docker compose --env-file social-broker/.env -f social-broker/compose.yaml down`. This preserves the local database volume. `down -v` deletes it.

The Compose file disables PostgreSQL TLS only inside this local development network. Production must use a managed/dedicated PostgreSQL service with TLS verification enabled. The template leaves all provider credentials blank, so no provider login or publication is possible until explicitly configured. The Android broker client enforces HTTPS and will not connect to this local HTTP port; this stack is for broker/database development and API tests. Device end-to-end testing requires a verified HTTPS broker host and the matching signed Android App Link configuration.

## Secure configuration

For each provider to enable, configure all three values in a secure server environment:

- `ORION_<PROVIDER>_CLIENT_ID`
- `ORION_<PROVIDER>_CLIENT_SECRET`
- `ORION_<PROVIDER>_REDIRECT_URI`

Also provide:

- `TOKEN_ENCRYPTION_KEY`: base64 encoding of exactly 32 random bytes.
- `ORION_APP_LINK_BASE_URL`: verified HTTPS Android App Link host. It must match the host
  configured in the Android build.
- `ORION_MEDIA_SOURCE_HOSTS`: comma-separated exact HTTPS host allowlist for public media URLs.
- A dedicated PostgreSQL database and a durable pg-compatible pool supplied to
  `createSocialBrokerRuntime`.

Optional `ORION_<PROVIDER>_SCOPES` overrides the provider's default least-privilege scope set.
Never put provider secrets in Android BuildConfig, source control, APK assets, CI logs or prompts.

## Provider constraints

- Instagram requires a professional Business/Creator account and approved Instagram Login
  permissions. Media must be publicly retrievable by Meta.
- TikTok Direct Post requires approved `video.publish` permission, creator authorization,
  domain verification for PULL_FROM_URL, and status polling. Unreviewed clients may be restricted
  to private visibility.
- YouTube requires OAuth upload and channel-read permissions; uploads use the resumable API.
- Facebook integration targets Pages, not personal profiles. Only Pages where the user can create
  or manage content are linked.

## Verification

Run `npm run check` and `npm test` from this directory. Tests use mock provider endpoints and
in-memory storage. The in-memory repository is test-only and must never be used in production.

## Still required before live operation

- Register each provider application, set exact callback URLs, obtain approved scopes and complete
  any required app review/audit.
- Provision a dedicated PostgreSQL database, apply the migration after explicit infrastructure
  approval, and configure a production pool and encryption key securely.
- Configure a verified HTTPS App Link domain and media-source domain allowlist.
- Deploy the service only after the owner explicitly authorizes the named deployment and any
  infrastructure/resource use.
- Run end-to-end account linking, token refresh/revocation, publishing and status tests using
  authorized real test accounts.

The source is not considered operational until these steps pass. No deployment or resource use
has been performed.
