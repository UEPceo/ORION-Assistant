package com.orion.voicelab.brain

/** Aggregate-only evaluation primitives: callers must never pass prompts, transcripts or files. */
enum class SelfImprovementTaskDomain { CONVERSATION, KNOWLEDGE, REASONING, PLANNING, CODING, VOICE, TOOL_USE, CREATIVE, OTHER }

data class TaskPerformanceObservation(
    val turnId: String,
    val domain: SelfImprovementTaskDomain,
    val completed: Boolean,
    val explicitlyHelpful: Boolean? = null,
    val latencyMs: Long = 0L,
    val recordedAtMs: Long
) {
    init {
        require(turnId.isNotBlank() && turnId.length <= 128)
        require(latencyMs >= 0L && recordedAtMs >= 0L)
    }
}

data class DomainPerformance(
    val domain: SelfImprovementTaskDomain,
    val sampleCount: Int,
    val completedCount: Int,
    val ratedCount: Int,
    val helpfulCount: Int,
    val completionRate: Double,
    val helpfulRate: Double?,
    val averageLatencyMs: Long
) {
    /** Explicit feedback takes precedence; completion is only a fallback signal. */
    val qualityScore: Double get() = helpfulRate ?: completionRate
}

data class SelfImprovementSnapshot(
    val generatedAtMs: Long,
    val totalSamples: Int,
    val byDomain: Map<SelfImprovementTaskDomain, DomainPerformance>
)

enum class DegradationSeverity { NONE, WATCH, REGRESSION }

data class DegradationSignal(
    val domain: SelfImprovementTaskDomain,
    val severity: DegradationSeverity,
    val baselineScore: Double,
    val recentScore: Double,
    val baselineLatencyMs: Long,
    val recentLatencyMs: Long,
    val reasons: List<String>
)

data class ImprovementGateResult(
    val acceptedForReview: Boolean,
    val scoreDelta: Double,
    val latencyDeltaRatio: Double?,
    val regressions: List<String>,
    val note: String
)

/**
 * Evaluates performance by task domain, detects cautious degradation signals and
 * compares before/after runs. It never changes prompts, weights, permissions,
 * models, memory, or app configuration.
 */
object SelfImprovementEngine {
    const val MIN_DOMAIN_SAMPLES = 5
    private const val SCORE_REGRESSION_LIMIT = 0.10
    private const val LATENCY_REGRESSION_LIMIT = 0.25
    private const val MIN_LATENCY_FOR_REGRESSION_MS = 1_000L

    fun evaluate(observations: List<TaskPerformanceObservation>, generatedAtMs: Long): SelfImprovementSnapshot {
        require(generatedAtMs >= 0L)
        val valid = observations.filter { it.recordedAtMs <= generatedAtMs }.distinctBy { it.turnId }
        val grouped = valid.groupBy { it.domain }.mapValues { (domain, rows) ->
            val completed = rows.count { it.completed }
            val rated = rows.filter { it.explicitlyHelpful != null }
            val durations = rows.map { it.latencyMs }.filter { it > 0L }
            DomainPerformance(
                domain = domain,
                sampleCount = rows.size,
                completedCount = completed,
                ratedCount = rated.size,
                helpfulCount = rated.count { it.explicitlyHelpful == true },
                completionRate = completed.toDouble() / rows.size,
                helpfulRate = rated.takeIf { it.isNotEmpty() }?.let { it.count { row -> row.explicitlyHelpful == true }.toDouble() / it.size },
                averageLatencyMs = if (durations.isEmpty()) 0L else durations.average().toLong()
            )
        }
        return SelfImprovementSnapshot(generatedAtMs, valid.size, grouped)
    }

