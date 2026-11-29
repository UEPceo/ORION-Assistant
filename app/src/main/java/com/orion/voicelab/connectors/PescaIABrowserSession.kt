package com.orion.voicelab.connectors

import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Bridges planner operations to the currently visible, user-owned PescaIA WebView.
 * No background browser is created: the user must open the connector first.
 */
internal object PescaIABrowserSessionRegistry {
    @Volatile private var active: WeakReference<WebView>? = null
    @Volatile private var session: PescaIABrowserSession? = null

    fun attach(webView: WebView) {
        active = WeakReference(webView)
        session = PescaIABrowserSession(webView)
    }

    fun detach(webView: WebView) {
        if (active?.get() === webView) {
            active = null
            session = null
        }
    }

    fun current(): PescaIABrowserSession? =
        session?.takeIf { active?.get() != null }
}

internal class PescaIABrowserSession(private val webView: WebView) {
    private var snapshot: PescaIABrowserInteraction.PageSnapshot? = null
    private var version = 0L

    suspend fun execute(operation: String, arguments: Map<String, String>, confirmed: Boolean): ConnectorResult {
        val currentUrl = withContext(Dispatchers.Main) { webView.url }
        if (currentUrl?.let(PescaIABrowserInteraction::isAllowedPageUrl) != true) {
            snapshot = null
            return ConnectorResult.Failure("El navegador no está en una página autorizada de PescaIA.", false)
        }
        if (operation == "inspect") return inspect(arguments)
        val kind = when (operation) {
            "click" -> PescaIABrowserInteraction.ActionKind.CLICK
            "fill" -> PescaIABrowserInteraction.ActionKind.FILL
            "select" -> PescaIABrowserInteraction.ActionKind.SELECT
            "submit" -> PescaIABrowserInteraction.ActionKind.SUBMIT
            "scroll" -> PescaIABrowserInteraction.ActionKind.SCROLL
            else -> return ConnectorResult.Failure("Operación DOM de PescaIA no reconocida.", false)
        }
        if (snapshot?.url != currentUrl || snapshot == null) {
            val inspection = inspect()
            if (inspection !is ConnectorResult.Success) return inspection
        }
        val current = snapshot ?: return ConnectorResult.Failure("No se pudo inspeccionar la página actual.", true)
        val requestedVersion = arguments["page_version"]?.toLongOrNull()
        if (requestedVersion != null && requestedVersion != current.version) {
            return ConnectorResult.Failure("La inspección DOM está obsoleta. Vuelve a inspeccionar antes de actuar.", false)
        }

        val explicitNodeId = arguments["node_id"]?.takeIf { it.isNotBlank() }
        if (explicitNodeId != null && requestedVersion == null) {
            return ConnectorResult.Failure("Un node_id debe ir acompañado de page_version para evitar actuar sobre un control obsoleto.", false)
        }
        val targetLabel = arguments["target"]?.trim().orEmpty()
        if (targetLabel.isBlank() && kind != PescaIABrowserInteraction.ActionKind.SCROLL) {
            return ConnectorResult.NeedsUserInput("Indica la etiqueta visible exacta del control.")
        }
        val nodeId = when {
            kind == PescaIABrowserInteraction.ActionKind.SCROLL -> null
            explicitNodeId != null -> {
                val element = current.elements.firstOrNull { it.nodeId == explicitNodeId }
                    ?: return ConnectorResult.Failure("El identificador DOM no pertenece a la inspección actual.", false)
                if (targetLabel.isNotBlank() && !matchesTarget(element, targetLabel)) {
                    return ConnectorResult.Failure("El identificador y la etiqueta del control no coinciden.", false)
                }
                explicitNodeId
            }
            targetLabel.isNotBlank() -> {
                val matches = current.elements.filter { matchesTarget(it, targetLabel) }
                when (matches.size) {
                    0 -> return ConnectorResult.Failure("No he encontrado un control visible con la etiqueta '$targetLabel'.", false)
                    1 -> matches.single().nodeId
                    else -> return ConnectorResult.NeedsUserInput("Hay varios controles llamados '$targetLabel'. Indica cuál quieres usar.")
                }
            }
            else -> return ConnectorResult.NeedsUserInput("Indica la etiqueta visible del control que quieres utilizar.")
        }

        var actionValue = arguments["value"]
        if (kind == PescaIABrowserInteraction.ActionKind.SCROLL && actionValue.isNullOrBlank()) actionValue = "600"
        if (kind == PescaIABrowserInteraction.ActionKind.SELECT) {
            val element = current.elements.firstOrNull { it.nodeId == nodeId }
                ?: return ConnectorResult.Failure("No se encontró el selector indicado.", false)
            val requestedOption = actionValue?.trim().orEmpty()
            if (requestedOption.isBlank()) return ConnectorResult.NeedsUserInput("Indica la opción que quieres seleccionar.")
            val options = element.options.filter { it.enabled && (it.value == requestedOption || it.label.equals(requestedOption, true)) }
            when (options.size) {
                0 -> return ConnectorResult.Failure("La opción solicitada no existe o está deshabilitada.", false)
                1 -> actionValue = options.single().value
                else -> return ConnectorResult.NeedsUserInput("Hay varias opciones coincidentes. Indica el valor exacto.")
            }
        }

        val request = PescaIABrowserInteraction.Request(
            kind = kind,
            pageVersion = current.version,
            nodeId = nodeId,
            value = actionValue,
            userRequestedExactAction = true,
            confirmationGranted = confirmed,
            expectedLabel = targetLabel.takeIf { it.isNotBlank() }
        )
        when (PescaIABrowserInteraction.decide(current, request)) {
            PescaIABrowserInteraction.Decision.DENY ->
                return ConnectorResult.Failure("Acción rechazada: el control no existe, está obsoleto o no pertenece a PescaIA.", false)
            PescaIABrowserInteraction.Decision.MANUAL_ONLY ->
                return ConnectorResult.NeedsUserInput("Este campo debe completarse manualmente en el navegador.")
            PescaIABrowserInteraction.Decision.REQUIRE_CONFIRMATION ->
                return ConnectorResult.ConfirmationRequired(
                    ConnectorAction(ConnectorId.PESCAIA, operation, arguments, ConnectorRisk.EXTERNAL_SIDE_EFFECT),
                    "Esta acción requiere confirmación explícita antes de ejecutarse."
                )
            PescaIABrowserInteraction.Decision.ALLOW -> Unit
        }
        val script = PescaIABrowserInteraction.actionScript(request)
            ?: return ConnectorResult.Failure("No se pudo construir una acción DOM segura.", false)
        val result = evaluate(script)
        if (result != "true") return ConnectorResult.Failure("La página no pudo completar la acción solicitada. Inspecciona de nuevo el DOM.", true)
        if (kind != PescaIABrowserInteraction.ActionKind.SCROLL) snapshot = null
        return ConnectorResult.Success("Acción '$operation' ejecutada en la página activa de PescaIA.")
    }

