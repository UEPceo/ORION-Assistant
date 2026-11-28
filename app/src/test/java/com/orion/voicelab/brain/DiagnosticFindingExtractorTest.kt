package com.orion.voicelab.brain

import org.junit.Assert.*
import org.junit.Test

class DiagnosticFindingExtractorTest {
    @Test
    fun extractsOnlyExplicitErrorEventsAndMapsTheirModules() {
        val log = """
            [2026-11-28 10:00:00.000] INFO: eventId=OR-INFO component=LLM cause=not an error
            [2026-11-28 10:01:00.000] ERROR: eventId=OR-101 component=LLM inference cause=java.lang.OutOfMemoryError
            at com.orion.voicelab.engine.LocalModelRunner.load(LocalModelRunner.kt:87)
            [2026-11-28 10:02:00.000] WARN: component=ASR cause=possible issue
            [2026-11-28 10:03:00.000] ERROR: eventId=OR-102 component=embedding ONNX cause=UnsatisfiedLinkError
        """.trimIndent()

        val findings = DiagnosticFindingExtractor.extract(log)

        assertEquals(listOf("OR-102", "OR-101"), findings.map { it.id })
        assertEquals("KNOWLEDGE", findings.first().module)
        assertEquals("LLM", findings.last().module)
        assertTrue(findings.all { it.confirmedByLog })
        assertTrue(findings.all { it.evidenceKindSafe() })
    }

    @Test
    fun voiceTtsComponentIsNotMisclassifiedAsAsr() {
        val log = "[2026-11-28 10:00:00.000] ERROR: eventId=OR-301 component=voice_tts cause=synthesis failed"

        val finding = DiagnosticFindingExtractor.extract(log).single()

        assertEquals("VOICE_TTS", finding.module)
    }

    @Test
    fun deduplicatesByEventIdAndUsesNewestOccurrence() {
        val log = """
            [2026-11-28 10:00:00.000] ERROR: eventId=OR-201 component=LLM cause=old failure
            [2026-11-28 10:01:00.000] ERROR: eventId=OR-201 component=LLM cause=new failure
        """.trimIndent()

        val findings = DiagnosticFindingExtractor.extract(log)

        assertEquals(1, findings.size)
        assertTrue(findings.single().summary.contains("new failure"))
    }

    @Test
    fun redactsCredentialsAndBoundsNumberOfFindings() {
        val log = (1..8).joinToString("\n") { index ->
            "[2026-11-28 10:00:00.000] ERROR: eventId=OR-$index component=CONNECTOR cause=api_key=secret$index"
        }

        val findings = DiagnosticFindingExtractor.extract(log, limit = 3)

        assertEquals(3, findings.size)
        assertTrue(findings.all { "[REDACTED]" in it.evidence })
        assertFalse(findings.any { "secret" in it.evidence })
    }

    @Test
    fun doesNotInventFindingsFromHeuristicOrMalformedLines() {
        val log = """
            Coincidencia heurística (NO confirmación): posible presión de memoria
            [2026-11-28 10:00:00.000] ERROR: component=LLM cause=missing event id
            [2026-11-28 10:01:00.000] ERROR: eventId=BAD! component=LLM cause=malformed id
        """.trimIndent()

        assertTrue(DiagnosticFindingExtractor.extract(log).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnboundedLimit() {
        DiagnosticFindingExtractor.extract("anything", limit = 1000)
    }

    private fun DiagnosticFinding.evidenceKindSafe(): Boolean =
        confirmedByLog && evidence.startsWith("[") && evidence.contains(" ERROR: ")
}
