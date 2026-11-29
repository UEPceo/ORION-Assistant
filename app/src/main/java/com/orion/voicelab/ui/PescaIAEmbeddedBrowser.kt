package com.orion.voicelab.ui

import android.annotation.SuppressLint
import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject
import org.json.JSONTokener

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun PescaIAEmbeddedBrowser(
    initialUrl: String,
    onDismiss: () -> Unit
) {
    var pageStatus by remember { mutableStateOf("Cargando PescaIA…") }
    var detectedElements by remember { mutableStateOf<Int?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("PescaIA Surfcasting", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { webView?.takeIf { it.canGoBack() }?.goBack() }) { Text("Atrás") }
                OutlinedButton(onClick = { webView?.reload() }) { Text("Recargar") }
                OutlinedButton(onClick = onDismiss) { Text("Cerrar") }
            }
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(false)
                        settings.safeBrowsingEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val uri = request.url
                                val allowed = uri.scheme.equals("https", true) &&
                                    (uri.port == -1 || uri.port == 443) &&
                                    uri.host?.lowercase() in setOf("pescaisurfcasting.company", "www.pescaisurfcasting.company") &&
                                    uri.userInfo == null
                                if (!allowed) pageStatus = "Navegación externa bloqueada por seguridad."
                                return !allowed
                            }

                            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                pageStatus = "Cargando página…"
                                detectedElements = null
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                pageStatus = url
                            }

                            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                                handler.cancel()
                                pageStatus = "Conexión HTTPS no válida; navegación cancelada."
                            }
                        }
                        webView = this
                        loadUrl(initialUrl)
                    }
                },
                update = { if (webView !== it) webView = it }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        webView?.evaluateJavascript(com.orion.voicelab.connectors.PescaIABrowserInteraction.snapshotScript()) { raw ->
                            detectedElements = runCatching {
                                val jsonText = JSONTokener(raw).nextValue() as String
                                JSONObject(jsonText).optJSONArray("elements")?.length() ?: 0
                            }.getOrNull()
                            pageStatus = if (detectedElements != null) "Página inspeccionada" else "No se pudo inspeccionar el DOM."
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Inspeccionar elementos") }
                Text(
                    detectedElements?.let { "$it controles detectados" } ?: pageStatus,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                loadUrl("about:blank")
                clearHistory()
                removeAllViews()
                destroy()
            }
            webView = null
        }
    }
}
