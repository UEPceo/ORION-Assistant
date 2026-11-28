package com.orion.voicelab.brain

import org.junit.Assert.*
import org.junit.Test

class SupervisedImprovementPlannerTest {
    @Test
    fun plannerTurnsOnlyDeclaredCapabilityGapsIntoReviewableTasks() {
        val evaluation = CapabilityBaseline.current()
        val proposals = SupervisedImprovementPlanner.propose(evaluation, limit = 50)
        assertTrue(proposals.isNotEmpty())
        assertTrue(proposals.any { it.id == "capability:ci-build" })
        assertTrue(proposals.any { it.id == "capability:device-validation" })
        assertTrue(proposals.all { it.requiresHumanApproval })
        assertTrue(proposals.all { it.recommendedTask.isNotBlank() && it.acceptanceCriteria.isNotEmpty() })
        assertEquals(proposals.size, proposals.map { it.id }.distinct().size)
    }

    @Test
    fun confirmedAndHeuristicDiagnosticsAreNotGivenEqualAuthority() {
        val evaluation = CapabilityEvaluator.evaluate(emptyMap())
        val findings = listOf(
            DiagnosticFinding("event-1", "LLM", "Native load failed", "eventId=OR-1 component=LLM cause=load failed", ImprovementPriority.HIGH, true),
            DiagnosticFinding("hint-1", "AUDIO", "Possible routing issue", "heuristic match only", ImprovementPriority.CRITICAL, false)
        )
        val proposals = SupervisedImprovementPlanner.propose(evaluation, findings, limit = 10)
        val observed = proposals.single { it.id == "diagnostic:event-1" }
        val heuristic = proposals.single { it.id == "diagnostic:hint-1" }
        assertEquals(ImprovementEvidenceKind.OBSERVED_DIAGNOSTIC, observed.evidenceKind)
        assertEquals(ImprovementPriority.HIGH, observed.priority)
        assertEquals(ImprovementEvidenceKind.HEURISTIC_DIAGNOSTIC, heuristic.evidenceKind)
        assertEquals(ImprovementPriority.LOW, heuristic.priority)
        assertTrue(heuristic.recommendedTask.contains("No modificar código"))
        assertTrue(proposals.all { it.requiresHumanApproval })
    }

    @Test
    fun plannerDoesNotInventFindingsWithoutEvidence() {
        val result = SupervisedImprovementPlanner.propose(
            CapabilityEvaluator.evaluate(emptyMap()),
            listOf(DiagnosticFinding("empty", "LLM", " ", "", ImprovementPriority.HIGH, true))
        )
        assertTrue(result.isEmpty())
    }
}
