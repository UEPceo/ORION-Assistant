package com.orion.voicelab.llm

import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveReasoningPolicyTest {
    @Test
    fun quickTasksPreferDirectConciseAnswers() {
        val instruction = AdaptiveReasoningPolicy.instruction(InferenceTaskClass.QUICK)
        assertTrue(instruction.contains("directamente"))
        assertTrue(instruction.contains("una o dos frases"))
    }

    @Test
    fun codeAndExpertTasksRequestChecksWithoutPrivateReasoning() {
        val code = AdaptiveReasoningPolicy.instruction(InferenceTaskClass.CODE_OR_REASONING)
        val expert = AdaptiveReasoningPolicy.instruction(InferenceTaskClass.EXPERT_ANALYSIS)
        assertTrue(code.contains("casos límite"))
        assertTrue(code.contains("no expongas razonamiento interno"))
        assertTrue(expert.contains("no simules verificaciones"))
    }

    @Test
    fun researchAndPlanningHaveDifferentOutputContracts() {
        val research = AdaptiveReasoningPolicy.instruction(InferenceTaskClass.DEEP_RESEARCH)
        val planning = AdaptiveReasoningPolicy.instruction(InferenceTaskClass.LONG_MULTI_STEP)
        assertTrue(research.contains("fuentes fiables"))
        assertTrue(planning.contains("dependencias"))
        assertTrue(research != planning)
    }
}
