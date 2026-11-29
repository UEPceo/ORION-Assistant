# ORION Social OAuth Broker (source only)

This service is source code only. It has not been deployed and must not be deployed to Vercel
without the exact authorization phrase established by the owner and a separate approval of
the specific operation.

## Scope

- Server-side OAuth code exchange for Instagram, TikTok, YouTube and Facebook.
- Provider credentials and refresh tokens remain server-side.
- Single-use OAuth state and one-time app handoff code.
- Owner + installation binding and short-lived opaque app session.
- AES-256-GCM token envelope before persistence.
- Account listing and disconnect/revoke primitives.

## Configuration

For each provider to enable, configure all three values in a secure server environment:

- `ORION_<PROVIDER>_CLIENT_ID`
- `ORION_<PROVIDER>_CLIENT_SECRET`
- `ORION_<PROVIDER>_REDIRECT_URI`

Also provide:

- `TOKEN_ENCRYPTION_KEY`: base64 encoding of exactly 32 random bytes.
- `ORION_APP_LINK_BASE_URL`: verified HTTPS Android App Link host.

Optional `ORION_<PROVIDER>_SCOPES` overrides the provider's default least-privilege scope set.
Never put provider secrets in Android BuildConfig, source control, APK assets, CI logs or prompts.

## Verification

Run `npm test` from this directory. Tests use mock provider endpoints and in-memory storage.
The in-memory repository is test-only. Production deployment requires a durable transactional
repository adapter and verified provider app registrations/redirect URIs.

## Current limitations

This milestone does not yet include a production HTTP adapter, durable database adapter,
provider-specific publishing/media-upload implementations, webhook handling, or platform
app review. A connector must remain unavailable in ORION until those pieces and a real
end-to-end account test are complete.
