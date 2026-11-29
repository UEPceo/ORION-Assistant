package com.orion.voicelab.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticHypothesisAnalyzerTest {
    private fun finding(
        id: String,
        cause: String,
        confirmed: Boolean = true,
        module: String = "LLM"
    ) = DiagnosticFinding(id, module, "$module: $cause", "eventId=OR-$id cause=$cause", ImprovementPriority.MEDIUM, confirmed)

    @Test
    fun oneObservedEventIsNotEnoughToDeclareRecurrence() {
        assertTrue(DiagnosticHypothesisAnalyzer.analyze(listOf(finding("e1", "timeout after 5 seconds"))).isEmpty())
    }

    @Test
    fun repeatedCauseWithVariableNumbersFormsOneTestableHypothesis() {
        val findings = listOf(
            finding("e1", "timeout after 5 seconds"),
            finding("e2", "timeout after 10 seconds")
        )
        val hypothesis = DiagnosticHypothesisAnalyzer.analyze(findings).single()
        assertEquals(2, hypothesis.occurrenceCount)
        assertEquals(setOf("e1", "e2"), hypothesis.eventIds.toSet())
        assertEquals(DiagnosticPatternStrength.REPEATED, hypothesis.patternStrength)
        assertEquals(ImprovementPriority.MEDIUM, hypothesis.priority)
        assertTrue(hypothesis.rationale.contains("no demuestra causalidad"))
        assertTrue(hypothesis.recommendedExperiment.contains("condiciones controladas"))
        assertTrue(hypothesis.acceptanceCriteria.size >= 4)
    }

    @Test
    fun duplicateEventIdsDoNotInflateRecurrenceCount() {
        val findings = listOf(
            finding("same", "database closed unexpectedly"),
            finding("same", "database closed unexpectedly"),
            finding("same", "database closed unexpectedly")
        )
        assertTrue(DiagnosticHypothesisAnalyzer.analyze(findings).isEmpty())
    }

    @Test
    fun heuristicSignalsAreExcludedFromHypotheses() {
        val findings = listOf(
            finding("e1", "connection refused"),
            finding("e2", "connection refused", confirmed = false),
            finding("e3", "connection refused", confirmed = false)
        )
        assertTrue(DiagnosticHypothesisAnalyzer.analyze(findings).isEmpty())
    }

    @Test
    fun distinctModulesDoNotMergeIdenticalErrorPatterns() {
        val findings = listOf(
            finding("e1", "connection refused", module = "LLM"),
            finding("e2", "connection refused", module = "DATABASE")
        )
        assertTrue(DiagnosticHypothesisAnalyzer.analyze(findings).isEmpty())
    }

    @Test
    fun frequentPatternRaisesPriorityButNeverToCritical() {
        val findings = (1..4).map { finding("e$it", "native library load failed") }
        val hypothesis = DiagnosticHypothesisAnalyzer.analyze(findings).single()
        assertEquals(DiagnosticPatternStrength.FREQUENT, hypothesis.patternStrength)
        assertEquals(ImprovementPriority.HIGH, hypothesis.priority)
        assertFalse(hypothesis.priority == ImprovementPriority.CRITICAL)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidMinimumOccurrenceSetting() {
        DiagnosticHypothesisAnalyzer.analyze(emptyList(), minimumOccurrences = 1)
    }
}
