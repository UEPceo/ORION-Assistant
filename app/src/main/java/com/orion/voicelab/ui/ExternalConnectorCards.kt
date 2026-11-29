package com.orion.voicelab.ui

import org.json.JSONTokener

import org.json.JSONObject
import com.orion.voicelab.connectors.PescaIABrowserSessionRegistry

import androidx.compose.ui.window.DialogProperties

import androidx.compose.ui.window.Dialog

import androidx.compose.ui.viewinterop.AndroidView

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState


import android.webkit.WebViewClient

import android.webkit.WebView

import android.webkit.WebSettings

import android.webkit.WebResourceRequest

import android.webkit.SslErrorHandler

import android.net.http.SslError

import android.annotation.SuppressLint

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun GoogleMapsConnectorCard() {
    val context = LocalContext.current
    var destination by rememberSaveable { mutableStateOf("") }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Google Maps", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Busca lugares o abre navegación. La ubicación solo se comparte con Maps al iniciar una ruta; ORION no realiza seguimiento en segundo plano.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(destination, { destination = it.take(240) }, modifier = Modifier.fillMaxWidth(), label = { Text("Lugar o dirección") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (destination.isBlank()) Toast.makeText(context, "Escribe un lugar o dirección.", Toast.LENGTH_SHORT).show()
                    else openMaps(context, Uri.parse("geo:0,0?q=" + Uri.encode(destination)))
                }, modifier = Modifier.weight(1f)) { Text("Buscar") }
                Button(onClick = {
                    if (destination.isBlank()) Toast.makeText(context, "Escribe un destino.", Toast.LENGTH_SHORT).show()
                    else openMaps(context, Uri.parse("google.navigation:q=" + Uri.encode(destination)))
                }, modifier = Modifier.weight(1f)) { Text("Navegar") }
            }
        }
    }
}

@Composable
fun PescaIAConnectorCard() {
    var browserOpen by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("PescaIA Surfcasting", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Navegador integrado para consultar páginas dinámicas e interactuar con sus controles. El acceso a datos privados de cuenta sigue pendiente de autorización/API específica.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = { browserOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir navegador de PescaIA")
            }
        }
    }
    if (browserOpen) {
        PescaIAEmbeddedBrowser(initialUrl = "https://pescaisurfcasting.company/") {
            browserOpen = false
        }
    }
}

private fun openMaps(context: android.content.Context, uri: Uri) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(context, "No hay una aplicación de mapas compatible.", Toast.LENGTH_LONG).show() }
}

private fun openPescaIA(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(context, "No se pudo abrir PescaIA.", Toast.LENGTH_LONG).show() }
}


@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PescaIAEmbeddedBrowser(
    initialUrl: String,
    onDismiss: () -> Unit
) {
    var pageStatus by remember { mutableStateOf("Cargando PescaIA…") }
    var detectedElements by remember { mutableStateOf<Int?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    val currentWebView by rememberUpdatedState(webView)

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
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            settings.safeBrowsingEnabled = true
                        }
                        webViewClient = object : WebViewClient() {
                            private fun allowed(address: String): Boolean = runCatching {
                                val uri = android.net.Uri.parse(address)
                                uri.scheme.equals("https", true) &&
                                    (uri.port == -1 || uri.port == 443) &&
                                    uri.host?.lowercase() in setOf("pescaisurfcasting.company", "www.pescaisurfcasting.company") &&
                                    uri.userInfo == null
                            }.getOrDefault(false)

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val safe = allowed(request.url.toString())
                                if (!safe) pageStatus = "Navegación externa bloqueada por seguridad."
                                return !safe
                            }

                            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                if (!allowed(url)) {
                                    view.stopLoading()
                                    pageStatus = "Redirección fuera del dominio autorizado; navegación cancelada."
                                } else {
                                    pageStatus = "Cargando página…"
                                    detectedElements = null
                                }
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                if (allowed(url)) pageStatus = url
                            }

                            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                                handler.cancel()
                                pageStatus = "Conexión HTTPS no válida; navegación cancelada."
                            }
                        }
                        webView = this
                        PescaIABrowserSessionRegistry.attach(this)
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
            currentWebView?.apply {
                PescaIABrowserSessionRegistry.detach(this)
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