    fun detectDegradation(baseline: SelfImprovementSnapshot, recent: SelfImprovementSnapshot): List<DegradationSignal> =
        SelfImprovementTaskDomain.values().mapNotNull { domain ->
            val old = baseline.byDomain[domain] ?: return@mapNotNull null
            val new = recent.byDomain[domain] ?: return@mapNotNull null
            if (old.sampleCount < MIN_DOMAIN_SAMPLES || new.sampleCount < MIN_DOMAIN_SAMPLES) return@mapNotNull null
            val scoreDrop = old.qualityScore - new.qualityScore
            val latencyRatio = if (old.averageLatencyMs > 0L) (new.averageLatencyMs - old.averageLatencyMs).toDouble() / old.averageLatencyMs else null
            val reasons = mutableListOf<String>()
            if (scoreDrop >= SCORE_REGRESSION_LIMIT) reasons += "La calidad observada cae " + (scoreDrop * 100).toInt() + " puntos porcentuales."
            if (latencyRatio != null && old.averageLatencyMs >= MIN_LATENCY_FOR_REGRESSION_MS && latencyRatio >= LATENCY_REGRESSION_LIMIT) {
                reasons += "La latencia media aumenta " + (latencyRatio * 100).toInt() + "%."
            }
            if (reasons.isEmpty()) return@mapNotNull null
            val severity = if (scoreDrop >= 0.20 || (latencyRatio ?: 0.0) >= 0.50) DegradationSeverity.REGRESSION else DegradationSeverity.WATCH
            DegradationSignal(domain, severity, old.qualityScore, new.qualityScore, old.averageLatencyMs, new.averageLatencyMs, reasons)
        }

    /** Passing this gate only permits human review; it never applies a candidate. */
    fun compareBeforeAfter(baseline: SelfImprovementSnapshot, candidate: SelfImprovementSnapshot): ImprovementGateResult {
        val regressions = mutableListOf<String>()
        baseline.byDomain.forEach { (domain, before) ->
            val after = candidate.byDomain[domain]
            if (before.sampleCount >= MIN_DOMAIN_SAMPLES && (after == null || after.sampleCount < MIN_DOMAIN_SAMPLES)) {
                regressions += "$domain: datos de evaluación insuficientes o ausentes en el candidato"
            }
        }
        val sharedDomains = baseline.byDomain.keys.intersect(candidate.byDomain.keys)
        sharedDomains.forEach { domain ->
            val before = baseline.byDomain.getValue(domain)
            val after = candidate.byDomain.getValue(domain)
            if (before.sampleCount >= MIN_DOMAIN_SAMPLES && after.sampleCount >= MIN_DOMAIN_SAMPLES &&
                before.qualityScore - after.qualityScore >= SCORE_REGRESSION_LIMIT
            ) regressions += "$domain: calidad " + "%.2f".format(before.qualityScore) + " → " + "%.2f".format(after.qualityScore)
            if (before.averageLatencyMs >= MIN_LATENCY_FOR_REGRESSION_MS &&
                after.averageLatencyMs > before.averageLatencyMs * (1.0 + LATENCY_REGRESSION_LIMIT)
            ) regressions += "$domain: latencia " + before.averageLatencyMs + " → " + after.averageLatencyMs + " ms"
        }
        val beforeScore = baseline.byDomain.values.map { it.qualityScore }.average().takeIf { it.isFinite() } ?: 0.0
        val afterScore = candidate.byDomain.values.map { it.qualityScore }.average().takeIf { it.isFinite() } ?: 0.0
        val beforeLatency = baseline.byDomain.values.map { it.averageLatencyMs }.filter { it > 0L }.average()
        val afterLatency = candidate.byDomain.values.map { it.averageLatencyMs }.filter { it > 0L }.average()
        val latencyDelta = if (beforeLatency > 0.0 && beforeLatency.isFinite() && afterLatency.isFinite()) (afterLatency - beforeLatency) / beforeLatency else null
        val accepted = regressions.isEmpty() && candidate.totalSamples > 0
        return ImprovementGateResult(
            accepted, afterScore - beforeScore, latencyDelta, regressions,
            if (accepted) "Sin regresiones materiales detectadas. La propuesta puede pasar a revisión humana; no se ha aplicado ningún cambio."
            else "La propuesta queda bloqueada para revisión: faltan muestras o se detectaron regresiones. No se ha aplicado ningún cambio."
        )
    }
}
