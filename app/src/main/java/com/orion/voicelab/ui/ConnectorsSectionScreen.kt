package com.orion.voicelab.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.orion.voicelab.connectors.AndroidKeystoreConnectorCredentialStore
import com.orion.voicelab.connectors.ConnectorDescriptor
import com.orion.voicelab.connectors.ConnectorAction
import com.orion.voicelab.connectors.ConnectorRisk
import com.orion.voicelab.connectors.ConnectorResult
import com.orion.voicelab.connectors.SocialBrokerApiClient
import com.orion.voicelab.connectors.SocialBrokerConnectionEvents
import com.orion.voicelab.connectors.SocialBrokerProvider
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import com.orion.voicelab.connectors.gmail.GmailCredentialManager
import com.orion.voicelab.connectors.github.GitHubCredentialManager
import com.orion.voicelab.connectors.github.GitHubDeviceAuthorizationResult
import com.orion.voicelab.connectors.github.GitHubDeviceFlowAuthenticator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun ConnectorsSectionScreen(
    viewModel: VoiceLabViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val codeEngineeringState by viewModel.codeEngineeringState.collectAsStateWithLifecycle()
    val credentialStore = remember(context) { AndroidKeystoreConnectorCredentialStore(context) }
    val githubCredentials = remember(credentialStore) { GitHubCredentialManager(credentialStore) }
    val githubAuth = remember { GitHubDeviceFlowAuthenticator() }
    val socialBroker = remember(credentialStore) { SocialBrokerApiClient(credentialStore) }
    val gmailCredentials = remember(credentialStore, context) {
        GmailCredentialManager(credentialStore, silentRefresh = {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(GMAIL_READONLY_SCOPE)))
                .build()
            val result = Tasks.await(Identity.getAuthorizationClient(context).authorize(request))
            if (result.hasResolution()) null else {
                val token = result.accessToken.orEmpty()
                if (token.isBlank()) null else GmailCredentialManager.RefreshedToken(
                    token,
                    result.tokenResponseParams?.getString("expires_in")?.toLongOrNull() ?: 3_600L
                )
            }
        })
    }
    var gmailConnected by remember { mutableStateOf(false) }
    var gmailBusy by remember { mutableStateOf(false) }
    var gmailStatus by remember { mutableStateOf("No conectado") }

    val saveGmailAuthorization: (AuthorizationResult) -> Unit = { authorizationResult ->
        scope.launch {
            try {
                val accessToken = authorizationResult.accessToken.orEmpty()
                require(accessToken.isNotBlank()) { "Google no devolvió un token de acceso." }
                val expiresIn = authorizationResult.tokenResponseParams
                    ?.getString("expires_in")
                    ?.toLongOrNull()
                    ?: 3_600L
                gmailCredentials.save(accessToken, expiresIn)
                gmailConnected = true
                gmailStatus = "Gmail autorizado para lectura. ORION renovará el token silenciosamente cuando Google lo permita."
            } catch (_: Exception) {
                gmailConnected = false
                gmailStatus = "No se pudo guardar la autorización de Gmail."
            } finally {
                gmailBusy = false
            }
        }
    }

    val gmailAuthorizationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            runCatching {
                Identity.getAuthorizationClient(context)
                    .getAuthorizationResultFromIntent(result.data!!)
            }.onSuccess(saveGmailAuthorization)
                .onFailure {
                    gmailBusy = false
                    gmailStatus = "Google no pudo completar la autorización."
                }
        } else {
            gmailBusy = false
            gmailStatus = "Autorización de Gmail cancelada."
        }
    }
    var githubConnected by remember { mutableStateOf(false) }
    var githubBusy by remember { mutableStateOf(false) }
    var githubUserCode by remember { mutableStateOf<String?>(null) }
    var githubStatus by remember { mutableStateOf("No conectado") }

    LaunchedEffect(gmailCredentials) {
        gmailConnected = runCatching { gmailCredentials.isConnected() }.getOrDefault(false)
        gmailStatus = if (gmailConnected) "Token de lectura guardado de forma cifrada" else "No conectado"
    }

    LaunchedEffect(githubCredentials) {
        githubConnected = runCatching { githubCredentials.isConnected() }.getOrDefault(false)
        githubStatus = if (githubConnected) "Token guardado de forma cifrada" else "No conectado"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Conectores de ORION",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Servicios externos independientes del núcleo offline. La conexión a Internet solo se utilizará cuando actives un proveedor.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium
            ) {
                Text(
                    text = "Seguridad: las credenciales se almacenan cifradas con Android Keystore. Enviar, publicar, modificar o borrar contenido requerirá confirmación.",
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            SocialPublishingSecurityCard()
        }
        items(viewModel.connectorDescriptors, key = { it.id.name }) { connector ->
            if (!connector.isImplemented) {
                ConnectorProviderCard(connector)
            } else if (connector.id.name == "GMAIL") {
                GmailConnectorCard(
                    connector = connector,
                    connected = gmailConnected,
                    busy = gmailBusy,
                    status = gmailStatus,
                    onConnect = {
                        gmailBusy = true
                        gmailStatus = "Solicitando permiso de lectura a Google…"
                        val request = AuthorizationRequest.builder()
                            .setRequestedScopes(
                                listOf(Scope(GMAIL_READONLY_SCOPE))
                            )
                            .build()
                        try {
                            Identity.getAuthorizationClient(context)
                                .authorize(request)
                                .addOnSuccessListener { authorizationResult ->
                                    if (authorizationResult.hasResolution()) {
                                        val pendingIntent = authorizationResult.pendingIntent
                                        if (pendingIntent == null) {
                                            gmailBusy = false
                                            gmailStatus = "Google no proporcionó la pantalla de autorización."
                                        } else {
                                            runCatching {
                                                gmailAuthorizationLauncher.launch(
                                                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                                                )
                                            }.onFailure {
                                                gmailBusy = false
                                                gmailStatus = "No se pudo abrir la autorización de Google."
                                            }
                                        }
                                    } else {
                                        saveGmailAuthorization(authorizationResult)
                                    }
                                }
                                .addOnFailureListener {
                                    gmailBusy = false
                                    gmailStatus = "No se pudo iniciar la autorización de Gmail."
                                }
                        } catch (_: Exception) {
                            gmailBusy = false
                            gmailStatus = "Google Identity no está disponible en este dispositivo."
                        }
                    },
                    onDisconnect = {
                        gmailBusy = true
                        try {
                            Identity.getAuthorizationClient(context)
                                .revokeAccess(RevokeAccessRequest.builder().build())
                                .addOnCompleteListener { revokeTask ->
                                    scope.launch {
                                        runCatching { gmailCredentials.disconnect() }
                                        gmailConnected = false
                                        gmailBusy = false
                                        gmailStatus = if (revokeTask.isSuccessful) {
                                            "Acceso de Google revocado y credencial local eliminada."
                                        } else {
                                            "Credencial local eliminada; no se pudo confirmar la revocación en Google."
                                        }
                                    }
                                }
                        } catch (_: Exception) {
                            scope.launch {
                                runCatching { gmailCredentials.disconnect() }
                                gmailConnected = false
                                gmailBusy = false
                                gmailStatus = "Credencial local eliminada; Google Identity no pudo confirmar la revocación."
                            }
                        }
                    }
                )
            } else if (connector.id.name == "GITHUB") {
                GitHubConnectorCard(
                    connector = connector,
                    configured = githubAuth.isConfigured(),
                    connected = githubConnected,
                    busy = githubBusy,
                    userCode = githubUserCode,
                    status = githubStatus,
                    onConnect = {
                        scope.launch {
                            githubBusy = true
                            githubUserCode = null
                            try {
                                githubStatus = "Solicitando código seguro a GitHub…"
                                val authorization = githubAuth.requestAuthorization()
                                if (authorization.isFailure) {
                                    githubStatus = authorization.exceptionOrNull()?.message
                                        ?: "No se pudo iniciar la autorización."
                                    return@launch
                                }

                                val deviceAuthorization = authorization.getOrThrow()
                                githubUserCode = deviceAuthorization.userCode
                                githubStatus = "Introduce el código en GitHub para autorizar ORION."
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse(deviceAuthorization.verificationUri)
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.onFailure {
                                    githubStatus = "Abre github.com/login/device e introduce el código."
                                }

                                when (val result = githubAuth.awaitAuthorization(deviceAuthorization)) {
                                    is GitHubDeviceAuthorizationResult.Authorized -> {
                                        githubCredentials.save(result)
                                        githubConnected = true
                                        githubStatus = "GitHub App autorizada. ORION puede leer repositorios y aplicar cambios revisados en ramas de trabajo, además de abrir pull requests draft."
                                        githubUserCode = null
                                    }
                                    GitHubDeviceAuthorizationResult.AccessDenied -> {
                                        githubStatus = "Autorización rechazada en GitHub."
                                        githubUserCode = null
                                    }
                                    GitHubDeviceAuthorizationResult.Expired -> {
                                        githubStatus = "El código ha caducado. Puedes iniciar otra conexión."
                                        githubUserCode = null
                                    }
                                    is GitHubDeviceAuthorizationResult.Failed -> {
                                        githubStatus = result.message
                                        githubUserCode = null
                                    }
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                githubStatus = "No se pudo completar la conexión. Comprueba Internet e inténtalo de nuevo."
                                githubUserCode = null
                            } finally {
                                githubBusy = false
                            }
                        }
                    },
                    onDisconnect = {
                        scope.launch {
                            val removed = runCatching { githubCredentials.disconnect() }.isSuccess
                            githubConnected = false
                            githubUserCode = null
                            githubStatus = if (removed) {
                                "GitHub desconectado. Credencial local eliminada."
                            } else {
                                "No se pudo eliminar la credencial local de GitHub."
                            }
                        }
                    }
                )
            } else if (connector.id.name == "ANDROID_NOTES") {
                GoogleKeepConnectorCard()
            } else if (connector.id.name == "ANDROID_CALENDAR") {
                AndroidCalendarConnectorCard()
            } else if (connector.id.name == "GOOGLE_MAPS") {
                GoogleMapsConnectorCard()
            } else if (connector.id.name == "PESCAIA") {
                PescaIAConnectorCard()
            } else if (connector.id.name in setOf("INSTAGRAM", "TIKTOK", "YOUTUBE", "FACEBOOK")) {
                SocialConnectorCard(
                    connector = connector,
                    provider = SocialBrokerProvider.valueOf(connector.id.name),
                    api = socialBroker,
                    viewModel = viewModel
                )
            } else {
                ConnectorProviderCard(connector)
            }
        }
        item {
            CodeEngineeringCard(
                state = codeEngineeringState,
                onStartSession = { repository, base, branch, task, confirmed ->
                    viewModel.startCodeEngineeringSession(repository, base, branch, task, confirmed)
                },
                onPrepare = { session, task, paths ->
                    viewModel.prepareCodeEngineeringChange(session, task, paths)
                },
                onCommit = { session, digest, confirmed ->
                    viewModel.commitApprovedCodeEngineeringChange(session, digest, confirmed)
                },
                onCreatePullRequest = { session, title, body, confirmed ->
                    viewModel.createCodeEngineeringPullRequest(session, title, body, confirmed)
                },
                onRevoke = { session -> viewModel.revokeCodeEngineeringSession(session) }
            )
        }
    }
}

