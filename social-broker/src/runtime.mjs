import { SocialOAuthBroker } from "./broker.mjs";
import { loadProviderConfigurations } from "./providers.mjs";
import { PostgresBrokerRepository } from "./postgres-repository.mjs";
import { SocialPublishingService } from "./publisher.mjs";
import { createSocialBrokerHandler } from "./http-handler.mjs";

/**
 * Composition root for a Node HTTP host or serverless function.
 * The caller must provide a durable PostgreSQL pool; no in-memory fallback exists.
 */
export function createSocialBrokerRuntime({ pool, env = process.env, fetchImpl = fetch }) {
  if (!pool || typeof pool.query !== "function") {
    throw new Error("A durable PostgreSQL pool is required; memory storage is test-only.");
  }
  const encryptionKey = env.TOKEN_ENCRYPTION_KEY;
  const appLinkBaseUrl = env.ORION_APP_LINK_BASE_URL;
  const repository = new PostgresBrokerRepository(pool);
  const broker = new SocialOAuthBroker({
    repository,
    providerConfigurations: loadProviderConfigurations(env),
    encryptionKey,
    fetchImpl,
    appLinkBaseUrl
  });
  const mediaSourceHosts = String(env.ORION_MEDIA_SOURCE_HOSTS || "")
    .split(",").map(value => value.trim()).filter(Boolean);
  const publisher = new SocialPublishingService({
    broker,
    repository,
    encryptionKey,
    mediaSourceHosts,
    fetchImpl
  });
  const handler = createSocialBrokerHandler({ broker, publisher });
  return { handler, broker, publisher, repository };
}
