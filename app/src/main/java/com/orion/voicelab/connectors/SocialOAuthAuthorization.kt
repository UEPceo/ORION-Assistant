package com.orion.voicelab.connectors

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

enum class SocialOAuthProvider {
    INSTAGRAM, TIKTOK, YOUTUBE, FACEBOOK
}

data class SocialOAuthProviderConfiguration(
    val provider: SocialOAuthProvider,
    val authorizationEndpoint: String,
    val clientId: String,
    val redirectUri: String,
    val scopes: Set<String>,
    val requiresPkce: Boolean = true,
    val extraAuthorizationParameters: Map<String, String> = emptyMap()
)

data class SocialOAuthAuthorizationRequest(
    val provider: SocialOAuthProvider,
    val authorizationUrl: String,
    val state: String,
    val codeVerifier: String?,
    val expiresAtEpochMillis: Long
)

sealed interface SocialOAuthCallbackResult {
    data class Accepted(
        val provider: SocialOAuthProvider,
        val authorizationCode: String,
        val codeVerifier: String?
    ) : SocialOAuthCallbackResult

    data class Rejected(val reason: Rejection) : SocialOAuthCallbackResult
}

enum class Rejection {
    NO_PENDING_REQUEST, STATE_MISMATCH, PROVIDER_MISMATCH, REDIRECT_MISMATCH,
    EXPIRED, INVALID_CODE
}

/**
 * Native-app OAuth authorization bootstrap. It creates authorization URLs and validates
 * one-time callbacks only; it does not exchange codes, store provider tokens or publish.
 *
 * The caller must launch the provider's official HTTPS authorization endpoint and route
 * verified HTTPS App Link callbacks here. Do not use an embedded WebView or collect passwords.
 */
class SocialOAuthAuthorization(
    private val secureRandom: SecureRandom = SecureRandom(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val requestLifetimeMillis: Long = DEFAULT_REQUEST_LIFETIME_MILLIS
) {
    private data class Pending(
        val provider: SocialOAuthProvider,
        val state: String,
        val redirectUri: String,
        val codeVerifier: String?,
        val expiresAt: Long
    )

    private val pending = LinkedHashMap<String, Pending>()

    @Synchronized
    fun begin(configuration: SocialOAuthProviderConfiguration): SocialOAuthAuthorizationRequest {
        require(configuration.clientId.isNotBlank()) { "OAuth client ID is required" }
        require(configuration.scopes.isNotEmpty()) { "At least one OAuth scope is required" }
        require(isHttps(configuration.authorizationEndpoint)) { "Authorization endpoint must use HTTPS" }
        require(isHttps(configuration.redirectUri)) { "Redirect URI must be a verified HTTPS App Link" }
        require(requestLifetimeMillis in 1_000L..MAX_REQUEST_LIFETIME_MILLIS) {
            "OAuth request lifetime is outside the permitted range"
        }

        val state = randomUrlSafe(32)
        val verifier = if (configuration.requiresPkce) randomUrlSafe(32) else null
        val expiresAt = nowMillis() + requestLifetimeMillis
        val parameters = linkedMapOf(
            "response_type" to "code",
            "client_id" to configuration.clientId,
            "redirect_uri" to configuration.redirectUri,
            "scope" to configuration.scopes.sorted().joinToString(" "),
            "state" to state
        )
        verifier?.let { parameters["code_challenge"] = pkceChallenge(it) }
        if (verifier != null) parameters["code_challenge_method"] = "S256"

        val reserved = parameters.keys + setOf("code_verifier", "client_secret")
        configuration.extraAuthorizationParameters.forEach { (key, value) ->
            require(key !in reserved) { "Extra OAuth parameter overrides a protected field" }
            require(key.isNotBlank() && value.isNotBlank()) { "OAuth parameters cannot be blank" }
            parameters[key] = value
        }

        val separator = if (configuration.authorizationEndpoint.contains("?")) "&" else "?"
        val url = configuration.authorizationEndpoint + separator +
            parameters.entries.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }

        pending[state] = Pending(
            provider = configuration.provider,
            state = state,
            redirectUri = configuration.redirectUri,
            codeVerifier = verifier,
            expiresAt = expiresAt
        )
        // Bound memory and ensure old sessions cannot accumulate.
        pending.entries.removeAll { it.value.expiresAt < nowMillis() }
        while (pending.size > MAX_PENDING_REQUESTS) {
            pending.remove(pending.keys.first())
        }

        return SocialOAuthAuthorizationRequest(
            provider = configuration.provider,
            authorizationUrl = url,
            state = state,
            codeVerifier = verifier,
            expiresAtEpochMillis = expiresAt
        )
    }

    @Synchronized
    fun consumeCallback(
        provider: SocialOAuthProvider,
        returnedState: String,
        callbackUri: String,
        authorizationCode: String
    ): SocialOAuthCallbackResult {
        if (returnedState.isBlank()) return SocialOAuthCallbackResult.Rejected(Rejection.STATE_MISMATCH)
        val request = pending[returnedState]
            ?: return SocialOAuthCallbackResult.Rejected(Rejection.NO_PENDING_REQUEST)
        if (request.provider != provider) {
            return SocialOAuthCallbackResult.Rejected(Rejection.PROVIDER_MISMATCH)
        }
        if (request.state != returnedState) {
            return SocialOAuthCallbackResult.Rejected(Rejection.STATE_MISMATCH)
        }
        if (!matchesRedirect(request.redirectUri, callbackUri)) {
            return SocialOAuthCallbackResult.Rejected(Rejection.REDIRECT_MISMATCH)
        }
        if (nowMillis() > request.expiresAt) {
            pending.remove(returnedState)
            return SocialOAuthCallbackResult.Rejected(Rejection.EXPIRED)
        }
        if (authorizationCode.isBlank() || authorizationCode.length > MAX_AUTHORIZATION_CODE_LENGTH) {
            pending.remove(returnedState)
            return SocialOAuthCallbackResult.Rejected(Rejection.INVALID_CODE)
        }

        // Consume before returning: the same state can never be replayed.
        pending.remove(returnedState)
        return SocialOAuthCallbackResult.Accepted(
            provider = request.provider,
            authorizationCode = authorizationCode,
            codeVerifier = request.codeVerifier
        )
    }

    private fun matchesRedirect(expected: String, actual: String): Boolean = runCatching {
        val expectedUri = java.net.URI(expected)
        val actualUri = java.net.URI(actual)
        expectedUri.scheme.equals(actualUri.scheme, ignoreCase = true) &&
            expectedUri.host.equals(actualUri.host, ignoreCase = true) &&
            expectedUri.port == actualUri.port &&
            expectedUri.path == actualUri.path &&
            actualUri.userInfo == null &&
            actualUri.fragment == null
    }.getOrDefault(false)

    private fun randomUrlSafe(bytes: Int): String {
        val value = ByteArray(bytes)
        secureRandom.nextBytes(value)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value)
    }

    private fun pkceChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(StandardCharsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun isHttps(value: String): Boolean =
        runCatching { java.net.URI(value).scheme.equals("https", ignoreCase = true) &&
            java.net.URI(value).host?.isNotBlank() == true }.getOrDefault(false)

    companion object {
        const val DEFAULT_REQUEST_LIFETIME_MILLIS = 5 * 60 * 1000L
        const val MAX_REQUEST_LIFETIME_MILLIS = 10 * 60 * 1000L
        const val MAX_PENDING_REQUESTS = 4
        const val MAX_AUTHORIZATION_CODE_LENGTH = 4096
    }
}
