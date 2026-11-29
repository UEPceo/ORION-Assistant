const common = {
  INSTAGRAM: {
    authorizationEndpoint: "https://www.instagram.com/oauth/authorize",
    tokenEndpoint: "https://api.instagram.com/oauth/access_token",
    profileEndpoint: "https://graph.instagram.com/v27.0/me?fields=user_id,username",
    revokeEndpoint: null,
    scopeSeparator: ",",
    scopes: ["instagram_business_basic", "instagram_business_content_publishing"],
    tokenMethod: "POST",
    tokenFormat: "form",
    profileIdField: "user_id",
    profileNameField: "username"
  },
  TIKTOK: {
    authorizationEndpoint: "https://www.tiktok.com/v2/auth/authorize/",
    tokenEndpoint: "https://open.tiktokapis.com/v2/oauth/token/",
    profileEndpoint: "https://open.tiktokapis.com/v2/user/info/?fields=open_id,display_name,avatar_url",
    revokeEndpoint: "https://open.tiktokapis.com/v2/oauth/revoke/",
    scopeSeparator: ",",
    scopes: ["user.info.basic", "video.publish"],
    tokenMethod: "POST",
    tokenFormat: "form",
    profileIdField: "open_id",
    profileNameField: "display_name"
  },
  YOUTUBE: {
    authorizationEndpoint: "https://accounts.google.com/o/oauth2/v2/auth",
    tokenEndpoint: "https://oauth2.googleapis.com/token",
    profileEndpoint: "https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true",
    revokeEndpoint: "https://oauth2.googleapis.com/revoke",
    scopeSeparator: " ",
    scopes: ["openid", "email", "profile", "https://www.googleapis.com/auth/youtube.readonly", "https://www.googleapis.com/auth/youtube.upload"],
    tokenMethod: "POST",
    tokenFormat: "form",
    profileIdField: "id",
    profileNameField: "title"
  },
  FACEBOOK: {
    authorizationEndpoint: "https://www.facebook.com/v27.0/dialog/oauth",
    tokenEndpoint: "https://graph.facebook.com/v27.0/oauth/access_token",
    profileEndpoint: "https://graph.facebook.com/v27.0/me?fields=id,name",
    revokeEndpoint: null,
    scopeSeparator: ",",
    scopes: ["pages_show_list", "pages_read_engagement", "pages_manage_posts"],
    tokenMethod: "GET",
    tokenFormat: "query",
    profileIdField: "id",
    profileNameField: "name"
  }
};

export function loadProviderConfigurations(env = process.env) {
  const output = {};
  for (const [provider, defaults] of Object.entries(common)) {
    const prefix = `ORION_${provider}`;
    const clientId = env[`${prefix}_CLIENT_ID`];
    const clientSecret = env[`${prefix}_CLIENT_SECRET`];
    const redirectUri = env[`${prefix}_REDIRECT_URI`];
    if (!clientId && !clientSecret && !redirectUri) continue;
    if (!clientId || !clientSecret || !redirectUri) {
      throw new Error(`${prefix} requires CLIENT_ID, CLIENT_SECRET and REDIRECT_URI`);
    }
    const scopes = (env[`${prefix}_SCOPES`] || defaults.scopes.join(defaults.scopeSeparator))
      .split(defaults.scopeSeparator).map(x => x.trim()).filter(Boolean);
    output[provider] = {
      provider,
      ...defaults,
      clientId,
      clientSecret,
      redirectUri,
      scopes,
      graphApiVersion: env.META_GRAPH_API_VERSION || "v27.0"
    };
  }
  return output;
}

export const PROVIDER_NAMES = Object.freeze(Object.keys(common));
