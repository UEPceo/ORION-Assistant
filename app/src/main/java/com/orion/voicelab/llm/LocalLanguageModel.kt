package com.orion.voicelab.llm

import com.orion.voicelab.data.ChatMessage

data class LlmGenerationResult(
    val text: String,
    val firstTokenMs: Long,
    val totalMs: Long,
    val tokensGenerated: Int,
    val cancelled: Boolean
) {
    val tokensPerSecond: Double
        get() = if (totalMs > 0L && tokensGenerated > 0) {
            tokensGenerated * 1000.0 / totalMs.toDouble()
        } else {
            0.0
        }

    /** Decode throughput excludes first-token latency; only post-first tokens are counted. */
    val decodeTokensPerSecond: Double
        get() {
            val decodeMs = (totalMs - firstTokenMs).coerceAtLeast(0L)
            val decodedAfterFirst = (tokensGenerated - 1).coerceAtLeast(0)
            return if (decodeMs > 0L && decodedAfterFirst > 0) {
                decodedAfterFirst * 1000.0 / decodeMs.toDouble()
            } else {
                0.0
            }
        }
}

interface LocalLanguageModel {
    val profileId: String get() = "lite"
    /** Effective native context after RAM-based downscaling. */
    val contextWindowTokens: Int get() = 2048
    val modelDisplayName: String
    val modelLicense: String
    /** True while local or delegated inference is actively consuming the model. */
    val isGenerating: Boolean get() = false
    /** Bounded watchdog budget; hybrid models may grant the configured remote tier more time. */
    fun generationTimeoutMs(userText: String): Long = 60_000L

    fun isModelInstalled(): Boolean
    fun isLoaded(): Boolean
    fun modelSizeMb(): Long

    suspend fun load(): Long

    suspend fun generateReply(
        systemPrompt: String,
        history: List<ChatMessage>,
        onToken: (String) -> Unit
    ): LlmGenerationResult

    fun cancelGeneration()

    fun unload()
}