    private fun matchesTarget(element: PescaIABrowserInteraction.Element, target: String): Boolean {
        val expected = target.trim().lowercase()
        return expected.isNotBlank() &&
            (element.label.trim().lowercase() == expected || element.text.trim().lowercase() == expected)
    }

    private suspend fun inspect(arguments: Map<String, String> = emptyMap()): ConnectorResult {
        val raw = evaluate(PescaIABrowserInteraction.snapshotScript())
        val root = runCatching { JSONObject(raw) }.getOrNull()
            ?: return ConnectorResult.Failure("La respuesta DOM de PescaIA no es válida.", true)
        val elementsJson = root.optJSONArray("elements")
            ?: return ConnectorResult.Failure("La página no devolvió controles inspeccionables.", true)
        version += 1
        val elements = buildList {
            for (index in 0 until elementsJson.length()) {
                val item = elementsJson.optJSONObject(index) ?: continue
                add(PescaIABrowserInteraction.Element(
                    nodeId = item.optString("nodeId"),
                    tag = item.optString("tag"),
                    role = item.optString("role"),
                    label = item.optString("label"),
                    text = item.optString("text"),
                    href = item.optString("href").takeIf { it.isNotBlank() && it != "null" },
                    inputType = item.optString("inputType").takeIf { it.isNotBlank() && it != "null" },
                    enabled = item.optBoolean("enabled", false),
                    editable = item.optBoolean("editable", false),
                    formId = item.optString("formId").takeIf { it.isNotBlank() && it != "null" },
                    options = buildList {
                        val options = item.optJSONArray("options")
                        if (options != null) for (optionIndex in 0 until options.length()) {
                            val option = options.optJSONObject(optionIndex) ?: continue
                            add(PescaIABrowserInteraction.Option(
                                value = option.optString("value"),
                                label = option.optString("label"),
                                enabled = option.optBoolean("enabled", false)
                            ))
                        }
                    }
                ))
            }
        }
        val page = PescaIABrowserInteraction.PageSnapshot(
            url = root.optString("url"),
            version = version,
            title = root.optString("title"),
            visibleText = root.optString("text").take(12_000),
            elements = elements
        )
        if (!PescaIABrowserInteraction.isAllowedPageUrl(page.url)) {
            return ConnectorResult.Failure("El origen de la página no está autorizado.", false)
        }
        snapshot = page
        val offset = arguments["offset"]?.toIntOrNull()?.coerceIn(0, 500) ?: 0
        val limit = arguments["limit"]?.toIntOrNull()?.coerceIn(1, 100) ?: 100
        val textOffset = arguments["text_offset"]?.toIntOrNull()?.coerceIn(0, 12_000) ?: 0
        val textLimit = arguments["text_limit"]?.toIntOrNull()?.coerceIn(1, 4_000) ?: 4_000
        val controls = elements.drop(offset).take(limit).joinToString("\n") { element ->
            val label = element.label.ifBlank { element.text }.ifBlank { element.tag }
            "id=${element.nodeId}; tipo=${element.tag}; rol=${element.role}; etiqueta=${label.take(100)}; habilitado=${element.enabled}; editable=${element.editable}" +
                if (element.options.isEmpty()) "" else "; opciones=" + element.options.filter { it.enabled }.take(30).joinToString(", ") { "${it.label} [value=${it.value}]" }
        }
        return ConnectorResult.Success(
            "Página: ${page.title}\nURL: ${page.url}\npage_version=${page.version}\nControles detectados: ${elements.size}; mostrando ${offset + 1}-${(offset + limit).coerceAtMost(elements.size)}\n$controls\n\nTexto visible (desde ${textOffset}):\n${page.visibleText.drop(textOffset).take(textLimit)}"
        )
    }

    private suspend fun evaluate(script: String): String = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            webView.evaluateJavascript(script) { value ->
                if (continuation.isActive) {
                    val decoded = runCatching { JSONTokener(value ?: "null").nextValue()?.toString().orEmpty() }
                        .getOrDefault("")
                    continuation.resume(decoded)
                }
            }
        }
    }
}
