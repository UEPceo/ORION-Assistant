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

The app currently exposes planned catalog entries for Instagram, TikTok, YouTube and Facebook and a security explanation in the Connectors screen. These entries are deliberately marked not implemented with no capabilities. The Android code now contains a provider-neutral authorization bootstrap that creates short-lived OAuth authorization requests with cryptographically random state, optional S256 PKCE, HTTPS endpoint/verified-App-Link validation, bounded pending sessions, exact provider binding, callback-origin/path validation and one-time callback consumption. Social connector actions remain explicitly denied by ConnectorActionGate for every risk class until a reviewed broker and provider adapter are registered. This bootstrap does not launch provider login, exchange authorization codes, persist tokens, refresh credentials, list accounts, upload media or publish content. A provider must not be marked operational until the broker, Android flow, approval gate, tests and a real-device end-to-end test pass.
