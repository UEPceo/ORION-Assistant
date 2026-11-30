package com.orion.voicelab.connectors

import org.json.JSONObject

private const val MAX_SOCIAL_ACCOUNTS = 10
private const val MAX_SOCIAL_SCOPES = 12
private const val MAX_SOCIAL_SUMMARY_CHARS = 2_000
private const val MAX_SOCIAL_METADATA_CHARS = 16_384

private fun safeSocialMetadata(value: String, maxChars: Int): String =
    value.filter { it >= ' ' && it != '\u007f' }.take(maxChars)

/** Narrow contract keeps the dispatcher adapter testable without Android or network access. */
interface SocialBrokerOperations {
    suspend fun isConfigured(): Boolean
    suspend fun hasSession(provider: SocialBrokerProvider): Boolean
    suspend fun listAccounts(provider: SocialBrokerProvider): List<SocialBrokerAccount>
    suspend fun createPublishPreview(provider: SocialBrokerProvider, accountId: String, content: JSONObject): JSONObject
    suspend fun approvePublish(provider: SocialBrokerProvider, draftId: String, contentHash: String, userConfirmed: Boolean): JSONObject
    suspend fun publish(provider: SocialBrokerProvider, approvalId: String): JSONObject
    suspend fun getPublishStatus(provider: SocialBrokerProvider, idempotencyKey: String): JSONObject
    suspend fun disconnect(provider: SocialBrokerProvider, accountId: String)
}

