package com.orion.voicelab.brain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CriticalReasoningPromptComposerTest {
    @Test
    fun complexTechnicalAndStrategicRequestsReceiveEvidenceAndCounterexampleChecks() {
        val prompt = CriticalReasoningPromptComposer.compose(
            "Audita el código, compara alternativas, evalúa riesgos y diseña una estrategia de mejora."
        )
        assertTrue(prompt.contains("hechos observados"))
        assertTrue(prompt.contains("contraejemplo"))
        assertTrue(prompt.contains("pruebas de regresión"))
        assertTrue(prompt.contains("fuentes primarias"))
    }

    @Test
    fun vercelAuthorizationBoundaryIsIncludedInComplexExecutionGuidance() {
        val prompt = CriticalReasoningPromptComposer.compose("Planifica y ejecuta una auditoría de infraestructura.")
        assertTrue(prompt.contains("Cambio autorizado por Eduardo alamo García"))
        assertTrue(prompt.contains("consumo de recursos de Vercel está bloqueado"))
    }

    @Test
    fun simpleConversationDoesNotReceiveTheLongCriticalReviewBlock() {
        assertFalse(CriticalReasoningPromptComposer.shouldApply("Hola, ¿qué tal?"))
        assertTrue(CriticalReasoningPromptComposer.compose("Hola, ¿qué tal?").isBlank())
    }

    @Test
    fun longRequestsReceiveReviewEvenWithoutTriggerWords() {
        val longRequest = "Necesito " + "un resultado detallado ".repeat(15)
        assertTrue(CriticalReasoningPromptComposer.shouldApply(longRequest))
    }

    @Test
    fun naturalMultiConstraintDecisionRequestsReceiveCriticalReview() {
        val request = "Tengo dos opciones con distinto presupuesto y varias restricciones. " +
            "Necesito valorar ventajas, consecuencias y prioridades antes de elegir."
        assertTrue(CriticalReasoningPromptComposer.shouldApply(request))
        assertTrue(CriticalReasoningPromptComposer.compose(request).contains("comprueba cada una por separado"))
    }

    @Test
    fun criticalReviewGuidanceIsComposedAsItsOwnPromptChannel() {
        val prompt = CriticalReasoningPromptComposer.compose("Compara dos arquitecturas de software.")
        val composed = com.orion.voicelab.knowledge.BrainTurnContextComposer.compose(
            basePrompt = "base",
            knowledgePrompt = "knowledge",
            criticalReviewGuidance = prompt
        )
        assertTrue(composed.contains(prompt))
    }
}
