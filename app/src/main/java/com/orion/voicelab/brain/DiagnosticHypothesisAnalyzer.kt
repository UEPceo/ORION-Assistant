package com.orion.voicelab.brain

import java.util.Locale

enum class DiagnosticPatternStrength { REPEATED, FREQUENT }

/**
 * A recurrence pattern is a testable hypothesis, not a root-cause diagnosis.
 * Evidence is deduplicated by event ID and only explicitly logged errors are considered.
 */
data class DiagnosticHypothesis(
    val id: String,
    val module: String,
    val normalizedPattern: String,
    val eventIds: List<String>,
    val occurrenceCount: Int,
    val patternStrength: DiagnosticPatternStrength,
    val priority: ImprovementPriority,
    val rationale: String,
    val recommendedExperiment: String,
    val acceptanceCriteria: List<String>
)

object DiagnosticHypothesisAnalyzer {
    fun analyze(
        findings: List<DiagnosticFinding>,
        minimumOccurrences: Int = 2
    ): List<DiagnosticHypothesis> {
        require(minimumOccurrences in 2..20)
        val eligible = findings.filter {
            it.confirmedByLog && it.id.isNotBlank() && it.module.isNotBlank() && it.summary.isNotBlank()
        }.distinctBy { it.id }
        val grouped = eligible.mapNotNull { finding ->
            val rawCause = finding.summary.substringAfter(':', finding.summary).trim()
            val normalized = normalizePattern(rawCause)
            if (normalized.length < 6) return@mapNotNull null
            Triple(finding, normalized, rawCause)
        }.groupBy { (finding, normalized, _) -> finding.module.uppercase() to normalized }

        return grouped.mapNotNull { (key, rows) ->
            val eventIds = rows.map { it.first.id }.distinct().sorted()
            if (eventIds.size < minimumOccurrences) return@mapNotNull null
            val module = key.first
            val pattern = key.second
            val occurrenceCount = eventIds.size
            val strength = if (occurrenceCount >= 3) DiagnosticPatternStrength.FREQUENT else DiagnosticPatternStrength.REPEATED
            val priority = if (occurrenceCount >= 3) ImprovementPriority.HIGH else ImprovementPriority.MEDIUM
            val sample = rows.first().third.take(180)
            DiagnosticHypothesis(
                id = "hypothesis:$module:${pattern.hashCode()}",
                module = module,
                normalizedPattern = pattern,
                eventIds = eventIds,
                occurrenceCount = occurrenceCount,
                patternStrength = strength,
                priority = priority,
                rationale = "Se repite el patrón «$sample» en $module ($occurrenceCount eventos). La recurrencia sugiere una posible causa común, pero no demuestra causalidad.",
                recommendedExperiment = "Reproducir el patrón en condiciones controladas, registrar contexto y versiones, y comparar al menos una ejecución donde el fallo no ocurra. No modificar código hasta revisar la evidencia.",
                acceptanceCriteria = listOf(
                    "Reproducción controlada o explicación de por qué no es reproducible",
                    "Contexto, versiones y logs de cada evento comparados",
                    "Hipótesis contrastada con evidencia a favor y en contra",
                    "Prueba de regresión añadida si se identifica una causa",
                    "Cambio propuesto revisado y CI verde antes de integrar"
                )
            )
        }.sortedWith(
            compareBy<DiagnosticHypothesis> { it.priority.ordinal }
                .thenByDescending { it.occurrenceCount }
                .thenBy { it.id }
        )
    }

    private fun normalizePattern(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("""0x[0-9a-f]+"""), "<addr>")
            .replace(Regex("""\b\d+\b"""), "#")
            .replace(Regex("""[^a-z0-9<>#\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
