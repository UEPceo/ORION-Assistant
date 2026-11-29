package com.orion.voicelab.connectors

import org.junit.Assert.*
import org.junit.Test
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

class SocialOAuthAuthorizationTest {
    private var now = 1_000_000L
    private val oauth = SocialOAuthAuthorization(nowMillis = { now })
    private val redirect = "https://orion.example.com/oauth/callback"

    private fun config(provider: SocialOAuthProvider = SocialOAuthProvider.YOUTUBE) =
        SocialOAuthProviderConfiguration(
            provider = provider,
            authorizationEndpoint = "https://accounts.example.com/authorize",
            clientId = "public-client-id",
            redirectUri = redirect,
            scopes = setOf("video.upload", "profile.read"),
            requiresPkce = true
        )

    @Test
    fun createsHttpsAuthorizationRequestWithStateAndS256Pkce() {
        val request = oauth.begin(config())
        val uri = URI(request.authorizationUrl)
        val query = uri.rawQuery.split("&").associate {
            val parts = it.split("=", limit = 2)
            java.net.URLDecoder.decode(parts[0], "UTF-8") to
                java.net.URLDecoder.decode(parts[1], "UTF-8")
        }
        assertEquals("https", uri.scheme)
        assertEquals(request.state, query["state"])
        assertEquals("S256", query["code_challenge_method"])
        assertNotNull(request.codeVerifier)
        val expected = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(request.codeVerifier!!.toByteArray(Charsets.US_ASCII))
        )
        assertEquals(expected, query["code_challenge"])
        assertFalse(query.containsKey("client_secret"))
    }

    @Test
    fun acceptsMatchingCallbackOnlyOnce() {
        val request = oauth.begin(config())
        val accepted = oauth.consumeCallback(
            SocialOAuthProvider.YOUTUBE, request.state, "$redirect?code=authorization-code&state=${request.state}", "authorization-code"
        )
        assertTrue(accepted is SocialOAuthCallbackResult.Accepted)
        assertEquals(
            SocialOAuthCallbackResult.Rejected(Rejection.NO_PENDING_REQUEST),
            oauth.consumeCallback(SocialOAuthProvider.YOUTUBE, request.state, redirect, "authorization-code")
        )
    }

    @Test
    fun rejectsProviderAndRedirectMismatchWithoutConsumingValidRequest() {
        val request = oauth.begin(config())
        assertEquals(
            SocialOAuthCallbackResult.Rejected(Rejection.PROVIDER_MISMATCH),
            oauth.consumeCallback(SocialOAuthProvider.INSTAGRAM, request.state, redirect, "code")
        )
        assertEquals(
            SocialOAuthCallbackResult.Rejected(Rejection.REDIRECT_MISMATCH),
            oauth.consumeCallback(SocialOAuthProvider.YOUTUBE, request.state, "https://evil.example/callback", "code")
        )
        assertTrue(
            oauth.consumeCallback(SocialOAuthProvider.YOUTUBE, request.state, "$redirect?code=code&state=${request.state}", "code")
                is SocialOAuthCallbackResult.Accepted
        )
    }

    @Test
    fun rejectsExpiredAndBlankAuthorizationCodes() {
        val expired = oauth.begin(config())
        now = expired.expiresAtEpochMillis + 1
        assertEquals(
            SocialOAuthCallbackResult.Rejected(Rejection.EXPIRED),
            oauth.consumeCallback(SocialOAuthProvider.YOUTUBE, expired.state, redirect, "code")
        )

        val fresh = oauth.begin(config())
        assertEquals(
            SocialOAuthCallbackResult.Rejected(Rejection.INVALID_CODE),
            oauth.consumeCallback(SocialOAuthProvider.YOUTUBE, fresh.state, redirect, " ")
        )
    }

    @Test
    fun rejectsInsecureEndpointsAndRedirects() {
        listOf(
            config().copy(authorizationEndpoint = "http://accounts.example.com/authorize"),
            config().copy(redirectUri = "orion://oauth/callback"),
            config().copy(redirectUri = "https:///missing-host")
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { oauth.begin(invalid) }
        }
    }

    @Test
    fun extraParametersCannotOverrideSecurityFields() {
        val invalid = config().copy(extraAuthorizationParameters = mapOf("state" to "attacker"))
        assertThrows(IllegalArgumentException::class.java) { oauth.begin(invalid) }
    }
}
