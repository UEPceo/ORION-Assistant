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
        assertTrue(proposals.all { proposal -> proposal.acceptanceCriteria.any { it.startsWith("CI:") } })
        assertTrue(proposals.all { proposal -> proposal.acceptanceCriteria.any { it.startsWith("Dispositivo:") } })
        assertTrue(proposals.all { proposal -> proposal.acceptanceCriteria.any { it.startsWith("Evidencia:") } })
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
    fun observedDiagnosticWinsTieAgainstCapabilityGapWhenLimitIsOne() {
        val evaluation = CapabilityEvaluator.evaluate(
            mapOf(
                CapabilityArea.RELIABILITY_AND_SAFETY to listOf(
                    EvaluationCriterion("regression-suite", 1.0, false, "Missing regression coverage")
                )
            )
        )
        val finding = DiagnosticFinding(
            "runtime-42", "LLM", "Model load failed", "eventId=OR-runtime-42",
            ImprovementPriority.HIGH, true
        )
        val result = SupervisedImprovementPlanner.propose(evaluation, listOf(finding), limit = 1)
        assertEquals(1, result.size)
        assertEquals("diagnostic:runtime-42", result.single().id)
        assertEquals(ImprovementEvidenceKind.OBSERVED_DIAGNOSTIC, result.single().evidenceKind)
    }

    @Test
    fun heuristicDiagnosticsStayBehindCapabilityGapsAtEqualPriority() {
        val evaluation = CapabilityEvaluator.evaluate(
            mapOf(
                CapabilityArea.RELIABILITY_AND_SAFETY to listOf(
                    EvaluationCriterion("regression-suite", 1.0, false, "Missing regression coverage")
                )
            )
        )
        val finding = DiagnosticFinding(
            "heuristic-42", "LLM", "Possible failure", "heuristic",
            ImprovementPriority.CRITICAL, false
        )
        val result = SupervisedImprovementPlanner.propose(evaluation, listOf(finding), limit = 1)
        assertEquals("capability:regression-suite", result.single().id)
    }


    @Test
    fun plannerRedactsCredentialPatternsFromDiagnosticEvidenceAndTasks() {
        val secret = "social_session_token_abcdefghijklmnopqrstuvwxyz012345"
        val finding = DiagnosticFinding(
            id = "secret-event",
            module = "SOCIAL",
            summary = "Provider failed sessionToken=$secret",
            evidence = "eventId=OR-1 sessionToken=$secret",
            severity = ImprovementPriority.HIGH,
            confirmedByLog = true
        )
        val proposal = SupervisedImprovementPlanner.propose(
            evaluation = CapabilityEvaluator.evaluate(emptyMap()),
            diagnosticFindings = listOf(finding)
        ).single { it.id == "diagnostic:secret-event" }

        assertFalse(proposal.title.contains(secret))
        assertFalse(proposal.evidence.contains(secret))
        assertFalse(proposal.recommendedTask.contains(secret))
        assertTrue(proposal.evidence.contains("[REDACTED]"))
    }

    @Test
    fun plannerDoesNotInventFindingsWithoutEvidence() {
        val result = SupervisedImprovementPlanner.propose(
            CapabilityEvaluator.evaluate(emptyMap()),
            listOf(DiagnosticFinding("empty", "LLM", " ", "", ImprovementPriority.HIGH, true))
        )
        assertTrue(result.isEmpty())
    }
    @Test
    fun plannerSurfacesRepeatedLoggedErrorsAsHypothesesForHumanTesting() {
        val findings = listOf(
            DiagnosticFinding("evt-a", "VOICE_TTS", "VOICE_TTS: output timeout after 4 seconds", "eventId=OR-a", ImprovementPriority.MEDIUM, true),
            DiagnosticFinding("evt-b", "VOICE_TTS", "VOICE_TTS: output timeout after 8 seconds", "eventId=OR-b", ImprovementPriority.MEDIUM, true)
        )
        val proposals = SupervisedImprovementPlanner.propose(CapabilityEvaluator.evaluate(emptyMap()), findings, limit = 10)
        val hypothesis = proposals.single { it.evidenceKind == ImprovementEvidenceKind.DIAGNOSTIC_HYPOTHESIS }
        assertTrue(hypothesis.evidence.contains("evt-a"))
        assertTrue(hypothesis.evidence.contains("evt-b"))
        assertTrue(hypothesis.title.contains("fallo recurrente"))
        assertTrue(hypothesis.rationale.contains("no demuestra causalidad"))
        assertTrue(hypothesis.recommendedTask.contains("condiciones controladas"))
        assertTrue(hypothesis.requiresHumanApproval)
    }

    @Test
    fun poorExplicitUsageFeedbackCreatesReviewableQualityImprovementProposal() {
        val feedback = UsageFeedbackSnapshot(
            sampleCount = 20,
            helpfulCount = 10,
            unhelpfulCount = 10,
            helpfulRate = 0.5,
            averageResponseDurationMs = 1_200L
        )
        val proposals = SupervisedImprovementPlanner.propose(
            evaluation = CapabilityEvaluator.evaluate(emptyMap()),
            usageFeedback = feedback
        )
        val proposal = proposals.single { it.id == "usage-feedback:response-quality" }
        assertEquals(ImprovementEvidenceKind.USER_FEEDBACK, proposal.evidenceKind)
        assertEquals(ImprovementPriority.MEDIUM, proposal.priority)
        assertTrue(proposal.requiresHumanApproval)
        assertTrue(proposal.recommendedTask.contains("No reutilizar texto"))
    }

    @Test
    fun plannerSurfacesDominantNegativeFeedbackReasons() {
        val feedback = UsageFeedbackSnapshot(
            sampleCount = 20,
            helpfulCount = 8,
            unhelpfulCount = 12,
            helpfulRate = 0.4,
            averageResponseDurationMs = 1_200L,
            reasonCounts = mapOf(
                ResponseFeedbackReason.MISSING_CONTEXT to 7,
                ResponseFeedbackReason.TOO_LONG to 3
            )
        )
        val proposal = SupervisedImprovementPlanner.propose(
            evaluation = CapabilityEvaluator.evaluate(emptyMap()),
            usageFeedback = feedback
        ).single { it.id == "usage-feedback:response-quality" }
        assertTrue(proposal.evidence.contains("Faltó contexto: 7"))
        assertTrue(proposal.recommendedTask.contains("Faltó contexto: 7"))
    }

    @Test
    fun insufficientOrHealthyFeedbackDoesNotCreateQualityAlarm() {
        val insufficient = UsageFeedbackSnapshot(9, 0, 9, 0.0, 900L)
        val healthy = UsageFeedbackSnapshot(20, 18, 2, 0.9, 900L)
        listOf(insufficient, healthy).forEach { feedback ->
            val proposals = SupervisedImprovementPlanner.propose(
                evaluation = CapabilityEvaluator.evaluate(emptyMap()),
                usageFeedback = feedback
            )
            assertFalse(proposals.any { it.id == "usage-feedback:response-quality" })
        }
    }


}
