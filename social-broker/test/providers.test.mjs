import assert from "node:assert/strict";
import test from "node:test";
import { loadProviderConfigurations } from "../src/providers.mjs";

test("Instagram Login defaults to the current content publishing permission", () => {
  const providers = loadProviderConfigurations({
    ORION_INSTAGRAM_CLIENT_ID: "instagram-client",
    ORION_INSTAGRAM_CLIENT_SECRET: "not-a-real-secret",
    ORION_INSTAGRAM_REDIRECT_URI: "https://example.test/oauth/instagram/callback"
  });
  assert.deepEqual(providers.INSTAGRAM.scopes, [
    "instagram_business_basic",
    "instagram_business_content_publishing"
  ]);
});

test("Instagram Login allows an explicit scope override without changing defaults", () => {
  const providers = loadProviderConfigurations({
    ORION_INSTAGRAM_CLIENT_ID: "instagram-client",
    ORION_INSTAGRAM_CLIENT_SECRET: "not-a-real-secret",
    ORION_INSTAGRAM_REDIRECT_URI: "https://example.test/oauth/instagram/callback",
    ORION_INSTAGRAM_SCOPES: "instagram_business_basic,instagram_business_content_publishing"
  });
  assert.deepEqual(providers.INSTAGRAM.scopes, [
    "instagram_business_basic",
    "instagram_business_content_publishing"
  ]);
});
