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
        if (operation == "inspect") return inspect()
        val kind = when (operation) {
            "click" -> PescaIABrowserInteraction.ActionKind.CLICK
            "fill" -> PescaIABrowserInteraction.ActionKind.FILL
            "select" -> PescaIABrowserInteraction.ActionKind.SELECT
            "submit" -> PescaIABrowserInteraction.ActionKind.SUBMIT
            "scroll" -> PescaIABrowserInteraction.ActionKind.SCROLL
            else -> return ConnectorResult.Failure("Operación DOM de PescaIA no reconocida.", false)
        }
        val current = snapshot ?: return ConnectorResult.NeedsUserInput("Primero inspecciona la página abierta de PescaIA para obtener los controles y sus identificadores.")
        if (current.url != currentUrl) {
            snapshot = null
            return ConnectorResult.Failure("La página ha cambiado. Vuelve a inspeccionarla antes de actuar.", false)
        }
        val request = PescaIABrowserInteraction.Request(
            kind = kind,
            pageVersion = arguments["page_version"]?.toLongOrNull() ?: -1L,
            nodeId = arguments["node_id"],
            value = arguments["value"],
            userRequestedExactAction = true,
            confirmationGranted = confirmed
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
        val succeeded = result == "true"
        if (!succeeded) return ConnectorResult.Failure("La página no pudo completar la acción solicitada. Inspecciona de nuevo el DOM.", true)
        if (kind != PescaIABrowserInteraction.ActionKind.SCROLL) snapshot = null
        return ConnectorResult.Success("Acción '$operation' ejecutada en la página activa de PescaIA.")
    }

    private suspend fun inspect(): ConnectorResult {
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
        val controls = elements.take(100).joinToString("\n") { element ->
            val label = element.label.ifBlank { element.text }.ifBlank { element.tag }
            "id=${element.nodeId}; tipo=${element.tag}; rol=${element.role}; etiqueta=${label.take(100)}; habilitado=${element.enabled}; editable=${element.editable}" +
                if (element.options.isEmpty()) "" else "; opciones=" + element.options.filter { it.enabled }.take(30).joinToString(", ") { "${it.label} [value=${it.value}]" }
        }
        return ConnectorResult.Success(
            "Página: ${page.title}\nURL: ${page.url}\npage_version=${page.version}\nControles detectados: ${elements.size}\n$controls\n\nTexto visible:\n${page.visibleText.take(4_000)}"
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
