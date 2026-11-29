package com.orion.voicelab.llm

import org.junit.Assert.assertEquals
import org.junit.Test

class GenerationBudgetPolicyTest {
    @Test
    fun quickTasksUseSmallestBudget() {
        assertEquals(128, GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.QUICK, 4096))
    }

    @Test
    fun complexTasksReceiveLargerBoundedBudget() {
        val quick = GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.QUICK, 2048)
        val standard = GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.STANDARD, 2048)
        val reasoning = GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.CODE_OR_REASONING, 2048)
        val expert = GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 2048)
        assertEquals(true, quick < standard && standard < reasoning && reasoning < expert)
        assertEquals(682, expert)
    }

    @Test
    fun budgetScalesDownWithEffectiveContext() {
        assertEquals(170, GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 512))
        assertEquals(32, GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 64))
    }

    @Test
    fun availableRamConstrainsOutputBudgetByPressureTier() {
        val mib = 1024L * 1024L
        assertEquals(
            128,
            GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 4096, 200L * mib)
        )
        assertEquals(
            256,
            GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 4096, 400L * mib)
        )
        assertEquals(
            512,
            GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 4096, 800L * mib)
        )
        assertEquals(
            1024,
            GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 4096, 2_048L * mib)
        )
    }

    @Test
    fun missingMemoryMeasurementKeepsContextAndTaskBounds() {
        assertEquals(
            1024,
            GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 4096)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidContext() {
        GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.STANDARD, 0)
    }
}