@Composable
private fun GmailConnectorCard(
    connector: ConnectorDescriptor,
    connected: Boolean,
    busy: Boolean,
    status: String,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(connector.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (connected) "Autorizado" else "Google Identity",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                )
            }
            Text(connector.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "SOLO LECTURA · búsqueda y metadatos de mensajes. No hay creación de borradores ni envío de correo.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Permiso inicial: lectura de mensajes. No se solicitan permisos para enviar ni modificar correo. Google puede exigir verificación de la app para este alcance.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (busy) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text("Esperando autorización de Google…", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (connected) {
                OutlinedButton(onClick = onDisconnect, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Desconectar Gmail")
                }
            } else {
                Button(onClick = onConnect, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "Autorizando…" else "Conectar Gmail")
                }
            }
        }
    }
}

private const val GMAIL_READONLY_SCOPE = "https://www.googleapis.com/auth/gmail.readonly"

@Composable
private fun GitHubConnectorCard(
    connector: ConnectorDescriptor,
    configured: Boolean,
    connected: Boolean,
    busy: Boolean,
    userCode: String?,
    status: String,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(connector.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (connected) "Autorizado" else "GitHub App Device Flow",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                )
            }
            Text(connector.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "LECTURA + ESCRITURA CON CONFIRMACIÓN · ramas, commits y PR según permisos de la GitHub App",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Los permisos efectivos los define la GitHub App y los repositorios que selecciones al instalarla. ORION no solicita scopes amplios de OAuth.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (userCode != null) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Código de autorización", style = MaterialTheme.typography.labelMedium)
                        Text(userCode, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("Escribe este código en github.com/login/device", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (busy) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text("Esperando autorización de GitHub…", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (connected) {
                OutlinedButton(onClick = onDisconnect, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Desconectar GitHub")
                }
            } else {
                Button(
                    onClick = onConnect,
                    enabled = configured && !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (busy) "Esperando autorización…" else "Conectar GitHub")
                }
                if (!configured) {
                    Text(
                        "Falta ORION_GITHUB_CLIENT_ID. Consulta docs/CONNECTORS_AUTHENTICATION.md para configurar la GitHub App.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectorProviderCard(
    connector: ConnectorDescriptor
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = connector.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = if (connector.isImplemented) "Disponible" else "No implementado",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
            Text(
                text = connector.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Permisos previstos: " + connector.capabilities.joinToString(" · ") {
                    when (it.name) {
                        "SEARCH" -> "Buscar"
                        "READ" -> "Leer"
                        "CREATE_DRAFT" -> "Borradores"
                        "SEND" -> "Enviar con confirmación"
                        "CREATE" -> "Crear con confirmación"
                        "UPDATE" -> "Modificar con confirmación"
                        "DELETE" -> "Borrar con confirmación"
                        "COMMENT" -> "Comentar con confirmación"
                        else -> it.name
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}

@Composable
private fun SocialPublishingSecurityCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Cuentas sociales y publicaciones",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Instagram, TikTok, YouTube y Facebook se conectarán mediante la pantalla oficial de autorización de cada proveedor. ORION nunca pedirá ni guardará tu contraseña de esas cuentas.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Antes de publicar, ORION mostrará cuenta, plataforma, contenido y privacidad. Cada publicación exigirá una aprobación independiente; conectar una cuenta no autoriza publicaciones futuras.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "El cliente Android, el broker OAuth y los flujos de vista previa y aprobación están preparados en el código. Las conexiones reales siguen desactivadas hasta configurar y desplegar el servicio, registrar las aplicaciones oficiales y superar las pruebas con cuentas reales.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}



@Composable
private fun SocialConnectorCard(
    connector: ConnectorDescriptor,
    provider: SocialBrokerProvider,
    api: SocialBrokerApiClient,
    viewModel: VoiceLabViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var accounts by remember(provider) { mutableStateOf(emptyList<com.orion.voicelab.connectors.SocialBrokerAccount>()) }
    var busy by remember(provider) { mutableStateOf(false) }
    var configured by remember(provider) { mutableStateOf(false) }
    var status by remember(provider) { mutableStateOf("Comprobando configuración…") }
    var showDisconnectConfirmation by remember(provider) { mutableStateOf(false) }

    val refresh: suspend () -> Unit = {
        configured = api.isConfigured()
        if (!configured) {
            accounts = emptyList()
            status = "Servicio OAuth pendiente de configurar."
        } else if (!api.hasSession(provider)) {
            accounts = emptyList()
            status = "No conectado"
        } else {
            runCatchingCancellable {
                val result = viewModel.dispatchConnectorAction(
                    ConnectorAction(
                        connectorId = provider.connectorId,
                        operation = "list_accounts",
                        risk = ConnectorRisk.READ_ONLY
                    ),
                    userRequestedExactAction = true
                )
                val success = result as? ConnectorResult.Success
                    ?: throw IllegalStateException((result as? ConnectorResult.Failure)?.safeMessage ?: "No se pudieron consultar las cuentas.")
                val accountData = org.json.JSONArray(success.externalId ?: "[]")
                (0 until accountData.length()).map { index ->
                    val item = accountData.getJSONObject(index)
                    com.orion.voicelab.connectors.SocialBrokerAccount(
                        id = item.getString("id"),
                        provider = provider,
                        providerAccountId = item.getString("providerAccountId"),
                        displayName = item.getString("displayName"),
                        scopes = item.optJSONArray("scopes")?.let { scopes ->
                            (0 until scopes.length()).map { scopeIndex -> scopes.getString(scopeIndex) }
                        }.orEmpty()
                    )
                }
            }.onSuccess { result ->
                accounts = result
                status = if (result.isEmpty()) "No conectado" else
                    result.joinToString { it.displayName.ifBlank { provider.name } }
            }.onFailure {
                accounts = emptyList()
                status = it.message ?: "No se pudo consultar la conexión."
            }
        }
    }

    LaunchedEffect(api, provider) {
        refresh()
        SocialBrokerConnectionEvents.changes.collect { changed ->
            if (changed == provider) refresh()
        }
    }
    DisposableEffect(lifecycleOwner, api, provider) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) scope.launch { refresh() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(connector.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (accounts.isNotEmpty()) "Conectado" else "OAuth oficial",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (accounts.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                )
            }
            Text(connector.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "PUBLICAR: vista previa + aprobación individual · DESCONECTAR: confirmación",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            if (accounts.isNotEmpty()) {
                accounts.forEach { account ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Destino: ${account.displayName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SocialPublishControls(provider = provider, accountId = account.id, viewModel = viewModel)
                    }
                }
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (busy) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text("Esperando autorización…", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (accounts.isNotEmpty()) {
                OutlinedButton(
                    onClick = { showDisconnectConfirmation = true },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Desconectar ${connector.displayName}")
                }
            } else {
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            status = "Preparando autorización segura…"
                            runCatchingCancellable { api.beginConnection(provider) }
                                .onSuccess { authorizationUrl ->
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authorizationUrl)))
                                    }.onFailure {
                                        status = "No se pudo abrir el navegador del sistema."
                                    }
                                }
                                .onFailure { status = it.message ?: "No se pudo iniciar OAuth." }
                            busy = false
                        }
                    },
                    enabled = !busy && configured,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Conectar ${connector.displayName}")
                }
            }
        }
    }

    if (showDisconnectConfirmation) {
        AlertDialog(
            onDismissRequest = { if (!busy) showDisconnectConfirmation = false },
            title = { Text("Desconectar cuenta") },
            text = {
                Text("Se desconectará ${accounts.firstOrNull()?.displayName ?: connector.displayName} de ${connector.displayName}. Si quedan otras cuentas, ORION mantendrá su sesión; si no, eliminará la sesión local.")
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            runCatchingCancellable {
                                val result = viewModel.dispatchConnectorAction(
                                    ConnectorAction(
                                        connectorId = provider.connectorId,
                                        operation = "disconnect_account",
                                        arguments = mapOf("account_id" to accounts.first().id),
                                        risk = ConnectorRisk.DESTRUCTIVE
                                    ),
                                    userRequestedExactAction = true,
                                    userConfirmed = true
                                )
                                if (result !is ConnectorResult.Success) {
                                    throw IllegalStateException((result as? ConnectorResult.Failure)?.safeMessage ?: "No se pudo desconectar la cuenta.")
                                }
                                runCatchingCancellable { api.listAccounts(provider) }.getOrDefault(emptyList())
                            }.onSuccess { remainingAccounts ->
                                accounts = remainingAccounts
                                status = if (remainingAccounts.isEmpty()) {
                                    "Cuenta desconectada."
                                } else {
                                    "Cuenta desconectada. Se mantienen ${remainingAccounts.size} destinos conectados."
                                }
                                SocialBrokerConnectionEvents.notifyChanged(provider)
                                showDisconnectConfirmation = false
                            }.onFailure {
                                status = it.message ?: "No se pudo desconectar la cuenta."
                            }
                            busy = false
                        }
                    }
                ) { Text("Desconectar") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { showDisconnectConfirmation = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}


@Composable
private fun SocialPublishControls(
    provider: SocialBrokerProvider,
    accountId: String,
    viewModel: VoiceLabViewModel
) {
    val scope = rememberCoroutineScope()
    var text by remember(accountId) { mutableStateOf("") }
    var mediaUrl by remember(accountId) { mutableStateOf("") }
    var title by remember(accountId) { mutableStateOf("") }
    var description by remember(accountId) { mutableStateOf("") }
    var mediaType by remember(accountId) { mutableStateOf("IMAGE") }
    var privacyLevel by remember(accountId) { mutableStateOf("SELF_ONLY") }
    var privacyStatus by remember(accountId) { mutableStateOf("private") }
    var tiktokBrandContent by remember(accountId) { mutableStateOf(false) }
    var tiktokOwnBusiness by remember(accountId) { mutableStateOf(false) }
    var tiktokAiGenerated by remember(accountId) { mutableStateOf(false) }
    var busy by remember(accountId) { mutableStateOf(false) }
    var status by remember(accountId) { mutableStateOf("") }
    var preview by remember(accountId) { mutableStateOf<JSONObject?>(null) }
    var pendingReceiptId by remember(accountId) { mutableStateOf<String?>(null) }

    fun buildContent(): JSONObject = when (provider) {
        SocialBrokerProvider.FACEBOOK -> JSONObject()
            .put("type", "TEXT")
            .put("text", text)
        SocialBrokerProvider.INSTAGRAM -> JSONObject()
            .put("type", mediaType.trim().uppercase())
            .put("mediaUrl", mediaUrl.trim())
            .put("caption", text)
        SocialBrokerProvider.TIKTOK -> JSONObject()
            .put("type", "VIDEO")
            .put("mediaUrl", mediaUrl.trim())
            .put("title", title)
            .put("privacyLevel", privacyLevel.trim())
            .put("disableComment", false)
            .put("disableDuet", false)
            .put("disableStitch", false)
            .put("brandContentToggle", tiktokBrandContent)
            .put("brandOrganicToggle", tiktokOwnBusiness)
            .put("isAigc", tiktokAiGenerated)
        SocialBrokerProvider.YOUTUBE -> JSONObject()
            .put("type", "VIDEO")
            .put("mediaUrl", mediaUrl.trim())
            .put("title", title)
            .put("description", description)
            .put("privacyStatus", privacyStatus.trim())
            .put("mimeType", "video/mp4")
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (provider) {
            SocialBrokerProvider.FACEBOOK -> {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Texto de la publicación") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5
                )
            }
            SocialBrokerProvider.INSTAGRAM -> {
                OutlinedTextField(
                    value = mediaType,
                    onValueChange = { mediaType = it },
                    label = { Text("Formato: IMAGE o VIDEO") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = mediaUrl,
                    onValueChange = { mediaUrl = it },
                    label = { Text("URL pública de imagen o vídeo") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Texto / descripción") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4
                )
            }
            SocialBrokerProvider.TIKTOK -> {
                OutlinedTextField(
                    value = mediaUrl,
                    onValueChange = { mediaUrl = it },
                    label = { Text("URL pública del vídeo") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Descripción del vídeo") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4
                )
                OutlinedTextField(
                    value = privacyLevel,
                    onValueChange = { privacyLevel = it },
                    label = { Text("Privacidad (SELF_ONLY por defecto)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Switch(checked = tiktokBrandContent, onCheckedChange = { tiktokBrandContent = it })
                    Text("Colaboración o contenido de marca")
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Switch(checked = tiktokOwnBusiness, onCheckedChange = { tiktokOwnBusiness = it })
                    Text("Promociona un negocio propio")
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Switch(checked = tiktokAiGenerated, onCheckedChange = { tiktokAiGenerated = it })
                    Text("Vídeo generado o modificado con IA")
                }
            }
            SocialBrokerProvider.YOUTUBE -> {
                OutlinedTextField(
                    value = mediaUrl,
                    onValueChange = { mediaUrl = it },
                    label = { Text("URL pública del vídeo MP4") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Título del vídeo") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descripción") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4
                )
                OutlinedTextField(
                    value = privacyStatus,
                    onValueChange = { privacyStatus = it },
                    label = { Text("Privacidad: private, unlisted o public") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        }
        Text(
            text = if (provider == SocialBrokerProvider.FACEBOOK) {
                "La publicación se realizará en la página seleccionada."
            } else {
                "El archivo debe estar alojado en un dominio HTTPS autorizado por ORION y, cuando corresponda, verificado por la plataforma."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    status = "Generando vista previa…"
                    runCatchingCancellable {
                        val result = viewModel.dispatchConnectorAction(
                            ConnectorAction(
                                connectorId = provider.connectorId,
                                operation = "create_publish_preview",
                                arguments = mapOf(
                                    "account_id" to accountId,
                                    "content_json" to buildContent().toString()
                                ),
                                risk = ConnectorRisk.REVERSIBLE_WRITE
                            ),
                            userRequestedExactAction = true,
                            userConfirmed = true
                        )
                        val success = result as? ConnectorResult.Success
                            ?: throw IllegalStateException((result as? ConnectorResult.Failure)?.safeMessage ?: "No se pudo preparar la vista previa.")
                        JSONObject(success.externalId ?: throw IllegalStateException("El dispatcher no devolvió la vista previa."))
                    }.onSuccess {
                        preview = it
                        status = "Revisa el destino y el contenido antes de autorizar."
                    }.onFailure {
                        status = it.message ?: "No se pudo preparar la publicación."
                    }
                    busy = false
                }
            },
            enabled = !busy && (provider == SocialBrokerProvider.FACEBOOK && text.isNotBlank() ||
                provider != SocialBrokerProvider.FACEBOOK && mediaUrl.isNotBlank()),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (busy) "Preparando…" else "Preparar publicación")
        }
        if (status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (provider == SocialBrokerProvider.TIKTOK && pendingReceiptId != null) {
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        runCatchingCancellable {
                            val result = viewModel.dispatchConnectorAction(
                                ConnectorAction(
                                    connectorId = provider.connectorId,
                                    operation = "get_publish_status",
                                    arguments = mapOf("idempotency_key" to pendingReceiptId!!),
                                    risk = ConnectorRisk.READ_ONLY
                                ),
                                userRequestedExactAction = true
                            )
                            val success = result as? ConnectorResult.Success
                                ?: throw IllegalStateException((result as? ConnectorResult.Failure)?.safeMessage ?: "No se pudo consultar el estado.")
                            JSONObject(success.externalId ?: "{}")
                        }.onSuccess { receipt ->
                            status = when (receipt.optString("status")) {
                                "PUBLISHED" -> "TikTok ha completado la publicación."
                                "FAILED" -> "TikTok ha rechazado la publicación."
                                else -> "TikTok sigue procesando el vídeo."
                            }
                            if (receipt.optString("status") != "PENDING") pendingReceiptId = null
                        }.onFailure { status = it.message ?: "No se pudo consultar el estado." }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Comprobar estado en TikTok")
            }
        }
    }

    preview?.let { current ->
        AlertDialog(
            onDismissRequest = { if (!busy) preview = null },
            title = { Text("Confirmar publicación") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Plataforma: ${provider.name}")
                    Text("Destino: ${current.optString("destination")}")
                    current.optJSONObject("content")?.let { content ->
                        val mediaUrl = content.optString("mediaUrl")
                        if (mediaUrl.isNotBlank()) {
                            SocialMediaPreview(
                                mediaUrl = mediaUrl,
                                mediaType = content.optString("type")
                            )
                        }
                    }
                    Text("Contenido: ${current.optJSONObject("content")?.toString() ?: ""}")
                    Text(
                        "Al confirmar, ORION enviará este contenido a la cuenta indicada. Esta aprobación solo sirve para esta publicación.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            runCatchingCancellable {
                                val approvalResult = viewModel.dispatchConnectorAction(
                                    ConnectorAction(
                                        connectorId = provider.connectorId,
                                        operation = "approve_publish",
                                        arguments = mapOf(
                                            "draft_id" to current.getString("draftId"),
                                            "content_hash" to current.getString("contentHash")
                                        ),
                                        risk = ConnectorRisk.REVERSIBLE_WRITE
                                    ),
                                    userRequestedExactAction = true,
                                    userConfirmed = true
                                )
                                val approval = approvalResult as? ConnectorResult.Success
                                    ?: throw IllegalStateException((approvalResult as? ConnectorResult.Failure)?.safeMessage ?: "No se pudo aprobar la vista previa.")
                                val publishResult = viewModel.dispatchConnectorAction(
                                    ConnectorAction(
                                        connectorId = provider.connectorId,
                                        operation = "publish",
                                        arguments = mapOf("approval_id" to approval.externalId.orEmpty()),
                                        risk = ConnectorRisk.EXTERNAL_SIDE_EFFECT
                                    ),
                                    userRequestedExactAction = true,
                                    userConfirmed = true
                                )
                                val published = publishResult as? ConnectorResult.Success
                                    ?: throw IllegalStateException((publishResult as? ConnectorResult.Failure)?.safeMessage ?: "La plataforma no pudo completar la publicación.")
                                JSONObject(published.externalId ?: "{}")
                            }.onSuccess { receipt ->
                                pendingReceiptId = receipt.optString("idempotencyKey").takeIf { it.isNotBlank() && receipt.optString("status") == "PENDING" }
                                status = when (receipt.optString("status")) {
                                    "PUBLISHED" -> "Publicado correctamente."
                                    "PENDING" -> "La plataforma está procesando la publicación."
                                    "UNKNOWN" -> "Resultado incierto. No vuelvas a enviarlo automáticamente; comprueba la cuenta."
                                    else -> "La plataforma no ha publicado el contenido."
                                }
                                preview = null
                            }.onFailure {
                                status = it.message ?: "No se pudo completar la publicación."
                            }
                            busy = false
                        }
                    }
                ) {
                    Text(if (busy) "Enviando…" else "Confirmar y publicar")
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { preview = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}



private suspend fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}

@Composable
private fun SocialMediaPreview(mediaUrl: String, mediaType: String) {
    if (!mediaType.equals("IMAGE", ignoreCase = true)) {
        val host = runCatching { Uri.parse(mediaUrl).host }.getOrNull().orEmpty()
        Text(
            text = "Vídeo preparado para revisión" +
                (if (host.isNotBlank()) " · origen: $host" else "") +
                ". ORION no descarga ni reproduce vídeos automáticamente en esta pantalla.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    var bitmap by remember(mediaUrl) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(mediaUrl) { mutableStateOf(false) }
    LaunchedEffect(mediaUrl) {
        val result = runCatchingCancellable {
            withContext(Dispatchers.IO) {
                val url = java.net.URL(mediaUrl)
                require(
                    url.protocol == "https" && url.host.isNotBlank() &&
                        url.userInfo == null && url.port in setOf(-1, 443) && url.ref == null
                ) { "La imagen debe usar un origen HTTPS válido." }
                val connection = (url.openConnection() as java.net.HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 8_000
                    readTimeout = 12_000
                    useCaches = false
                    setRequestProperty("Accept", "image/*")
                }
                try {
                    val responseCode = connection.responseCode
                    require(responseCode in 200..299) {
                        "El origen de la imagen no respondió correctamente."
                    }
                    val finalUrl = connection.url
                    require(
                        finalUrl.protocol == "https" &&
                            finalUrl.host.equals(url.host, ignoreCase = true) &&
                            finalUrl.port in setOf(-1, 443)
                    ) { "El origen de la imagen cambió durante la solicitud." }
                    val type = connection.contentType.orEmpty().substringBefore(';').trim()
                    require(type.startsWith("image/", ignoreCase = true)) {
                        "La URL no contiene una imagen."
                    }
                    require(
                        connection.contentLengthLong <= MAX_SOCIAL_PREVIEW_IMAGE_BYTES ||
                            connection.contentLengthLong < 0L
                    ) { "La imagen supera el límite de vista previa." }
                    val bytes = connection.inputStream.use { input ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8 * 1024)
                        var total = 0
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            total += count
                            require(total <= MAX_SOCIAL_PREVIEW_IMAGE_BYTES) {
                                "La imagen supera el límite de vista previa."
                            }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    val pixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()
                    require(bounds.outWidth > 0 && bounds.outHeight > 0 &&
                        pixels in 1..MAX_SOCIAL_PREVIEW_IMAGE_PIXELS) {
                        "La imagen tiene dimensiones no válidas o excesivas."
                    }
                    var sampleSize = 1
                    while (bounds.outWidth / sampleSize > 2_048 ||
                        bounds.outHeight / sampleSize > 2_048) {
                        sampleSize *= 2
                    }
                    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                        ?: throw IllegalStateException("No se pudo decodificar la imagen.")
                } finally {
                    connection.disconnect()
                }
            }
        }
        bitmap = result.getOrNull()
        failed = result.isFailure
    }
    when {
        bitmap != null -> Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = "Vista previa de la imagen",
            modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)
        )
        failed -> Text("No se pudo cargar la vista previa de la imagen.")
        else -> Text("Cargando vista previa de imagen…")
    }
}

private const val MAX_SOCIAL_PREVIEW_IMAGE_BYTES = 10 * 1024 * 1024
private const val MAX_SOCIAL_PREVIEW_IMAGE_PIXELS = 20_000_000L
