package com.orion.voicelab.llm

/**
 * Bounds local completion length by task complexity and the effective native context.
 * This is an output-token ceiling, not a promise that the model will use every token.
 */
object GenerationBudgetPolicy {
    fun maxOutputTokens(taskClass: InferenceTaskClass, contextWindowTokens: Int): Int {
        require(contextWindowTokens > 0) { "El contexto efectivo debe ser positivo." }
        val taskLimit = when (taskClass) {
            InferenceTaskClass.QUICK -> 96
            InferenceTaskClass.STANDARD -> 160
            InferenceTaskClass.CODE_OR_REASONING -> 224
            InferenceTaskClass.DEEP_RESEARCH,
            InferenceTaskClass.LONG_MULTI_STEP,
            InferenceTaskClass.EXPERT_ANALYSIS -> 256
        }
        // Reserve most of the context for the system prompt and conversation.
        val contextLimit = (contextWindowTokens / 4).coerceAtLeast(MIN_OUTPUT_TOKENS)
        return minOf(taskLimit, contextLimit).coerceAtLeast(MIN_OUTPUT_TOKENS)
    }

    private const val MIN_OUTPUT_TOKENS = 32
}
