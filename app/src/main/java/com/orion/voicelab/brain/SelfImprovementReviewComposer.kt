package com.orion.voicelab.brain

/** A privacy-safe, evidence-backed review packet. It contains aggregate metrics and IDs, never chat text. */
data class SelfImprovementReviewPacket(
    val generatedAtMs: Long,
    val baseline: SelfImprovementSnapshot?,
    val current: SelfImprovementSnapshot,
    val degradationSignals: List<DegradationSignal>,
    val feedback: DomainPerformance?,
    val feedbackByDomain: Map<SelfImprovementTaskDomain, DomainPerformance>,
    val candidateComparison: ImprovementGateResult?,
    val diagnosticFindings: List<DiagnosticFinding>,
    val hypotheses: List<DiagnosticHypothesis>,
    val capabilityProposals: List<SupervisedImprovementProposal>
)

object SelfImprovementReviewComposer {
    fun compose(
        generatedAtMs: Long,
        current: SelfImprovementSnapshot,
        baseline: SelfImprovementSnapshot? = null,
        feedback: UsageFeedbackSnapshot? = null,
        diagnosticFindings: List<DiagnosticFinding> = emptyList(),
        capabilityEvaluation: OverallCapabilityEvaluation? = null
    ): SelfImprovementReviewPacket {
        require(generatedAtMs >= current.generatedAtMs)
        val feedbackMetric = feedback?.let { SelfImprovementFeedbackBridge.fromFeedbackSnapshot(it) }
        val feedbackDomainMetrics = feedback?.let(SelfImprovementFeedbackBridge::domainMetrics).orEmpty()
        val degradations = baseline?.let { SelfImprovementEngine.detectDegradation(it, current) }.orEmpty()
        val comparison = baseline?.let { SelfImprovementEngine.compareBeforeAfter(it, current) }
        val hypotheses = DiagnosticHypothesisAnalyzer.analyze(diagnosticFindings)
        val proposals = capabilityEvaluation?.let {
            SupervisedImprovementPlanner.propose(it, diagnosticFindings, usageFeedback = feedback)
        }.orEmpty()
        return SelfImprovementReviewPacket(
            generatedAtMs, baseline, current, degradations, feedbackMetric, feedbackDomainMetrics, comparison,
            diagnosticFindings.distinctBy { it.id }, hypotheses, proposals
        )
    }
}
