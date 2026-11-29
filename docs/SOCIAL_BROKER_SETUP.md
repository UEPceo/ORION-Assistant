# ORION Social Broker — activation checklist

This guide is a configuration plan only. Do not create provider applications, database resources,
secrets, domains, deployments or paid services without the owner's explicit approval for that
specific operation. Vercel is separately locked by the exact authorization phrase already agreed.

## 1. Required host and callback design

Choose one HTTPS host for the broker API and Android App Link. The current Android client expects
the App Link host to match `ORION_SOCIAL_BROKER_BASE_URL`.

Register these exact provider callback paths on that host:

- `/oauth/instagram/callback`
- `/oauth/tiktok/callback`
- `/oauth/youtube/callback`
- `/oauth/facebook/callback`

The app handoff path is:

- `/social/connected`

The host must serve Android Digital Asset Links at:

- `/.well-known/assetlinks.json`

The assetlinks file must contain the real package name and SHA-256 signing-certificate fingerprint
for the production Play signing certificate. Do not use a debug fingerprint in production. The
fingerprint must be retrieved from the Play Console or signing owner; it is not guessed here.

## 2. Android build configuration

Set `ORION_SOCIAL_BROKER_BASE_URL` as a Gradle property or build environment variable to the
selected HTTPS broker host. The build rejects non-HTTPS URLs. The URL is not a secret.

Until a real host is configured, the social connector cards remain disabled.

## 3. Server environment

Set the following values in the hosting provider's secure secret manager, never in the Android app
or source control:

- `TOKEN_ENCRYPTION_KEY`: base64-encoded 32-byte random key.
- `ORION_APP_LINK_BASE_URL`: same HTTPS host as the Android App Link.
- `ORION_MEDIA_SOURCE_HOSTS`: comma-separated exact HTTPS media hosts controlled by the owner.

For each provider:

- `ORION_INSTAGRAM_CLIENT_ID`
- `ORION_INSTAGRAM_CLIENT_SECRET`
- `ORION_INSTAGRAM_REDIRECT_URI`
- `ORION_TIKTOK_CLIENT_ID`
- `ORION_TIKTOK_CLIENT_SECRET`
- `ORION_TIKTOK_REDIRECT_URI`
- `ORION_YOUTUBE_CLIENT_ID`
- `ORION_YOUTUBE_CLIENT_SECRET`
- `ORION_YOUTUBE_REDIRECT_URI`
- `ORION_FACEBOOK_CLIENT_ID`
- `ORION_FACEBOOK_CLIENT_SECRET`
- `ORION_FACEBOOK_REDIRECT_URI`

Each redirect URI must exactly match the registered callback URL for that provider. Optional scope
overrides use `ORION_<PROVIDER>_SCOPES`. Do not send secrets to ChatGPT or commit them.

## 4. Dedicated database

Provision a dedicated ORION broker PostgreSQL database/schema. Do not reuse PescaIA production
tables or apply this migration to PescaIA.

After explicit infrastructure approval:
1. Create a least-privilege runtime database user.
2. Apply `social-broker/migrations/001_social_broker.sql`.
3. Supply a pg-compatible pool to `createSocialBrokerRuntime`.
4. Verify atomic single-use state, app-code and approval consumption.
5. Configure scheduled cleanup for expired OAuth transactions, app codes, sessions and drafts.

The in-memory repository is test-only and is prohibited in production.

## 5. Provider registration and review

- Instagram: configure Instagram Login for a professional Business/Creator account, add the callback
  URL, request the exact Instagram Login scopes `instagram_business_basic` and `instagram_business_content_publishing`, and complete Meta review.
- TikTok: register the Content Posting API, configure the callback, request `user.info.basic` and
  `video.publish`, verify the media source domain, complete app audit and comply with the Direct
  Post content-preview/explicit-consent/status requirements.
- YouTube: configure OAuth consent, add the callback, request YouTube upload and read-only channel
  scopes, and complete Google's required verification.
- Facebook: configure Facebook Login and Pages permissions, add the callback, request
  `pages_show_list`, `pages_read_engagement`, and `pages_manage_posts`, and complete Meta review.
  This integration publishes to Pages, not personal profiles.

Approval, quotas and account eligibility are controlled by each provider and cannot be bypassed
by ORION.

## 6. Media-source constraints

The current media publishers accept public HTTPS URLs only. The exact hostname must be included in
`ORION_MEDIA_SOURCE_HOSTS`. TikTok additionally requires that the URL prefix/domain be verified
with TikTok for `PULL_FROM_URL`. YouTube uploads are streamed through the broker with a 1 GB guard.
Instagram fetches the media URL from Meta's servers.

A future local-file upload flow needs a separately approved media-storage design; it is not
silently provisioned by this code.

## 7. Live acceptance tests

A connector is not operational until all of these pass with real approved test accounts:

- OAuth connect/cancel/replay/expiry and verified App Link return.
- Token storage, refresh and rotation. Disconnect must delete ORION's local credentials; provider-side revocation is performed only where the provider flow supports it. The current Instagram Login and Facebook Page adapters do not claim remote grant revocation, so full app-access revocation may require the provider's own account settings.
- Correct Page/channel/account discovery and permission filtering.
- Explicit content preview and one-use approval before every publication.
- Media-source host verification and provider-specific content validation.
- Successful publish and final status retrieval.
- Duplicate submission, ambiguous network result and no-blind-retry tests.
- Android real-device tests on a production-signed build.

No production secrets, database, domain, deployment or provider application has been configured by
this source-only development work.
