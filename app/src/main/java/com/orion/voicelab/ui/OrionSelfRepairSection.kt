package com.orion.voicelab.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import androidx.compose.runtime.DisposableEffect
import android.os.StatFs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.orion.voicelab.OrionCrashDiagnostics
import com.orion.voicelab.data.VoiceLabUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Conservative self-repair entry point.
 * Only app-private cache cleanup is automatic, after an explicit user tap and when storage is low.
 * User data, databases, models, partial downloads, credentials, permissions and app code are never changed.
 * Remote instructions and executable patches are deliberately not accepted.
 */
object OrionSelfRepairManager {
    private const val LOW_STORAGE_THRESHOLD_BYTES = 300L * 1024L * 1024L

    data class Result(
        val freeStorageBeforeMb: Long,
        val freeStorageAfterMb: Long,
        val cacheBytesRemoved: Long,
        val message: String,
        val findings: List<String>
    )

    internal fun shouldCleanCache(availableBytes: Long?): Boolean =
        availableBytes != null && availableBytes < LOW_STORAGE_THRESHOLD_BYTES

    fun hasValidatedInternet(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun runSafeRepairs(context: Context, state: VoiceLabUiState): Result {
        require(hasValidatedInternet(context)) { "Se necesita una conexión a Internet validada." }
        val app = context.applicationContext
        val before = availableBytes(app.filesDir)
        val findings = mutableListOf<String>()
        var removed = 0L

        if (before == null) {
            findings += "No se pudo verificar el espacio disponible. Por seguridad, no se limpia la caché."
        } else if (shouldCleanCache(before)) {
            findings += "Almacenamiento bajo: ${before / MB} MB libres."
            removed = clearPrivateCache(app.cacheDir)
            findings += if (removed > 0L) {
                "Caché temporal eliminada: ${removed / MB} MB."
            } else {
                "La caché no contenía archivos eliminables."
            }
        } else {
            findings += "Almacenamiento suficiente: ${before / MB} MB libres; no se necesita limpieza."
        }

        val log = OrionCrashDiagnostics.readRecentDiagnostics(app, maxChars = 24_000)
        val report = OrionSelfDiagnosticRegistry.composeReport(
            state = state,
            diagnosticLog = log,
            maxChars = 2_400,
            context = app
        )
        if (report.contains("NO_INSTALADO_O_INCOMPLETO")) {
            findings += "Hay modelos ausentes o incompletos. No se reemplazan automáticamente: requieren descarga validada y confirmación específica."
        }
        if (report.contains("NO_CONCEDIDO")) {
            findings += "Hay permisos no concedidos. ORION no puede conceder permisos por sí mismo."
        }
        if (findings.size == 1) {
            findings += "No se ha identificado otra reparación automática segura."
        }

        val after = availableBytes(app.filesDir)
        return Result(
            freeStorageBeforeMb = before?.div(MB) ?: -1L,
            freeStorageAfterMb = after?.div(MB) ?: -1L,
            cacheBytesRemoved = removed,
            message = if (removed > 0L) {
                "Reparación segura completada. Se ha liberado espacio sin modificar datos personales ni modelos."
            } else {
                "Diagnóstico completado. No se ha aplicado ningún cambio porque no había una reparación automática segura."
            },
            findings = findings
        )
    }

    private fun availableBytes(path: File): Long? = runCatching {
        StatFs(path.absolutePath).availableBytes
    }.getOrNull()

    private fun directoryBytes(directory: File): Long =
        directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun clearPrivateCache(cacheDir: File): Long {
        val root = cacheDir.canonicalFile
        var removed = 0L
        cacheDir.listFiles().orEmpty().forEach { child ->
            val canonical = runCatching { child.canonicalFile }.getOrNull() ?: return@forEach
            if (!canonical.path.startsWith(root.path + File.separator)) return@forEach
            val bytes = runCatching { directoryBytes(child) }.getOrDefault(0L)
            if (runCatching { child.deleteRecursively() }.getOrDefault(false)) {
                removed += bytes
            }
        }
        return removed
    }

    private const val MB = 1024L * 1024L
}

@Composable
fun OrionSelfRepairSection(state: VoiceLabUiState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<OrionSelfRepairManager.Result?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var internetAvailable by remember(context) {
        mutableStateOf(OrionSelfRepairManager.hasValidatedInternet(context))
    }
    DisposableEffect(context) {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                internetAvailable = OrionSelfRepairManager.hasValidatedInternet(context)
            }
            override fun onLost(network: Network) {
                internetAvailable = OrionSelfRepairManager.hasValidatedInternet(context)
            }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                internetAvailable = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
        }
        runCatching { manager?.registerDefaultNetworkCallback(callback) }
        onDispose {
            runCatching { manager?.unregisterNetworkCallback(callback) }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Autorreparación segura", style = MaterialTheme.typography.titleMedium)
            Text(
                "Diagnostica ORION y aplica únicamente reparaciones locales permitidas. Se necesita Internet validada para iniciar el proceso.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                if (internetAvailable) "Conexión a Internet validada." else "Sin conexión validada. Conéctate a Internet para ejecutar el diagnóstico.",
                style = MaterialTheme.typography.bodySmall,
                color = if (internetAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            Text(
                "Seguridad: no borra conversaciones, memoria, bases de datos ni modelos; no cambia permisos ni instala código remoto. La limpieza se limita a la caché temporal privada y solo se realiza si quedan menos de 300 MB libres. Esta primera versión no descarga parches ni ejecuta órdenes remotas; el catálogo online firmado queda desactivado hasta disponer de una clave pública y un endpoint verificados.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = {
                    running = true
                    error = null
                    result = null
                    scope.launch {
                        try {
                            result = withContext(Dispatchers.IO) {
                                OrionSelfRepairManager.runSafeRepairs(context, state)
                            }
                        } catch (failure: Exception) {
                            error = failure.message ?: "No se pudo completar el diagnóstico."
                        } finally {
                            running = false
                        }
                    }
                },
                enabled = internetAvailable && !running,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (running) "Diagnosticando y reparando…" else "Diagnosticar y reparar")
            }
            if (running) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            result?.let { report ->
                Text(report.message, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Almacenamiento: ${report.freeStorageBeforeMb.takeIf { it >= 0 }?.let { "$it MB" } ?: "N/D"} antes · ${report.freeStorageAfterMb.takeIf { it >= 0 }?.let { "$it MB" } ?: "N/D"} después · caché liberada ${report.cacheBytesRemoved / (1024L * 1024L)} MB",
                    style = MaterialTheme.typography.labelMedium
                )
                report.findings.forEach { finding ->
                    Text("• $finding", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
