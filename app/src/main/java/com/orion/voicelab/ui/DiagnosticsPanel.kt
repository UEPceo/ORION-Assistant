package com.orion.voicelab.ui

import com.orion.voicelab.R

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.orion.voicelab.data.DeviceMetrics
import com.orion.voicelab.data.ComponentModelState
import com.orion.voicelab.data.ModelInstallState
import com.orion.voicelab.data.VoiceLabUiState
import androidx.compose.ui.platform.LocalContext
import com.orion.voicelab.brain.ResponseFeedbackStore
import com.orion.voicelab.brain.TaskPerformanceStore
import java.util.Locale

@Composable
fun OrionDiagnosticsPanel(state: VoiceLabUiState) {
    val hw = state.audioHardwareStatus
    val tel = state.callTelemetry
    val snap = state.metricsSnapshot

    fun diskLabel(installed: Boolean, stateDesc: String): String =
        if (installed) "instalado" else stateDesc

    val llmDiskStatus = when (val s = state.llmModelState) {
        is ComponentModelState.Installed -> "instalado (${s.sizeMb} MB)"
        is ComponentModelState.Downloading -> "descargando ${s.progressPercent}%"
        is ComponentModelState.Extracting -> "extrayendo"
        is ComponentModelState.Error -> "error"
        ComponentModelState.NotInstalled -> "pendiente"
    }
    val ttsDiskStatus = when (val s = state.ttsModelState) {
        is ComponentModelState.Installed -> "instalado (${s.sizeMb} MB)"
        is ComponentModelState.Downloading -> "descargando ${s.progressPercent}%"
        is ComponentModelState.Extracting -> "extrayendo"
        is ComponentModelState.Error -> "error"
        ComponentModelState.NotInstalled -> "pendiente"
    }
    val asrDiskStatus = when (val s = state.modelState) {
        is ModelInstallState.Installed -> "instalado (${s.sizeMb} MB)"
        is ModelInstallState.Downloading -> "descargando ${s.progressPercent}%"
        is ModelInstallState.Extracting -> "extrayendo"
        is ModelInstallState.Error -> "error"
        ModelInstallState.NotInstalled -> diskLabel(false, "pendiente")
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diagnostics_panel"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.section_diagnostics),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            DiagnosticLine(
                label = "Descarga/disco",
                value = "ASR $asrDiskStatus · LLM $llmDiskStatus · TTS $ttsDiskStatus"
            )
            val cpu = com.orion.voicelab.llm.LlamaRuntimeDiagnostics.snapshot()
            DiagnosticLine(
                label = "Motor LLM",
                value = "${cpu.backend} · ABI ${cpu.abi} · ${cpu.configuredThreads}/${cpu.availableProcessors} hilos configurados · ${cpu.dispatchDescription}"
            )
            DiagnosticLine(
                label = "Carga en RAM",
                value = "ASR ${if (state.asrLoaded) "sí" else "no"} · " +
                    "LLM ${if (state.llmLoaded) "sí" else "no"} · " +
                    "TTS ${if (state.ttsLoaded) "sí" else "no"}"
            )
            DiagnosticLine(
                label = "Memoria",
                value = if (snap != null) {
                    val minAvail = if (state.minAvailMb == Long.MAX_VALUE) "n/d" else "${state.minAvailMb} MB"
                    "PSS ${snap.appPssMb} MB (pico ${state.peakPssMb} MB) · libre ${snap.availRamMb} MB (mín $minAvail)"
                } else {
                    "sin lectura"
                }
            )
            val resourceWarnings = snap?.let(DeviceMetrics::healthWarnings).orEmpty()
            DiagnosticLine(
                label = "Alertas de recursos",
                value = if (resourceWarnings.isEmpty()) "sin alertas" else resourceWarnings.joinToString(" · "),
                isError = resourceWarnings.isNotEmpty()
            )
            SelfImprovementMetricsCard()
            DiagnosticLine(
                label = "Latencias turno",
                value = if (tel.llmTurnsCount > 0) {
                    String.format(
                        Locale.getDefault(),
                        "ASR %d ms · 1er token LLM %d ms · %.1f tok/s global / %.1f decode · 1er audio %d ms · respuesta %d ms",
                        tel.lastAsrMs,
                        tel.lastLlmFirstTokenMs,
                        tel.lastLlmTokensPerSec,
                        tel.lastLlmDecodeTokensPerSec,
                        tel.lastEndToSpeechMs,
                        tel.lastResponseDurationMs
                    )
                } else {
                    "sin turnos en llamada todavía"
                }
            )
            DiagnosticLine(
                label = "Micrófono y DSP",
                value = "${if (hw.isCapturing) "activo" else "inactivo"}" +
                    "${if (hw.isMuted) " (silenciado)" else ""} · ${hw.audioSourceName} ${hw.sampleRateHz} Hz · " +
                    "AEC ${hw.aecActive}/${hw.aecAvailable} · NS ${hw.nsActive}/${hw.nsAvailable}"
            )
            DiagnosticLine(
                label = "Salida de audio",
                value = "${if (hw.isPlaying) "reproduciendo" else "en espera"} · ruta ${hw.audioOutputRoute}"
            )
            DiagnosticLine(
                label = "Últimos errores",
                value = if (state.recentErrors.isEmpty()) {
                    "ninguno registrado"
                } else {
                    state.recentErrors.take(3).joinToString(" | ")
                },
                isError = state.recentErrors.isNotEmpty()
            )
        }
    }
}

