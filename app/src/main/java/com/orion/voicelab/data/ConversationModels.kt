package com.orion.voicelab.data

enum class ConversationState {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING,
    INTERRUPTED,
    ERROR
}

enum class ChatRole {
    SYSTEM,
    USER,
    ASSISTANT
}

data class ChatMessage(
    val role: ChatRole,
    val content: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class TurnLatencyMetrics(
    val asrMs: Long,
    val llmFirstTokenMs: Long,
    val llmTotalMs: Long,
    val llmTokensGenerated: Int = 0,
    val llmTokensPerSec: Double = 0.0,
    val llmDecodeTokensPerSec: Double = 0.0,
    val ttsSynthMs: Long,
    val synthesizedAudioMs: Long = 0L,
    val endToSpeechStartMs: Long,
    val responseDurationMs: Long = 0L
)

data class ConversationTurn(
    val id: Long,
    val role: ChatRole,
    val text: String,
    val audioMs: Long = 0L,
    val decodeMs: Long = 0L,
    val latency: TurnLatencyMetrics? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

data class VoiceProfile(
    val id: String,
    val displayName: String,
    val speakerId: Int,
    val description: String,
    val modelDirectoryName: String = "",
    val modelFileName: String = "",
    val downloadUrl: String? = null,
    val isInstalled: Boolean = true,
    val speed: Float = 1.0f
)

enum class LocalModelKind {
    ASR,
    LLM,
    TTS
}

sealed interface ComponentModelState {
    data object NotInstalled : ComponentModelState
    data class Downloading(
        val progressPercent: Int,
        val downloadedMb: Long,
        val totalMb: Long
    ) : ComponentModelState
    data object Extracting : ComponentModelState
    data class Installed(val sizeMb: Long) : ComponentModelState
    data class Error(val message: String) : ComponentModelState
}

data class AudioHardwareStatus(
    val isCapturing: Boolean = false,
    val isMuted: Boolean = false,
    val audioSourceName: String = "inactivo",
    val sampleRateHz: Int = 16_000,
    val aecAvailable: Boolean = false,
    val aecActive: Boolean = false,
    val nsAvailable: Boolean = false,
    val nsActive: Boolean = false,
    val isPlaying: Boolean = false,
    val audioOutputRoute: String = "Altavoz"
)

data class CallTelemetry(
    val asrLoadMs: Long = -1L,
    val llmLoadMs: Long = -1L,
    val ttsLoadMs: Long = -1L,
    val lastAsrMs: Long = -1L,
    val lastLlmFirstTokenMs: Long = -1L,
    val lastLlmTotalMs: Long = -1L,
    val lastLlmTokensPerSec: Double = 0.0,
    val lastLlmDecodeTokensPerSec: Double = 0.0,
    val avgLlmMs: Long = 0L,
    val lastTtsSynthMs: Long = -1L,
    val lastSynthesizedAudioMs: Long = -1L,
    val lastEndToSpeechMs: Long = -1L,
    val lastResponseDurationMs: Long = -1L,
    val llmTurnsCount: Int = 0,
    val totalLlmMs: Long = 0L
) {
    fun withTurn(latency: TurnLatencyMetrics): CallTelemetry {
        val newCount = llmTurnsCount + 1
        val newTotal = totalLlmMs + latency.llmTotalMs
        return copy(
            lastAsrMs = latency.asrMs,
            lastLlmFirstTokenMs = latency.llmFirstTokenMs,
            lastLlmTotalMs = latency.llmTotalMs,
            lastLlmTokensPerSec = latency.llmTokensPerSec,
            lastLlmDecodeTokensPerSec = latency.llmDecodeTokensPerSec,
            avgLlmMs = newTotal / newCount,
            lastTtsSynthMs = latency.ttsSynthMs,
            lastSynthesizedAudioMs = latency.synthesizedAudioMs,
            lastEndToSpeechMs = latency.endToSpeechStartMs,
            lastResponseDurationMs = latency.responseDurationMs,
            llmTurnsCount = newCount,
            totalLlmMs = newTotal
        )
    }
}

/** Heuristic label for an episode's apparent function; it is not a truth assessment. */
enum class EpisodicType { FACT, PREFERENCE, DECISION, PROPOSAL, TASK, COMPLETED_ACTION, GENERAL }

/**
 * A verbatim historical message with a durable conversation reference.
 * It is evidence of what was said, not proof that the described event occurred.
 */
data class EpisodeEvidence(
    val conversationId: Long,
    val conversationTitle: String,
    val role: ChatRole,
    val text: String,
    val timestampMs: Long,
    val matchedTerms: Set<String> = emptySet(),
    val queryCoverage: Double = 0.0,
    val episodeId: String = "",
    val episodeType: EpisodicType = EpisodicType.GENERAL,
    val episodeMessageCount: Int = 1,
    val semanticCoverage: Double = 0.0
)

/** Voice interruption is safe only while assistant audio is actively playing. */
fun ConversationState.allowsVoiceBargeIn(playbackActive: Boolean): Boolean =
    this == ConversationState.SPEAKING && playbackActive


/**
 * Fast energy gate for natural voice interruption while assistant audio is audible.
 * Silero still performs speech segmentation for ASR after the interruption.
 */
internal class VoiceBargeInGate(
    private val minimumRms: Float = 0.025f,
    private val requiredFrames: Int = 6
) {
    private var consecutiveFrames = 0

    init {
        require(minimumRms > 0f)
        require(requiredFrames > 0)
    }

    fun observe(rmsNormalized: Float, eligible: Boolean, muted: Boolean): Boolean {
        if (!eligible || muted || !rmsNormalized.isFinite() || rmsNormalized < minimumRms) {
            consecutiveFrames = 0
            return false
        }
        consecutiveFrames++
        if (consecutiveFrames < requiredFrames) return false
        consecutiveFrames = 0
        return true
    }

    fun reset() {
        consecutiveFrames = 0
    }
}
