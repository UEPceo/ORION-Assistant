package com.orion.voicelab.brain

/**
 * Extracts only explicitly recorded ERROR events. A registered event proves that an error was
 * logged, not its root cause. Heuristic report text is intentionally excluded.
 */
object DiagnosticFindingExtractor {
    private val eventPattern = Regex(
        """^\[[^]]+] ERROR: eventId=(OR-[A-Za-z0-9_-]+) component=([^\r\n]+?) cause=([^\r\n]*)$"""
    )
    private val secretPatterns = listOf(
        Regex("""(?i)(authorization\s*[:=]\s*bearer\s+)\S+""") to "$1[REDACTED]",
        Regex("""(?i)((?:access|refresh|id)_?token|api[_-]?key|client[_-]?secret|password)\s*[:=]\s*[^\s,;]+""") to "$1=[REDACTED]",
        Regex("""(?i)https?://[^\s/@:]+:[^\s/@]+@""") to "[REDACTED]@"
    )

    fun extract(diagnosticLog: String, limit: Int = 5): List<DiagnosticFinding> {
        require(limit in 1..20)
        if (diagnosticLog.isBlank()) return emptyList()
        val findings = LinkedHashMap<String, DiagnosticFinding>()
        diagnosticLog.lineSequence().toList().asReversed().forEach { line ->
            val match = eventPattern.matchEntire(line.trim()) ?: return@forEach
            val id = match.groupValues[1]
            if (id in findings) return@forEach
            val component = match.groupValues[2].trim().take(80)
            val cause = redact(match.groupValues[3]).take(240)
                .ifBlank { "Error registrado sin detalle de causa" }
            findings[id] = DiagnosticFinding(
                id = id,
                module = moduleFor(component),
                summary = "$component: $cause".take(180),
                evidence = redact(line).take(500),
                severity = ImprovementPriority.MEDIUM,
                confirmedByLog = true
            )
            if (findings.size >= limit) return findings.values.toList()
        }
        return findings.values.toList()
    }

    private fun redact(value: String): String =
        secretPatterns.fold(value) { text, (pattern, replacement) -> pattern.replace(text, replacement) }

    private fun moduleFor(component: String): String {
        val value = component.lowercase()
        return when {
            "asr" in value || "speech" in value || "moonshine" in value || "voice" in value -> "VOICE_ASR"
            "tts" in value || "synth" in value || "piper" in value -> "VOICE_TTS"
            "llm" in value || "model" in value || "inference" in value -> "LLM"
            "embed" in value || "onnx" in value || "knowledge" in value || "retriev" in value -> "KNOWLEDGE"
            "connector" in value || "github" in value || "gmail" in value -> "CONNECTORS"
            "database" in value || "room" in value || "sqlcipher" in value -> "DATABASE"
            "plan" in value || "workflow" in value -> "PLANNING"
            "media" in value || "image" in value || "video" in value -> "MEDIA"
            "task" in value || "alarm" in value || "reminder" in value -> "TASKS"
            else -> "UNCLASSIFIED"
        }
    }
}
