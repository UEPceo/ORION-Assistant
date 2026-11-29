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
