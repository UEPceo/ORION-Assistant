package com.orion.voicelab.brain

import org.junit.Assert.*
import org.junit.Test

class SelfImprovementEngineTest {
    private fun samples(domain: SelfImprovementTaskDomain = SelfImprovementTaskDomain.REASONING, count: Int = 6,
        helpful: Boolean = true, latencyMs: Long = 1_000L, start: Long = 1L) =
        (0 until count).map { index ->
            TaskPerformanceObservation("$start-$index", domain, true, helpful, latencyMs, start + index)
        }

    @Test fun evaluatesPerformanceByTaskDomainWithoutStoringContent() {
        val result = SelfImprovementEngine.evaluate(samples() + samples(SelfImprovementTaskDomain.VOICE, helpful = false, start = 100L), 1_000L)
        assertEquals(12, result.totalSamples)
        assertEquals(1.0, result.byDomain.getValue(SelfImprovementTaskDomain.REASONING).qualityScore, 0.001)
        assertEquals(0.0, result.byDomain.getValue(SelfImprovementTaskDomain.VOICE).qualityScore, 0.001)
    }

    @Test fun ignoresFutureAndDuplicateObservations() {
        val rows = samples(count = 5) + samples(count = 5) +
            listOf(TaskPerformanceObservation("future", SelfImprovementTaskDomain.OTHER, true, true, 10, 5_000))
        assertEquals(5, SelfImprovementEngine.evaluate(rows, 100L).totalSamples)
    }

    @Test fun detectsQualityAndLatencyDegradationOnlyWithEnoughSamples() {
        val baseline = SelfImprovementEngine.evaluate(samples(count = 6, latencyMs = 1_000), 100)
        val recent = SelfImprovementEngine.evaluate(samples(count = 6, helpful = false, latencyMs = 1_600, start = 100), 200)
        val signal = SelfImprovementEngine.detectDegradation(baseline, recent).single()
        assertEquals(DegradationSeverity.REGRESSION, signal.severity)
        assertEquals(2, signal.reasons.size)
        val insufficient = SelfImprovementEngine.evaluate(samples(count = 4, helpful = false, latencyMs = 1_600, start = 200), 300)
        assertTrue(SelfImprovementEngine.detectDegradation(baseline, insufficient).isEmpty())
    }

    @Test fun candidateWithRegressionIsNotAcceptedForReview() {
        val baseline = SelfImprovementEngine.evaluate(samples(count = 6), 100)
        val candidate = SelfImprovementEngine.evaluate(samples(count = 6, helpful = false, start = 100), 200)
        val gate = SelfImprovementEngine.compareBeforeAfter(baseline, candidate)
        assertFalse(gate.acceptedForReview)
        assertFalse(gate.regressions.isEmpty())
    }

