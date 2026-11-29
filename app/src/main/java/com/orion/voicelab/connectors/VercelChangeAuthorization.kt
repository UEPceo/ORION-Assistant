package com.orion.voicelab.connectors

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

/** A short-lived, single-use permit bound to one exact Vercel operation and argument set. */
data class VercelMutationPermit internal constructor(
    val operation: String,
    val argumentsHash: String,
    val expiresAtMs: Long,
    internal val nonce: String
)

/**
 * Owner-controlled authorization boundary for every Vercel mutation or resource-consuming action.
 * The exact phrase arms one authorization; the next concrete allowlisted mutation consumes it
 * to create a permit bound to that operation and its complete arguments.
 */
object VercelChangeAuthorization {
    const val REQUIRED_PHRASE = "Cambio autorizado por Eduardo alamo García"
    const val PERMIT_TTL_MS = 120_000L

    val ALLOWED_MUTATIONS = setOf(
        "create_project", "update_project", "delete_project",
        "create_deployment", "deploy", "promote_deployment", "rollback_deployment",
        "cancel_deployment", "trigger_build", "trigger_deployment",
        "create_environment_variable", "update_environment_variable", "delete_environment_variable",
        "create_domain", "update_domain", "delete_domain",
        "create_database", "create_storage", "create_integration",
        "run_function", "execute_function"
    )

    private var pendingAuthorizationExpiresAtMs: Long = 0L
    private val issuedPermits = mutableMapOf<String, VercelMutationPermit>()

    fun isExplicitlyAuthorized(userMessage: String): Boolean =
        userMessage == REQUIRED_PHRASE

    @Synchronized
    fun acceptAuthorizationMessage(
        userMessage: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!isExplicitlyAuthorized(userMessage)) return false
        pendingAuthorizationExpiresAtMs = nowMs + PERMIT_TTL_MS
        return true
    }

    @Synchronized
    fun issuePermit(
        action: ConnectorAction,
        nowMs: Long = System.currentTimeMillis()
    ): VercelMutationPermit? {
        if (pendingAuthorizationExpiresAtMs < nowMs) {
            pendingAuthorizationExpiresAtMs = 0L
            return null
        }
        val operation = action.operation.trim().lowercase()
        if (action.connectorId != ConnectorId.VERCEL ||
            action.risk == ConnectorRisk.READ_ONLY ||
            operation !in ALLOWED_MUTATIONS ||
            action.arguments.isEmpty()
        ) return null

        pendingAuthorizationExpiresAtMs = 0L
        val permit = VercelMutationPermit(
            operation = operation,
            argumentsHash = hashArguments(action.arguments),
            expiresAtMs = nowMs + PERMIT_TTL_MS,
            nonce = UUID.randomUUID().toString()
        )
        issuedPermits[permit.nonce] = permit
        return permit
    }

    @Synchronized
    fun isValidPermit(
        permit: VercelMutationPermit?,
        action: ConnectorAction,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (permit == null || permit.expiresAtMs < nowMs) return false
        val stored = issuedPermits[permit.nonce] ?: return false
        return stored == permit &&
            action.connectorId == ConnectorId.VERCEL &&
            action.operation.trim().lowercase() == permit.operation &&
            hashArguments(action.arguments) == permit.argumentsHash
    }

    @Synchronized
    fun consumePermit(
        permit: VercelMutationPermit?,
        action: ConnectorAction,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!isValidPermit(permit, action, nowMs)) return false
        issuedPermits.remove(permit!!.nonce)
        return true
    }

    private fun hashArguments(arguments: Map<String, String>): String {
        val canonical = arguments.toSortedMap().entries.joinToString("\n") { (key, value) ->
            key.length.toString() + ":" + key + value.length + ":" + value
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }
}
