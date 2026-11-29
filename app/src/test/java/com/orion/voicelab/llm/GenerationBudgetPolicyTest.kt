package com.orion.voicelab.llm

import org.junit.Assert.assertEquals
import org.junit.Test

class GenerationBudgetPolicyTest {
    @Test
    fun quickTasksUseSmallestBudget() {
        assertEquals(96, GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.QUICK, 2048))
    }

    @Test
    fun complexTasksReceiveLargerBoundedBudget() {
        val quick = GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.QUICK, 2048)
        val standard = GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.STANDARD, 2048)
        val reasoning = GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.CODE_OR_REASONING, 2048)
        val expert = GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 2048)
        assertEquals(true, quick < standard && standard < reasoning && reasoning < expert)
        assertEquals(256, expert)
    }

    @Test
    fun budgetScalesDownWithEffectiveContext() {
        assertEquals(128, GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 512))
        assertEquals(32, GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.EXPERT_ANALYSIS, 64))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidContext() {
        GenerationBudgetPolicy.maxOutputTokens(InferenceTaskClass.STANDARD, 0)
    }
}
