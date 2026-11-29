package com.orion.voicelab.llm

/**
 * Bounds local completion length by task complexity and the effective native context.
 * This is an output-token ceiling, not a promise that the model will use every token.
 */
object GenerationBudgetPolicy {
    fun maxOutputTokens(
        taskClass: InferenceTaskClass,
        contextWindowTokens: Int,
        availableRamBytes: Long? = null
    ): Int {
        require(contextWindowTokens > 0) { "El contexto efectivo debe ser positivo." }
        val taskLimit = when (taskClass) {
            InferenceTaskClass.QUICK -> 128
            InferenceTaskClass.STANDARD -> 256
            InferenceTaskClass.CODE_OR_REASONING -> 512
            InferenceTaskClass.DEEP_RESEARCH,
            InferenceTaskClass.LONG_MULTI_STEP,
            InferenceTaskClass.EXPERT_ANALYSIS -> 1024
        }
        // Reserve most of the context for the system prompt and conversation.
        val contextLimit = (contextWindowTokens / 3).coerceAtLeast(MIN_OUTPUT_TOKENS)
        val memoryLimit = availableRamBytes?.let { available ->
            val usable = (available - MEMORY_RESERVE_BYTES).coerceAtLeast(0L)
            (usable / ESTIMATED_BYTES_PER_OUTPUT_TOKEN)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                .coerceAtLeast(MIN_OUTPUT_TOKENS)
        } ?: Int.MAX_VALUE
        return minOf(taskLimit, contextLimit, memoryLimit).coerceAtLeast(MIN_OUTPUT_TOKENS)
    }

    private const val MIN_OUTPUT_TOKENS = 32
    private const val MEMORY_RESERVE_BYTES = 1_342_177_280L // 1.25 GiB for Android, audio and native runtime
    private const val ESTIMATED_BYTES_PER_OUTPUT_TOKEN = 49_152L // 48 KiB conservative KV/cache allowance
}
