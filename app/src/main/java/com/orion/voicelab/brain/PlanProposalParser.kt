package com.orion.voicelab.brain

import com.orion.voicelab.connectors.ConnectorId
import org.json.JSONObject
import java.util.Locale

sealed interface PlanProposalParseResult {
    data class Valid(val plan: OrionPlan) : PlanProposalParseResult
    data class Invalid(val errors: List<String>) : PlanProposalParseResult
}

/** Strict parser for structured LLM plan proposals. Parsing never executes a plan. Parsing never executes a plan. */
object PlanProposalParser {
    private const val MAX_INPUT_CHARS = 24_000
    private const val MAX_STEPS = 12
    private const val MAX_TEXT_FIELD = 1_200
    private val supportedReadOperations = mapOf(
        ConnectorId.GMAIL to setOf("search_messages", "get_message", "read_latest_message"),
        ConnectorId.GITHUB to setOf("list_repositories", "get_issue", "list_commits", "list_workflow_runs", "list_files", "list_issues"),
        ConnectorId.GOOGLE_MAPS to setOf("search_place"),
        ConnectorId.PESCAIA to setOf("search_public", "inspect", "scroll"),
        ConnectorId.INSTAGRAM to setOf("list_accounts", "get_publish_status"),
        ConnectorId.TIKTOK to setOf("list_accounts", "get_publish_status"),
        ConnectorId.YOUTUBE to setOf("list_accounts", "get_publish_status"),
        ConnectorId.FACEBOOK to setOf("list_accounts", "get_publish_status")
    )
    private val supportedWriteOperations = mapOf(
        ConnectorId.PESCAIA to setOf("click", "fill", "select", "submit")
    )