    @Test fun candidateWithoutRegressionCanEnterHumanReviewButIsNotApplied() {
        val baseline = SelfImprovementEngine.evaluate(samples(count = 6), 100)
        val candidate = SelfImprovementEngine.evaluate(samples(count = 6, start = 100), 200)
        val gate = SelfImprovementEngine.compareBeforeAfter(baseline, candidate)
        assertTrue(gate.acceptedForReview)
        assertTrue(gate.note.contains("revisión humana"))
    }
    @Test fun candidateMissingBaselineDomainIsRejected() {
        val baselineRows = samples(count = 6) + samples(SelfImprovementTaskDomain.VOICE, count = 6, start = 100L)
        val candidateRows = samples(count = 6, start = 200L)
        val baseline = SelfImprovementEngine.evaluate(baselineRows, 300L)
        val candidate = SelfImprovementEngine.evaluate(candidateRows, 400L)
        val gate = SelfImprovementEngine.compareBeforeAfter(baseline, candidate)
        assertFalse(gate.acceptedForReview)
        assertTrue(gate.regressions.any { it.contains("VOICE") })
    }

@Test fun classifiesRequestDomainsDeterministically() {
        assertEquals(SelfImprovementTaskDomain.CODING, SelfImprovementTaskClassifier.classify("Revisa este bug de Kotlin"))
        assertEquals(SelfImprovementTaskDomain.KNOWLEDGE, SelfImprovementTaskClassifier.classify("Investiga la normativa actual"))
        assertEquals(SelfImprovementTaskDomain.REASONING, SelfImprovementTaskClassifier.classify("Compara las opciones y analiza riesgos"))
        assertEquals(SelfImprovementTaskDomain.PLANNING, SelfImprovementTaskClassifier.classify("Organiza un plan de tareas"))
        assertEquals(SelfImprovementTaskDomain.VOICE, SelfImprovementTaskClassifier.classify("Prueba el audio y transcribe"))
        assertEquals(SelfImprovementTaskDomain.OTHER, SelfImprovementTaskClassifier.classify("   "))
    }

@Test fun explicitFeedbackSnapshotBridgesWithoutTurnData() {
        val snapshot = UsageFeedbackSnapshot(12, 8, 4, 8.0 / 12.0, 900, mapOf(ResponseFeedbackReason.INACCURATE to 3))
        val bridged = SelfImprovementFeedbackBridge.fromFeedbackSnapshot(snapshot)
        assertEquals(12, bridged.sampleCount)
        assertEquals(8, bridged.helpfulCount)
        assertEquals(8.0 / 12.0, bridged.qualityScore, 0.001)
        assertEquals(900L, bridged.averageLatencyMs)
    }
@Test fun recognizesNaturalCausalRequestsAndKeepsChitchatUnclassified() {
        assertEquals(SelfImprovementTaskDomain.REASONING, SelfImprovementTaskClassifier.classify("¿Por qué no funciona?"))
        assertEquals(SelfImprovementTaskDomain.REASONING, SelfImprovementTaskClassifier.classify("Explícame el error y sus causas"))
        assertEquals(SelfImprovementTaskDomain.CONVERSATION, SelfImprovementTaskClassifier.classify("Buenas, ¿qué tal?"))
        assertEquals(SelfImprovementTaskDomain.CONVERSATION, SelfImprovementTaskClassifier.classify("Estoy hablando de la actualidad"))
    }

@Test fun benchmarkReportsAccuracyAndDomainPrecisionRecall() {
        val examples = listOf(
            TaskClassificationExample("Corrige este bug", SelfImprovementTaskDomain.CODING),
            TaskClassificationExample("Planifica los pasos", SelfImprovementTaskDomain.PLANNING),
            TaskClassificationExample("Investiga fuentes", SelfImprovementTaskDomain.KNOWLEDGE),
            TaskClassificationExample("Explica por qué falla", SelfImprovementTaskDomain.REASONING),
            TaskClassificationExample("Transcribe audio", SelfImprovementTaskDomain.VOICE),
            TaskClassificationExample("Abre el conector", SelfImprovementTaskDomain.TOOL_USE),
            TaskClassificationExample("Escribe un poema", SelfImprovementTaskDomain.CREATIVE),
            TaskClassificationExample("Hola", SelfImprovementTaskDomain.CONVERSATION),
            TaskClassificationExample("", SelfImprovementTaskDomain.OTHER)
        )
        val result = SelfImprovementClassifierBenchmark.evaluate(examples)
        assertEquals(9, result.total)
        assertEquals(1.0, result.accuracy, 0.0001)
        assertEquals(1.0, result.precisionByDomain.getValue(SelfImprovementTaskDomain.CODING), 0.0001)
        assertEquals(1.0, result.recallByDomain.getValue(SelfImprovementTaskDomain.REASONING), 0.0001)
    }

@Test(expected = IllegalArgumentException::class)
    fun benchmarkRejectsEmptyDataset() {
        SelfImprovementClassifierBenchmark.evaluate(emptyList())
    }

@Test(expected = IllegalArgumentException::class)
    fun benchmarkRejectsEmptyDataset() {
        SelfImprovementClassifierBenchmark.evaluate(emptyList())
    }

}
