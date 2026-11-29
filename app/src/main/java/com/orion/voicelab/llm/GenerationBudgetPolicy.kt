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
            when {
                available < LOW_MEMORY_BYTES -> 128
                available < MODERATE_MEMORY_BYTES -> 256
                available < COMFORTABLE_MEMORY_BYTES -> 512
                else -> Int.MAX_VALUE
            }
        } ?: Int.MAX_VALUE
        return minOf(taskLimit, contextLimit, memoryLimit).coerceAtLeast(MIN_OUTPUT_TOKENS)
    }

    private const val MIN_OUTPUT_TOKENS = 32
    private const val MIB = 1024L * 1024L
    private const val LOW_MEMORY_BYTES = 256L * MIB
    private const val MODERATE_MEMORY_BYTES = 512L * MIB
    private const val COMFORTABLE_MEMORY_BYTES = 1024L * MIB
}