/** Registered social providers use the same deterministic dispatcher as planner actions. */
class SocialOrionConnector(
    private val provider: SocialBrokerProvider,
    private val api: SocialBrokerOperations
) : OrionConnector {
    override val descriptor = ConnectorDescriptor(
        id = provider.connectorId,
        displayName = provider.name.lowercase().replaceFirstChar { it.uppercase() },
        description = "Cuenta social conectada mediante OAuth oficial y broker seguro. Publicación con vista previa y aprobación individual.",
        capabilities = setOf(
            ConnectorCapability.READ,
            ConnectorCapability.CREATE_DRAFT,
            ConnectorCapability.SEND,
            ConnectorCapability.DELETE
        ),
        isImplemented = true,
        operations = setOf(
            "list_accounts", "create_publish_preview", "approve_publish",
            "publish", "get_publish_status", "disconnect_account"
        )
    )

    override suspend fun connectionState(): ConnectorConnectionState = try {
        if (!api.isConfigured()) ConnectorConnectionState.NOT_CONFIGURED
        else if (api.hasSession(provider)) ConnectorConnectionState.CONNECTED
        else ConnectorConnectionState.NOT_CONFIGURED
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ConnectorConnectionState.ERROR
    }

    override suspend fun execute(action: ConnectorAction): ConnectorResult {
        if (action.connectorId != provider.connectorId) {
            return ConnectorResult.Failure("El proveedor social no coincide con la acción.", false)
        }
        val expectedRisk = when (action.operation) {
            "list_accounts", "get_publish_status" -> ConnectorRisk.READ_ONLY
            "create_publish_preview", "approve_publish" -> ConnectorRisk.REVERSIBLE_WRITE
            "publish" -> ConnectorRisk.EXTERNAL_SIDE_EFFECT
            "disconnect_account" -> ConnectorRisk.DESTRUCTIVE
            else -> return ConnectorResult.Failure("Operación social no permitida.", false)
        }
        if (action.risk != expectedRisk) {
            return ConnectorResult.Failure("La operación social tiene una clasificación de riesgo incorrecta.", false)
        }

        return try {
            when (action.operation) {
                "list_accounts" -> {
                    val accounts = api.listAccounts(provider).take(MAX_SOCIAL_ACCOUNTS)
                    val accountData = org.json.JSONArray()
                    val summaries = mutableListOf<String>()
                    accounts.forEach { account ->
                        val id = safeSocialMetadata(account.id, 128)
                        if (id.length < 8) return@forEach
                        val displayName = safeSocialMetadata(account.displayName, 128)
                            .ifBlank { provider.name }
                        val providerAccountId = safeSocialMetadata(account.providerAccountId, 128)
                        val scopes = org.json.JSONArray()
                        account.scopes.asSequence()
                            .take(MAX_SOCIAL_SCOPES)
                            .map { safeSocialMetadata(it, 64) }
                            .filter { it.isNotBlank() }
                            .forEach(scopes::put)
                        accountData.put(
                            JSONObject()
                                .put("id", id)
                                .put("providerAccountId", providerAccountId)
                                .put("displayName", displayName)
                                .put("scopes", scopes)
                        )
                        summaries += "$displayName — cuenta $id"
                    }
                    val summary = if (summaries.isEmpty()) {
                        "No hay cuentas conectadas en " + provider.name + "."
                    } else summaries.joinToString("\n").take(MAX_SOCIAL_SUMMARY_CHARS)
                    val metadata = accountData.toString()
                    require(metadata.length <= MAX_SOCIAL_METADATA_CHARS) {
                        "Los metadatos de cuentas superan el límite permitido."
                    }
                    ConnectorResult.Success(summary, metadata)
                }
                "create_publish_preview" -> {
                    val accountId = action.arguments["account_id"].orEmpty()
                    val rawContent = action.arguments["content_json"].orEmpty()
                    if (accountId.isBlank() || rawContent.isBlank()) {
                        return ConnectorResult.NeedsUserInput("Indica la cuenta y el contenido JSON que debe prepararse.")
                    }
                    val preview = api.createPublishPreview(provider, accountId, JSONObject(rawContent))
                    ConnectorResult.Success(
                        "Vista previa preparada para " + preview.optString("destination") + ". Revisa el contenido antes de aprobar.",
                        preview.toString()
                    )
                }
                "approve_publish" -> {
                    val draftId = action.arguments["draft_id"].orEmpty()
                    val contentHash = action.arguments["content_hash"].orEmpty()
                    if (draftId.isBlank() || contentHash.isBlank()) {
                        return ConnectorResult.NeedsUserInput("Faltan el identificador de la vista previa o su huella de contenido.")
                    }
                    val approval = api.approvePublish(provider, draftId, contentHash, userConfirmed = true)
                    ConnectorResult.Success("Aprobación individual creada. Solo permite publicar esta vista previa una vez.", approval.getString("approvalId"))
                }
                "publish" -> {
                    val approvalId = action.arguments["approval_id"].orEmpty()
                    if (approvalId.isBlank()) return ConnectorResult.NeedsUserInput("Falta la aprobación individual de esta publicación.")
                    val receipt = api.publish(provider, approvalId)
                    val status = receipt.optString("status")
                    val summary = when (status) {
                        "PUBLISHED" -> "Contenido publicado correctamente en " + provider.name + "."
                        "PENDING" -> "La plataforma está procesando el contenido en " + provider.name + "."
                        "UNKNOWN" -> "Resultado incierto en " + provider.name + ". No se reintentará automáticamente."
                        else -> "La plataforma no ha confirmado la publicación en " + provider.name + "."
                    }
                    ConnectorResult.Success(summary, receipt.toString())
                }
                "get_publish_status" -> {
                    val key = action.arguments["idempotency_key"].orEmpty()
                    if (key.isBlank()) return ConnectorResult.NeedsUserInput("Indica el identificador de la publicación.")
                    val receipt = api.getPublishStatus(provider, key)
                    ConnectorResult.Success("Estado de publicación en " + provider.name + ": " + receipt.optString("status") + ".", receipt.toString())
                }
                "disconnect_account" -> {
                    val accountId = action.arguments["account_id"].orEmpty()
                    if (accountId.isBlank()) return ConnectorResult.NeedsUserInput("Indica la cuenta que quieres desconectar.")
                    api.disconnect(provider, accountId)
                    ConnectorResult.Success("Cuenta desconectada de " + provider.name + ".")
                }
                else -> ConnectorResult.Failure("Operación social no permitida.", false)
            }
        } catch (_: kotlinx.coroutines.CancellationException) {
            throw kotlinx.coroutines.CancellationException("Operación social cancelada.")
        } catch (_: Exception) {
            ConnectorResult.Failure("El servicio social no pudo completar la operación.", true)
        }
    }
}
