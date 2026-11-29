package com.orion.voicelab.connectors

import android.net.Uri
import com.orion.voicelab.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Base64

object SocialBrokerConnectionEvents {
    val changes = MutableSharedFlow<SocialBrokerProvider>(replay = 1, extraBufferCapacity = 4)
    fun notifyChanged(provider: SocialBrokerProvider) { changes.tryEmit(provider) }
}

enum class SocialBrokerProvider(val connectorId: ConnectorId, val route: String) {
    INSTAGRAM(ConnectorId.INSTAGRAM, "instagram"),
    TIKTOK(ConnectorId.TIKTOK, "tiktok"),
    YOUTUBE(ConnectorId.YOUTUBE, "youtube"),
    FACEBOOK(ConnectorId.FACEBOOK, "facebook")
}

data class SocialBrokerAccount(
    val id: String,
    val provider: SocialBrokerProvider,
    val providerAccountId: String,
    val displayName: String,
    val scopes: List<String>
)

/**
 * Android client for ORION's server-side social broker.
 * Provider access and refresh tokens never enter Android.
 */
class SocialBrokerApiClient(
    private val credentialStore: ConnectorCredentialStore,
    private val baseUrl: String = BuildConfig.ORION_SOCIAL_BROKER_BASE_URL
) : SocialBrokerOperations {

    suspend fun beginConnection(provider: SocialBrokerProvider): String = withContext(Dispatchers.IO) {
        val response = request(
            method = "POST",
            path = "/v1/social/${provider.route}/connect",
            installationSecret = installationSecret(),
            body = JSONObject()
        )
        response.getString("authorizationUrl").also { authorizationUrl ->
            requireProviderAuthorizationUrl(provider, authorizationUrl)
        }
    }

    suspend fun consumeAppLink(uri: Uri): SocialBrokerAccount = withContext(Dispatchers.IO) {
        val base = brokerBaseUrl()
        require(uri.scheme.equals("https", ignoreCase = true) && uri.port in listOf(-1, 443) &&
            uri.userInfo == null && uri.fragment == null) { "Retorno OAuth no seguro." }
        require(uri.host.equals(base.host, ignoreCase = true)) { "El dominio de retorno no coincide." }
        require(uri.path == "/social/connected") { "Ruta de retorno OAuth no válida." }
        val provider = SocialBrokerProvider.entries.firstOrNull {
            it.route.equals(uri.getQueryParameter("provider"), ignoreCase = true)
        } ?: throw IllegalArgumentException("Proveedor OAuth no válido.")
        val code = uri.getQueryParameter("code").orEmpty()
        require(code.isNotBlank() && code.length <= 256) { "Código de conexión no válido." }

        val response = request(
            method = "POST",
            path = "/v1/social/session/exchange",
            installationSecret = installationSecret(),
            body = JSONObject().put("code", code)
        )
        val sessionToken = response.getString("sessionToken")
        val accountId = response.getString("accountId")
        require(sessionToken.matches(Regex("[A-Za-z0-9_-]{32,128}")) &&
            accountId.matches(Regex("[A-Za-z0-9_-]{8,128}"))) {
            "El servidor devolvió una sesión no válida."
        }
        val expiresIn = response.optLong("expiresIn", 900L)
        require(expiresIn in 60L..3_600L) { "La duración de la sesión devuelta no es válida." }
        val accountsResponse = request(
            method = "GET",
            path = "/v1/social/accounts",
            sessionToken = sessionToken
        )
        val accounts = accountsResponse.optJSONArray("accounts") ?: JSONArray()
        val account = (0 until accounts.length())
            .mapNotNull(accounts::optJSONObject)
            .firstOrNull {
                it.optString("id") == accountId &&
                    it.optString("provider").equals(provider.name, ignoreCase = true)
            }
            ?: throw IllegalStateException("El proveedor autorizado no coincide con la cuenta devuelta por el servicio.")
        val scopes = account.optJSONArray("scopes") ?: JSONArray()
        val stored = JSONObject()
            .put("sessionToken", sessionToken)
            .put("accountId", accountId)
            .put("expiresAt", System.currentTimeMillis() + expiresIn * 1_000L)
        credentialStore.save(provider.connectorId, stored.toString().toByteArray(Charsets.UTF_8))

        SocialBrokerAccount(
            id = accountId,
            provider = provider,
            providerAccountId = account.optString("providerAccountId"),
            displayName = account.optString("displayName"),
            scopes = (0 until scopes.length()).mapNotNull { scopes.optString(it).takeIf { it.isNotBlank() } }
        )
    }

    override suspend fun listAccounts(provider: SocialBrokerProvider): List<SocialBrokerAccount> = withContext(Dispatchers.IO) {
        val session = readSession(provider)
        val response = request(
            method = "GET",
            path = "/v1/social/accounts",
            sessionToken = session.first
        )
        val accounts = response.optJSONArray("accounts") ?: JSONArray()
        buildList {
            for (index in 0 until accounts.length()) {
                val item = accounts.optJSONObject(index) ?: continue
                if (!item.optString("provider").equals(provider.name, ignoreCase = true)) continue
                val scopes = item.optJSONArray("scopes") ?: JSONArray()
                add(
                    SocialBrokerAccount(
                        id = item.optString("id"),
                        provider = provider,
                        providerAccountId = item.optString("providerAccountId"),
                        displayName = item.optString("displayName"),
                        scopes = (0 until scopes.length()).mapNotNull { scopes.optString(it).takeIf { it.isNotBlank() } }
                    )
                )
            }
        }
    }

    override suspend fun createPublishPreview(
        provider: SocialBrokerProvider,
        accountId: String,
        content: JSONObject
    ): JSONObject = withContext(Dispatchers.IO) {
        val session = readSession(provider)
        request(
            method = "POST",
            path = "/v1/social/publish/preview",
            sessionToken = session.first,
            body = JSONObject().put("accountId", accountId).put("content", content)
        )
    }

    override suspend fun approvePublish(
        provider: SocialBrokerProvider,
        draftId: String,
        contentHash: String,
        userConfirmed: Boolean
    ): JSONObject = withContext(Dispatchers.IO) {
        val session = readSession(provider)
        request(
            method = "POST",
            path = "/v1/social/publish/approve",
            sessionToken = session.first,
            body = JSONObject()
                .put("draftId", draftId)
                .put("contentHash", contentHash)
                .put("userConfirmed", userConfirmed)
        )
    }

    override suspend fun publish(
        provider: SocialBrokerProvider,
        approvalId: String
    ): JSONObject = withContext(Dispatchers.IO) {
        val session = readSession(provider)
        request(
            method = "POST",
            path = "/v1/social/publish",
            sessionToken = session.first,
            body = JSONObject().put("approvalId", approvalId),
            readTimeoutMs = if (provider == SocialBrokerProvider.YOUTUBE) {
                YOUTUBE_UPLOAD_READ_TIMEOUT_MS
            } else {
                SOCIAL_PUBLISH_READ_TIMEOUT_MS
            }
        )
    }

    override suspend fun getPublishStatus(
        provider: SocialBrokerProvider,
        idempotencyKey: String
    ): JSONObject = withContext(Dispatchers.IO) {
        val session = readSession(provider)
        request(
            method = "GET",
            path = "/v1/social/publish/${encodePathSegment(idempotencyKey)}/status",
            sessionToken = session.first
        )
    }

    override suspend fun disconnect(provider: SocialBrokerProvider, accountId: String) = withContext(Dispatchers.IO) {
        val session = readSession(provider)
        val accountsResponse = request(
            method = "GET",
            path = "/v1/social/accounts",
            sessionToken = session.first
        )
        val remainingAccountId = (0 until (accountsResponse.optJSONArray("accounts")?.length() ?: 0))
            .mapNotNull { accountsResponse.optJSONArray("accounts")?.optJSONObject(it) }
            .firstOrNull {
                it.optString("id") != accountId &&
                    it.optString("provider").equals(provider.name, ignoreCase = true) &&
                    it.optString("id").matches(Regex("[A-Za-z0-9_-]{8,128}"))
            }?.optString("id")

        request(
            method = "DELETE",
            path = "/v1/social/accounts/${encodePathSegment(accountId)}",
            sessionToken = session.first
        )

        // Keep the provider connected when other managed pages/channels remain.
        if (remainingAccountId == null) {
            credentialStore.delete(provider.connectorId)
        } else {
            runCatching {
                val refreshed = request(
                    method = "POST",
                    path = "/v1/social/session/refresh",
                    installationSecret = installationSecret(),
                    body = JSONObject().put("accountId", remainingAccountId)
                )
                val nextToken = refreshed.getString("sessionToken")
                require(nextToken.matches(Regex("[A-Za-z0-9_-]{32,128}")))
                require(refreshed.optString("accountId") == remainingAccountId)
                val expiresIn = refreshed.optLong("expiresIn", -1L)
                require(expiresIn in 60L..3_600L)
                credentialStore.save(
                    provider.connectorId,
                    JSONObject()
                        .put("sessionToken", nextToken)
                        .put("accountId", remainingAccountId)
                        .put("expiresAt", System.currentTimeMillis() + expiresIn * 1_000L)
                        .toString().toByteArray(Charsets.UTF_8)
                )
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                credentialStore.delete(provider.connectorId)
            }
        }
        Unit
    }

    override suspend fun hasSession(provider: SocialBrokerProvider): Boolean = withContext(Dispatchers.IO) {
        try {
            readSession(provider)
            true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun isConfigured(): Boolean = withContext(Dispatchers.IO) {
        try {
            brokerBaseUrl()
            true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun readSession(provider: SocialBrokerProvider): Pair<String, String> {
        val bytes = credentialStore.read(provider.connectorId)
            ?: throw IllegalStateException("El conector ${provider.name} no está conectado.")
        val stored = JSONObject(bytes.toString(Charsets.UTF_8))
        val token = stored.optString("sessionToken")
        val accountId = stored.optString("accountId")
        val expiresAt = stored.optLong("expiresAt", 0L)
        require(token.matches(Regex("[A-Za-z0-9_-]{32,128}")) &&
            accountId.matches(Regex("[A-Za-z0-9_-]{8,128}")) && expiresAt > 0L) {
            "La sesión local del conector no es válida."
        }
        if (expiresAt > System.currentTimeMillis() + SESSION_REFRESH_SKEW_MS) {
            return token to accountId
        }
        val refreshed = request(
            method = "POST",
            path = "/v1/social/session/refresh",
            installationSecret = installationSecret(),
            body = JSONObject().put("accountId", accountId)
        )
        val nextToken = refreshed.getString("sessionToken")
        require(nextToken.matches(Regex("[A-Za-z0-9_-]{32,128}"))) { "El servicio devolvió una sesión no válida." }
        require(refreshed.optString("accountId") == accountId) {
            "El servicio intentó renovar una cuenta distinta."
        }
        require(refreshed.has("expiresIn")) { "El servicio no indicó la duración de la sesión." }
        val expiresIn = refreshed.optLong("expiresIn", -1L)
        require(expiresIn in 60L..3_600L) { "La duración de la sesión devuelta no es válida." }
        val updated = JSONObject()
            .put("sessionToken", nextToken)
            .put("accountId", accountId)
            .put("expiresAt", System.currentTimeMillis() + expiresIn * 1_000L)
        credentialStore.save(provider.connectorId, updated.toString().toByteArray(Charsets.UTF_8))
        return nextToken to accountId
    }

    private suspend fun installationSecret(): String {
        val existing = credentialStore.read(ConnectorId.SOCIAL_BROKER_INSTALLATION)
            ?.toString(Charsets.UTF_8)
            ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{40,128}")) }
        if (existing != null) return existing
        val bytes = ByteArray(32).also(SecureRandom()::nextBytes)
        val generated = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        credentialStore.save(ConnectorId.SOCIAL_BROKER_INSTALLATION, generated.toByteArray(Charsets.UTF_8))
        return generated
    }

    private fun request(
        method: String,
        path: String,
        installationSecret: String? = null,
        sessionToken: String? = null,
        body: JSONObject? = null,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): JSONObject {
        val endpoint = URL(brokerBaseUrl().toString().trimEnd('/') + path)
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            installationSecret?.let { setRequestProperty("X-Orion-Installation", it) }
            sessionToken?.let { setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.use { readBoundedUtf8(it, MAX_RESPONSE_BYTES) }.orEmpty()
            val json = runCatching { JSONObject(responseText) }
                .getOrElse { throw IllegalStateException("El servicio social devolvió una respuesta no válida.") }
            if (status !in 200..299) {
                throw IllegalStateException(json.optString("message").ifBlank { "El servicio social no pudo completar la operación." })
            }
            return json
        } finally {
            connection.disconnect()
        }
    }

    private fun brokerBaseUrl(): URL {
        require(baseUrl.isNotBlank()) { "El servicio social todavía no está configurado." }
        val url = URL(baseUrl)
        require(url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null &&
            url.query == null && url.ref == null && url.port in setOf(-1, 443) &&
            (url.path.isNullOrBlank() || url.path == "/")) {
            "La URL del servicio social debe usar HTTPS."
        }
        return url
    }

    private fun requireProviderAuthorizationUrl(provider: SocialBrokerProvider, value: String) {
        val url = URL(value)
        val expectedHost = when (provider) {
            SocialBrokerProvider.INSTAGRAM -> "www.instagram.com"
            SocialBrokerProvider.TIKTOK -> "www.tiktok.com"
            SocialBrokerProvider.YOUTUBE -> "accounts.google.com"
            SocialBrokerProvider.FACEBOOK -> "www.facebook.com"
        }
        require(url.protocol == "https" && url.host.equals(expectedHost, ignoreCase = true) &&
            url.userInfo == null && url.port in setOf(-1, 443)) {
            "El proveedor devolvió una URL de autorización no permitida."
        }
    }

    private fun encodePathSegment(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 20_000
        // Broker-side media publishing can take up to 10 minutes; keep the Android socket alive.
        const val SOCIAL_PUBLISH_READ_TIMEOUT_MS = 11 * 60 * 1_000
        const val YOUTUBE_UPLOAD_READ_TIMEOUT_MS = SOCIAL_PUBLISH_READ_TIMEOUT_MS
        const val MAX_RESPONSE_BYTES = 64 * 1024
        const val SESSION_REFRESH_SKEW_MS = 60_000L
    }
}


/** Reads at most maxBytes from an untrusted HTTP response, failing closed on overflow. */
internal fun readBoundedUtf8(input: InputStream, maxBytes: Int): String {
    require(maxBytes > 0) { "Response limit must be positive." }
    val output = ByteArrayOutputStream(minOf(maxBytes, 8 * 1024))
    val buffer = ByteArray(8 * 1024)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        if (total + count > maxBytes) {
            throw IllegalStateException("El servicio social superó el tamaño máximo de respuesta.")
        }
        output.write(buffer, 0, count)
        total += count
    }
    return output.toString(Charsets.UTF_8.name())
}
