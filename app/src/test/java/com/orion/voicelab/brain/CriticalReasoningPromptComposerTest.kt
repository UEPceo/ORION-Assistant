package com.orion.voicelab.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CriticalReasoningPromptComposerTest {
    @Test fun complexTechnicalAndStrategicRequestsReceiveEvidenceAndCounterexampleChecks() {
        val prompt = CriticalReasoningPromptComposer.compose("Audita el código, compara alternativas, evalúa riesgos y diseña una estrategia de mejora.")
        assertTrue(prompt.contains("hechos observados"))
        assertTrue(prompt.contains("contraejemplo"))
        assertTrue(prompt.contains("pruebas de regresión"))
        assertTrue(prompt.contains("fuentes primarias"))
    }

    @Test fun vercelAuthorizationBoundaryIsIncludedInComplexExecutionGuidance() {
        val prompt = CriticalReasoningPromptComposer.compose("Planifica y ejecuta una auditoría de infraestructura.")
        assertTrue(prompt.contains("Cambio autorizado por Eduardo alamo García"))
        assertTrue(prompt.contains("consumo de recursos de Vercel está bloqueado"))
    }

    @Test fun simpleConversationDoesNotReceiveTheLongCriticalReviewBlock() {
        assertFalse(CriticalReasoningPromptComposer.shouldApply("Hola, ¿qué tal?"))
        assertTrue(CriticalReasoningPromptComposer.compose("Hola, ¿qué tal?").isBlank())
        assertEquals(CriticalReasoningPromptComposer.Effort.STANDARD, CriticalReasoningPromptComposer.effort("Hola"))
    }

    @Test fun longRequestsReceiveReviewEvenWithoutTriggerWords() {
        val longRequest = "Necesito " + "un resultado detallado ".repeat(15)
        assertTrue(CriticalReasoningPromptComposer.shouldApply(longRequest))
    }

    @Test fun naturalMultiConstraintDecisionRequestsReceiveCriticalReview() {
        val request = "Tengo dos opciones con distinto presupuesto y varias restricciones. Necesito valorar ventajas, consecuencias y prioridades antes de elegir."
        assertTrue(CriticalReasoningPromptComposer.shouldApply(request))
        assertTrue(CriticalReasoningPromptComposer.compose(request).contains("comprueba cada una por separado"))
    }

    @Test fun naturalCausalAndExplanatoryQuestionsTriggerAnalysisWithoutKeywordCommands() {
        assertEquals(CriticalReasoningPromptComposer.Effort.ANALYTICAL, CriticalReasoningPromptComposer.effort("¿Por qué ocurre este error y cómo funciona?"))
        assertTrue(CriticalReasoningPromptComposer.compose("Explícame la diferencia entre estas dos opciones.").contains("explicación alternativa"))
    }

    @Test fun deepEffortAddsCausalDecompositionAndAdversarialChecks() {
        val request = "Haz un análisis profundo, paso a paso, de principio a fin. ¿Qué pasaría si falla?"
        val prompt = CriticalReasoningPromptComposer.compose(request)
        assertEquals(CriticalReasoningPromptComposer.Effort.DEEP, CriticalReasoningPromptComposer.effort(request))
        assertTrue(prompt.contains("modelo causal explícito"))
        assertTrue(prompt.contains("comprobación adversarial"))
    }

    @Test fun criticalReviewGuidanceIsComposedAsItsOwnPromptChannel() {
        val prompt = CriticalReasoningPromptComposer.compose("Compara dos arquitecturas de software.")
        val composed = com.orion.voicelab.knowledge.BrainTurnContextComposer.compose(basePrompt = "base", knowledgePrompt = "knowledge", criticalReviewGuidance = prompt)
        assertTrue(composed.contains(prompt))
    }
}
