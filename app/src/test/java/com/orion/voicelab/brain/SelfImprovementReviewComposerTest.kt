package com.orion.voicelab.brain

import org.junit.Assert.*
import org.junit.Test

class SelfImprovementReviewComposerTest {
    private fun snapshot(start: Long, helpful: Boolean, latency: Long): SelfImprovementSnapshot {
        val domain = SelfImprovementTaskDomain.REASONING
        val rows = (0 until 6).map { i ->
            TaskPerformanceObservation("$start-$i", domain, true, helpful, latency, start + i)
        }
        return SelfImprovementEngine.evaluate(rows, start + 10)
    }

    @Test fun packetCombinesAggregateSignalsAndReviewGate() {
        val baseline = snapshot(1, true, 1_000)
        val current = snapshot(100, false, 1_500)
        val feedback = UsageFeedbackSnapshot(
            12, 4, 8, 1.0 / 3.0, 1_500,
            domainFeedback = mapOf(SelfImprovementTaskDomain.REASONING to DomainFeedbackAggregate(6, 2, 4, 1_400))
        )
        val findings = listOf(
            DiagnosticFinding("OR-1", "LLM", "LLM: timeout #1", "event1", ImprovementPriority.MEDIUM, true),
            DiagnosticFinding("OR-2", "LLM", "LLM: timeout #2", "event2", ImprovementPriority.MEDIUM, true)
        )
        val packet = SelfImprovementReviewComposer.compose(500, current, baseline, feedback, findings)
        assertEquals(1, packet.degradationSignals.size)
        assertFalse(packet.candidateComparison!!.acceptedForReview)
        assertEquals(12, packet.feedback!!.sampleCount)
        assertEquals(1, packet.feedbackByDomain.size)
        assertEquals(2, packet.feedbackByDomain.getValue(SelfImprovementTaskDomain.REASONING).helpfulCount)
        assertEquals(1, packet.hypotheses.size)
        assertEquals(2, packet.diagnosticFindings.size)
    }

    @Test fun packetDoesNotInventSignalsWithoutBaselineOrEnoughSamples() {
        val empty = SelfImprovementEngine.evaluate(emptyList(), 50)
        val packet = SelfImprovementReviewComposer.compose(50, empty)
        assertTrue(packet.degradationSignals.isEmpty())
        assertNull(packet.candidateComparison)
        assertNull(packet.feedback)
        assertTrue(packet.hypotheses.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun packetRejectsTimeBeforeCurrentSnapshot() {
        val current = SelfImprovementEngine.evaluate(emptyList(), 100)
        SelfImprovementReviewComposer.compose(50, current)
    }
}
