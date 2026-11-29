package com.orion.voicelab.llm

import org.junit.Assert.assertEquals
import org.junit.Test

class LlmGenerationMetricsTest {
    @Test
    fun separatesEndToEndRateFromDecodeRate() {
        val result = LlmGenerationResult(
            text = "sample",
            firstTokenMs = 500,
            totalMs = 2_000,
            tokensGenerated = 21,
            cancelled = false
        )

        assertEquals(10.5, result.tokensPerSecond, 0.0001)
        assertEquals(13.3333, result.decodeTokensPerSecond, 0.001)
    }

    @Test
    fun decodeRateIsZeroWhenNoTokensFollowFirstToken() {
        val result = LlmGenerationResult(
            text = "single",
            firstTokenMs = 250,
            totalMs = 700,
            tokensGenerated = 1,
            cancelled = false
        )

        assertEquals(0.0, result.decodeTokensPerSecond, 0.0)
    }

    @Test
    fun decodeRateIsZeroForInvalidOrMissingTiming() {
        val invalidTiming = LlmGenerationResult(
            text = "",
            firstTokenMs = 1_000,
            totalMs = 500,
            tokensGenerated = 5,
            cancelled = false
        )
        val noTokens = LlmGenerationResult(
            text = "",
            firstTokenMs = 0,
            totalMs = 0,
            tokensGenerated = 0,
            cancelled = false
        )

        assertEquals(0.0, invalidTiming.decodeTokensPerSecond, 0.0)
        assertEquals(0.0, noTokens.tokensPerSecond, 0.0)
        assertEquals(0.0, noTokens.decodeTokensPerSecond, 0.0)
    }
}