@Composable
private fun DiagnosticLine(
    label: String,
    value: String,
    isError: Boolean = false
) {
    Text(
        text = "$label: $value",
        style = MaterialTheme.typography.bodySmall,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
    )
}

@Composable
private fun SelfImprovementMetricsCard() {
    val context = LocalContext.current
    var refreshVersion by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    val feedback = remember(context, refreshVersion) { ResponseFeedbackStore.snapshot(context) }
    val performance = remember(context, refreshVersion) { TaskPerformanceStore.evaluate(context) }

    Card(
        modifier = Modifier.fillMaxWidth().testTag("self_improvement_metrics"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Automejora supervisada", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            DiagnosticLine("Turnos observados", performance.totalSamples.toString())
            DiagnosticLine(
                "Feedback explícito",
                if (feedback.sampleCount == 0) "sin valoraciones" else "${feedback.sampleCount} · ${(feedback.helpfulRate * 100).toInt()}% útil"
            )
            if (performance.byDomain.isNotEmpty()) {
                Text("Resultados por dominio", style = MaterialTheme.typography.labelMedium)
                performance.byDomain.entries.sortedBy { it.key.name }.forEach { (domain, metric) ->
                    val quality = metric.helpfulRate?.let { "${(it * 100).toInt()}% útil" } ?: "${(metric.completionRate * 100).toInt()}% completado"
                    val latency = if (metric.averageLatencyMs > 0) " · ${metric.averageLatencyMs} ms" else ""
                    DiagnosticLine(domain.name, "${metric.sampleCount} muestras · ${metric.ratedCount} valoradas · $quality$latency")
                }
            }
            if (feedback.reasonCounts.isNotEmpty()) {
                Text("Motivos de feedback negativo", style = MaterialTheme.typography.labelMedium)
                feedback.reasonCounts.entries.sortedByDescending { it.value }.forEach { (reason, count) ->
                    DiagnosticLine(reason.label, count.toString())
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { refreshVersion++ }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Actualizar")
                }
                TextButton(onClick = { confirmClear = true }) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Borrar datos")
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Borrar datos de automejora") },
            text = { Text("Se eliminarán las valoraciones y las métricas locales de turnos. No se borrarán conversaciones ni recuerdos.") },
            confirmButton = {
                TextButton(onClick = {
                    ResponseFeedbackStore.clear(context)
                    TaskPerformanceStore.clear(context)
                    refreshVersion++
                    confirmClear = false
                }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } }
        )
    }
}
