package com.orion.voicelab.llm

import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import com.orion.voicelab.data.ChatMessage
import com.orion.voicelab.data.ChatRole

/**
 * Explicit short-run harness for comparing LocalLanguageModel implementations.
 * Run while ORION is idle: no ASR/TTS playback or concurrent model inference.
 * Does not unload the model or alter production backend selection.
 */
class InferenceBenchmarkRunner(
    context: Context,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private val appContext = context.applicationContext
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager

    suspend fun run(
        model: LocalLanguageModel,
        backendName: String,
        comparisonKey: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        warmupRuns: Int = 1,
        measuredRuns: Int = 5
    ): InferenceBenchmarkReport {
        require(backendName.isNotBlank())
        require(comparisonKey.isNotBlank()) {
            "comparisonKey debe identificar la misma familia, cuantización y configuración del modelo."
        }
        require(history.isNotEmpty() && history.last().role == ChatRole.USER) {
            "El historial debe terminar en un mensaje del usuario."
        }
        require(warmupRuns in 0..5)
        require(measuredRuns in 3..30)
        check(model.isModelInstalled()) { "El modelo no está instalado." }
        check(!model.isGenerating) { "No se puede iniciar el benchmark mientras ORION está generando." }

        val loadStarted = clockMs()
        if (!model.isLoaded()) model.load()
        val loadMs = (clockMs() - loadStarted).coerceAtLeast(0L)

        repeat(warmupRuns) {
            val result = model.generateReply(systemPrompt, history) {}
            check(!result.cancelled) { "El calentamiento fue cancelado." }
        }

        val samples = ArrayList<InferenceBenchmarkSample>(measuredRuns)
        repeat(measuredRuns) {
            check(!model.isGenerating) { "Hay otra generación activa; se cancela el benchmark." }
            val pssBefore = processPssKb()
            val thermalBefore = thermalStatus()
            val started = clockMs()
            val result = model.generateReply(systemPrompt, history) {}
            val wallMs = (clockMs() - started).coerceAtLeast(0L)
            val pssAfter = processPssKb()
            val thermalAfter = thermalStatus()
            check(!result.cancelled) { "Una medición fue cancelada; informe incompleto." }
            val effectiveTotalMs = maxOf(result.totalMs, wallMs)
            val measuredTokensPerSecond = if (effectiveTotalMs > 0L && result.tokensGenerated > 0) {
                result.tokensGenerated * 1000.0 / effectiveTotalMs
            } else 0.0
            val decodeMs = (effectiveTotalMs - result.firstTokenMs).coerceAtLeast(0L)
            val measuredDecodeTokensPerSecond =
                if (decodeMs > 0L && result.tokensGenerated > 1) {
                    (result.tokensGenerated - 1) * 1000.0 / decodeMs
                } else 0.0
            samples += InferenceBenchmarkSample(
                backendName = backendName,
                comparisonKey = comparisonKey,
                contextTokens = model.contextWindowTokens,
                firstTokenMs = result.firstTokenMs,
                totalMs = effectiveTotalMs,
                tokensGenerated = result.tokensGenerated,
                tokensPerSecond = measuredTokensPerSecond,
                decodeTokensPerSecond = measuredDecodeTokensPerSecond,
                pssBeforeKb = pssBefore,
                pssAfterKb = pssAfter,
                thermalStatusBefore = thermalBefore,
                thermalStatusAfter = thermalAfter
            )
        }

        return InferenceBenchmarkReport(
            backendName = backendName,
            comparisonKey = comparisonKey,
            modelDisplayName = model.modelDisplayName,
            profileId = model.profileId,
            modelSizeMb = model.modelSizeMb(),
            contextTokens = model.contextWindowTokens,
            device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidSdk = Build.VERSION.SDK_INT,
            loadMs = loadMs,
            warmupRuns = warmupRuns,
            samples = samples
        )
    }

    private fun processPssKb(): Long {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss.toLong()
    }

    private fun thermalStatus(): Int? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { powerManager?.currentThermalStatus }.getOrNull()
        } else null
}