    fun parse(raw: String, planId: String): PlanProposalParseResult {
        if (raw.length !in 2..MAX_INPUT_CHARS) return invalid("La propuesta está vacía o supera el límite de tamaño.")
        if (planId.isBlank() || planId.length > 100) return invalid("Identificador de plan no válido.")
        return try {
            val root = JSONObject(raw)
            val goal = readText(root, "goal", MAX_TEXT_FIELD).trim()
            val stepsJson = root.optJSONArray("steps") ?: return invalid("La propuesta no contiene un array de pasos.")
            if (stepsJson.length() !in 1..MAX_STEPS) return invalid("El plan debe contener entre 1 y $MAX_STEPS pasos.")

            require(!root.has("budget") || root.optJSONObject("budget") != null) { "El presupuesto debe ser un objeto JSON." }
            val budgetJson = root.optJSONObject("budget") ?: JSONObject()
            val budget = ExecutionBudget(
                maxSteps = readInt(budgetJson, "maxSteps", MAX_STEPS).also { require(it in 1..MAX_STEPS) },
                maxRetriesPerStep = readInt(budgetJson, "maxRetriesPerStep", 1).also { require(it in 0..3) },
                maxDurationMs = readLong(budgetJson, "maxDurationMs", 5 * 60_000L).also { require(it in 1L..30L * 60_000L) }
            )
            val steps = mutableListOf<PlannedStep>()
            for (index in 0 until stepsJson.length()) {
                val item = stepsJson.optJSONObject(index) ?: return invalid("El paso ${index + 1} no es un objeto JSON.")
                val id = readText(item, "id", 80).trim()
                val title = readText(item, "title", 180).trim()
                val rationale = readText(item, "rationale", MAX_TEXT_FIELD).trim()
                require(id.isNotBlank() && title.isNotBlank()) { "Cada paso necesita identificador y título." }
                val kindText = readText(item, "kind", 40)
                val riskText = readText(item, "risk", 40)
                val kind = runCatching { PlanStepKind.valueOf(kindText.uppercase(Locale.ROOT)) }.getOrNull()
                    ?: return invalid("Tipo de paso desconocido en la posición ${index + 1}.")
                val risk = runCatching { PlanRisk.valueOf(riskText.uppercase(Locale.ROOT)) }.getOrNull()
                    ?: return invalid("Riesgo desconocido en la posición ${index + 1}.")

                val dependencies = mutableSetOf<String>()
                require(!item.has("dependsOn") || item.optJSONArray("dependsOn") != null) { "dependsOn debe ser un array JSON." }
                val dependenciesJson = item.optJSONArray("dependsOn")
                if (dependenciesJson != null) {
                    for (i in 0 until dependenciesJson.length()) {
                        val dependency = dependenciesJson.opt(i)
                        require(dependency is String && dependency.isNotBlank() && dependency.length <= 80) {
                            "Dependencia no válida en el paso $id."
                        }
                        require(dependencies.add(dependency)) { "Dependencia duplicada en el paso $id." }
                    }
                }

                val arguments = linkedMapOf<String, String>()
                require(!item.has("connectorArguments") || item.optJSONObject("connectorArguments") != null) { "connectorArguments debe ser un objeto JSON." }
                val argumentsJson = item.optJSONObject("connectorArguments") ?: JSONObject()
                val keys = argumentsJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    require(key.length <= 100) { "Clave de argumento demasiado larga en el paso $id." }
                    val value = argumentsJson.opt(key)
                    require(value is String && value.length <= MAX_TEXT_FIELD) {
                        "Todos los argumentos deben ser texto plano y no superar $MAX_TEXT_FIELD caracteres."
                    }
                    arguments[key] = value
                }

                val connectorName = readOptionalText(item, "connectorId", 80).takeUnless { it.isBlank() || it == "null" }
                val connectorId = if (connectorName == null) null else {
                    runCatching { ConnectorId.valueOf(connectorName.uppercase(Locale.ROOT)) }.getOrNull()
                        ?: return invalid("Conector no reconocido en el paso $id.")
                }
                val operation = readOptionalText(item, "connectorOperation", 100).takeUnless { it.isBlank() || it == "null" }
                val localKinds = setOf(
                    PlanStepKind.LOCAL_CREATE_TASK,
                    PlanStepKind.LOCAL_CREATE_NOTE,
                    PlanStepKind.LOCAL_CREATE_REMINDER
                )
                if (kind == PlanStepKind.CONNECTOR_READ) {
                    if (connectorId == null || operation.isNullOrBlank()) {
                        return invalid("El paso externo $id necesita conector y operación explícitos.")
                    }
                    if (operation !in supportedReadOperations[connectorId].orEmpty()) {
                        return invalid("La operación $operation no está implementada para $connectorId.")
                    }
                    if (connectorId == ConnectorId.PESCAIA && operation == "inspect") {
                        val offset = arguments["offset"]?.toIntOrNull()
                        val limit = arguments["limit"]?.toIntOrNull()
                        val textOffset = arguments["text_offset"]?.toIntOrNull()
                        val textLimit = arguments["text_limit"]?.toIntOrNull()
                        if (offset != null && offset !in 0..500) return invalid("El offset DOM de $id debe estar entre 0 y 500.")
                        if (limit != null && limit !in 1..100) return invalid("El límite DOM de $id debe estar entre 1 y 100.")
                        if (textOffset != null && textOffset !in 0..12_000) return invalid("El offset de texto de $id no es válido.")
                        if (textLimit != null && textLimit !in 1..4_000) return invalid("El límite de texto de $id no es válido.")
                    }
                    val requiredArguments = when (connectorId to operation) {
                        ConnectorId.GMAIL to "search_messages" -> setOf("query")
                        ConnectorId.GMAIL to "get_message" -> setOf("message_id")
                        ConnectorId.GITHUB to "get_issue" -> setOf("repository", "number")
                        ConnectorId.GITHUB to "list_commits",
                        ConnectorId.GITHUB to "list_workflow_runs",
                        ConnectorId.GITHUB to "list_files",
                        ConnectorId.GITHUB to "list_issues" -> setOf("repository")
                        ConnectorId.GOOGLE_MAPS to "search_place" -> setOf("destination")
                        ConnectorId.PESCAIA to "search_public" -> setOf("query")
                        ConnectorId.PESCAIA to "scroll" -> emptySet(),
                        ConnectorId.INSTAGRAM to "get_publish_status",
                        ConnectorId.TIKTOK to "get_publish_status",
                        ConnectorId.YOUTUBE to "get_publish_status",
                        ConnectorId.FACEBOOK to "get_publish_status" -> setOf("idempotency_key")
                        else -> emptySet()
                    }
                    val missingArguments = requiredArguments - arguments.keys
                    if (missingArguments.isNotEmpty()) return invalid("Al paso $id le faltan argumentos: ${missingArguments.joinToString()}.")
                } else if (kind == PlanStepKind.CONNECTOR_WRITE) {
                    if (connectorId == null || operation.isNullOrBlank()) {
                        return invalid("La escritura externa $id necesita conector y operación explícitos.")
                    }
                    if (operation !in supportedWriteOperations[connectorId].orEmpty()) {
                        return invalid("La escritura $operation no está implementada para $connectorId.")
                    }
                    if (connectorId != ConnectorId.PESCAIA || risk < PlanRisk.HIGH ||
                        !readBoolean(item, "requiresApproval", risk >= PlanRisk.MEDIUM)) {
                        return invalid("Las acciones DOM de PescaIA requieren riesgo HIGH y confirmación contextual.")
                    }
                    val requiredArguments = when (operation) {
                        "click", "submit" -> emptySet()
                        "fill", "select" -> setOf("value")
                        else -> emptySet()
                    }
                    val missingArguments = requiredArguments - arguments.keys
                    if (missingArguments.isNotEmpty()) return invalid("A la acción $id le faltan argumentos: ${missingArguments.joinToString()}.")
                    if (arguments["target"].isNullOrBlank()) {
                        return invalid("La acción DOM $id necesita la etiqueta visible exacta en target.")
                    }
                    val nodeId = arguments["node_id"]
                    if (nodeId != null && nodeId.toIntOrNull()?.let { it in 0..499 } != true) {
                        return invalid("El node_id de $id no es válido.")
                    }
                    val pageVersion = arguments["page_version"]
                    if (pageVersion != null && pageVersion.toLongOrNull()?.let { it > 0L } != true) {
                        return invalid("El page_version de $id no es válido.")
                    }
                    if (nodeId != null && pageVersion == null) {
                        return invalid("El node_id de $id necesita page_version.")
                    }
                } else if (kind in localKinds) {
                    if (connectorId != null || operation != null) return invalid("Los pasos locales no admiten conectores.")
                    if (kind != PlanStepKind.LOCAL_CREATE_NOTE && arguments["title"].isNullOrBlank()) return invalid("El paso local $id necesita título.")
                    if (kind == PlanStepKind.LOCAL_CREATE_NOTE && arguments["content"].isNullOrBlank() && arguments["notes"].isNullOrBlank()) return invalid("La nota $id necesita contenido.")
                    if (kind == PlanStepKind.LOCAL_CREATE_REMINDER) {
                        val rawReminder = arguments["reminderAtMs"].orEmpty()
                        val reminderAt = rawReminder.toLongOrNull()
                        if (reminderAt == null && PlanOutputReferences.find(listOf(rawReminder)).isEmpty()) return invalid("El recordatorio $id necesita reminderAtMs válido o una referencia de salida.")
                        if (reminderAt != null && reminderAt <= System.currentTimeMillis()) return invalid("El recordatorio $id debe estar en el futuro.")
                    }
                } else {
                    return invalid("Tipo de paso no ejecutable en esta fase: $kind.")
                }

                steps += PlannedStep(
                    id = id,
                    kind = kind,
                    title = title,
                    rationale = rationale,
                    risk = risk,
                    dependsOn = dependencies,
                    requiresApproval = readBoolean(item, "requiresApproval", risk >= PlanRisk.MEDIUM),
                    idempotencyKey = readOptionalText(item, "idempotencyKey", 160).takeUnless { it.isBlank() || it == "null" },
                    inputSummary = readText(item, "inputSummary", MAX_TEXT_FIELD),
                    connectorId = connectorId,
                    connectorOperation = operation,
                    connectorArguments = arguments
                )
            }

            val plan = OrionPlan(planId, goal, steps, budget, PlanStatus.READY)
            val validation = PlanValidator.validate(plan)
            if (!validation.valid) PlanProposalParseResult.Invalid(validation.errors)
            else PlanProposalParseResult.Valid(plan)
        } catch (error: Exception) {
            invalid("JSON de plan no válido: ${error::class.java.simpleName}.")
        }
    }

    private fun readText(json: JSONObject, key: String, maxLength: Int): String {
        if (!json.has(key) || json.isNull(key)) return ""
        val value = json.opt(key)
        require(value is String && value.length <= maxLength) {
            "El campo $key debe ser texto y no superar $maxLength caracteres."
        }
        return value
    }

    private fun readOptionalText(json: JSONObject, key: String, maxLength: Int): String =
        readText(json, key, maxLength)

    private fun readInt(json: JSONObject, key: String, default: Int): Int {
        if (!json.has(key)) return default
        val value = json.opt(key)
        require(value is Number) { "El campo $key debe ser numérico." }
        return value.toInt().also { require(value.toDouble() == it.toDouble()) { "El campo $key debe ser entero." } }
    }

    private fun readLong(json: JSONObject, key: String, default: Long): Long {
        if (!json.has(key)) return default
        val value = json.opt(key)
        require(value is Number) { "El campo $key debe ser numérico." }
        return value.toLong().also { require(value.toDouble() == it.toDouble()) { "El campo $key debe ser entero." } }
    }

    private fun readBoolean(json: JSONObject, key: String, default: Boolean): Boolean {
        if (!json.has(key)) return default
        val value = json.opt(key)
        require(value is Boolean) { "El campo $key debe ser booleano." }
        return value
    }

    private fun invalid(message: String) = PlanProposalParseResult.Invalid(listOf(message))
}
