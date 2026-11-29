# ORION Social Accounts — security and integration plan

## Product behaviour

ORION will support account connection and publishing for Instagram, TikTok, YouTube and Facebook. The Android app must not collect platform passwords in custom text fields, WebViews or chat. Connection must launch the provider's official OAuth / Login Kit consent screen in the system browser or approved SDK. The user signs in directly with the provider and selects the requested permissions there.

Connecting an account is separate from permission to publish. Every publish operation is a distinct high-risk external side effect and must pass the existing plan approval flow for the exact step and current invocation. No blanket, recurring or inferred publication approval is allowed.

Before approval, render a preview containing:
- Provider and exact destination account / channel / Page.
- Text, media attachment(s), thumbnail and media duration where relevant.
- Visibility / audience, schedule and any platform-specific settings.
- A clear statement that approval sends the content to the named platform.
After publication, return the provider's post/video ID and canonical URL when available. Ambiguous or uncertain outcomes must be reported as uncertain and must not be blindly retried.

## Credential architecture

Use a small server-side OAuth broker and publishing service. Provider client secrets and long-lived refresh tokens must never ship in the APK, be placed in BuildConfig, enter the LLM prompt, be written to logs, or be saved in plan JSON. TikTok explicitly requires the client secret and refresh token to remain server-side; Meta's app secret must likewise remain server-side. The Android app should receive only a short-lived, narrowly scoped session credential or opaque account handle. Protect local session material with Android Keystore and revoke it on disconnect.

OAuth callbacks must validate state and PKCE where supported, bind the callback to the initiating installation/session, reject replay, and use verified HTTPS Android App Links (not an unverified custom URI scheme) for return navigation. Do not embed a generic credential form for provider usernames/passwords.

## Provider constraints and first supported targets

### Instagram
Use Meta's official Instagram API with Instagram Login where possible. Publishing is for Professional accounts (Business or Creator), not ordinary consumer/personal accounts. Request only the publishing scopes required by the selected media workflow. Stories and other formats have provider-specific eligibility. A Facebook Page-linked Instagram flow is an alternative if the selected API path requires it.

### TikTok
Use TikTok Login Kit and Content Posting API. Direct Post requires the app to be approved for `video.publish`, the user to grant that scope, creator information to be queried and the required posting UX to be shown. Unaudited clients may be restricted to private visibility. The app must not bypass TikTok's content and consent UX.

### YouTube
Use Google OAuth 2.0 and YouTube Data API `videos.insert` with the minimum upload scope. Uploads require user authorization and are subject to API quota and YouTube policies. The channel identity and visibility must be visible in the confirmation preview.

### Facebook
Start with Facebook Pages the user can administer, using Meta OAuth and the required Page publishing permissions (including `pages_manage_posts` and associated read/list permissions). Do not promise publishing to personal-profile timelines: the supported Page publishing API is not equivalent to posting to a personal profile.

## Rollout sequence

1. Register provider developer apps and complete platform verification / review. Keep client secrets in server environment variables.
2. Deploy OAuth broker endpoints for connect, callback, token exchange/refresh, account listing, disconnect and publishing. Add installation/session binding and audit-safe redaction.
3. Add Android account-management screen with per-provider connection state, account selection, permissions granted, reconnect and disconnect.
4. Implement one provider at a time behind strict operation allowlists. First target can be chosen after the app registrations and required scopes are known.
5. Add preview and per-publication approval, upload progress, cancellation where provider supports it, idempotency, uncertain-outcome handling and post-publication receipt.
6. Add tests for state mismatch, PKCE mismatch, replay, revoked/expired tokens, wrong account, missing scopes, unapproved app, malformed media, duplicate publish attempts and approval bypass.

## Current implementation status

The Android runtime now registers concrete adapters for Instagram, TikTok, YouTube and Facebook through the same ConnectorRegistry and ConnectorDispatcher used by ORION's planner. The central gate exposes only allowlisted account-list/status reads and requires fresh confirmation for draft creation, approval, publication and disconnect. The structured planner parser currently permits only safe social reads; it deliberately rejects social write plans until the exact preview can be surfaced and approved in the plan UI. The Connectors screen routes account listing, preview creation, one-use approval, publication, status polling and disconnection through ConnectorDispatcher. The exact preview is rendered before the user confirms publication. The structured planner can read account/status data but cannot create or execute social write plans until it can render and obtain approval for the exact preview.

The app also contains a provider-neutral authorization bootstrap, a server-side OAuth broker and provider-specific publishing adapters. The Android broker client validates HTTPS App Links, stores only short-lived broker sessions through Android Keystore and never receives provider access/refresh tokens. The broker uses random state, S256 PKCE where supported, single-use callbacks, encrypted token storage, one-use publication approvals and idempotent receipts. TikTok Direct Post includes creator privacy validation, branded-content and AI-content disclosure fields.

Code registration does not mean production availability. Until a real HTTPS host, PostgreSQL runtime, provider app credentials, registered callbacks, Meta/TikTok/Google reviews and production App Link signing are configured, each adapter reports NOT_CONFIGURED and cannot execute. No production secrets, database migration, provider app, domain or deployment has been configured. Real-account Android end-to-end tests are still required before any connector is described as operational.


## OAuth broker and publishing implementation update (2026-11-29)

The new `social-broker/` source tree now contains a server-side OAuth broker and a provider
publishing service. The Android app has a broker client, a device-local installation secret stored
through the Android Keystore credential store, HTTPS App Link callback handling, connection/
disconnection controls and a per-publication preview/confirmation surface.

OAuth lifecycle:
- Provider authorization URLs are built server-side; provider client secrets never enter the APK.
- State is random, stored hashed and consumed once. TikTok and Google use S256 PKCE.
- Callback codes are exchanged server-side. The Android app receives only a short-lived, one-time
  opaque handoff code, then exchanges it for a short-lived broker session.
- Access and refresh tokens are encrypted with AES-256-GCM before database persistence.
- TikTok refresh tokens are rotated and persisted. Instagram long-lived tokens are refreshed using
  the current long-lived access token. Facebook Page tokens are scoped to Pages where the user has
  CREATE_CONTENT or MANAGE tasks.
- The installation secret identifies a single local installation; it is not a cross-device ORION
  account identity. Loss of the app's encrypted installation credential requires relinking.

Publishing lifecycle:
- A preview is stored with encrypted content, a canonical content hash and a short expiry.
- An explicit confirmation creates a one-use approval bound to the exact draft, destination and
  content hash.
- Publication creates an idempotency receipt before contacting the provider. Ambiguous network
  outcomes are recorded as UNKNOWN and are never automatically retried.
- Facebook supports Page text/link posts; Instagram supports image/Reel publishing from an
  allowlisted public HTTPS media URL; TikTok supports Direct Post via PULL_FROM_URL with creator
  privacy validation and status polling; YouTube supports resumable video uploads from an
  allowlisted HTTPS source.
- TikTok remains PENDING until the status endpoint reports completion or failure.

Production dependencies not yet satisfied:
- Provider developer apps, real client IDs/secrets, redirect URI registration, app review/audit and
  real account permissions.
- Dedicated PostgreSQL provisioning and migration application.
- Verified HTTPS App Link domain, media host verification/allowlist and production host.
- A deployed runtime and real end-to-end tests.

No production credentials were created, no database migration was run, and no Vercel resource was
created, changed, deployed or consumed. The social connectors remain unavailable in the runtime
catalogue until production readiness and device E2E tests are verified.
