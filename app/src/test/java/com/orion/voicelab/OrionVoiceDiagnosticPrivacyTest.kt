package com.orion.voicelab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionVoiceDiagnosticPrivacyTest {
    @Test
    fun traceIdsAreDistinctAndReadableForCorrelation() {
        val first = OrionCrashDiagnostics.newTraceId("CALL")
        val second = OrionCrashDiagnostics.newTraceId("CALL")
        assertTrue(first.startsWith("CALL-"))
        assertTrue(second.startsWith("CALL-"))
        assertTrue(first != second)
    }

    @Test
    fun unknownEventNamesCannotCarryArbitraryTextIntoLogs() {
        assertEquals("capture_started", OrionCrashDiagnostics.sanitizeVoiceEventName("capture_started"))
        assertEquals("other", OrionCrashDiagnostics.sanitizeVoiceEventName("my private transcript"))
    }

    @Test
    fun keepsOnlyAllowlistedTimingAndCapabilityFields() {
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "moonshine_ms=120 silero_vad_ms=35 source=VOICE_RECOGNITION " +
                "session_id=123 aec_available=true ns_available=false " +
                "audio_ms=900 decode_ms=44 characters=18"
        )

        assertEquals(
            "moonshine_ms=120 silero_vad_ms=35 source=VOICE_RECOGNITION " +
                "session_id=123 aec_available=true ns_available=false " +
                "audio_ms=900 decode_ms=44 characters=18",
            safe
        )
    }

    @Test
    fun dropsTranscriptTextAndUnknownFields() {
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "transcript=hola phrase=mi_direccion phone=600123123 " +
                "characters=4 audio_ms=250"
        )

        assertEquals("characters=4 audio_ms=250", safe)
    }

    @Test
    fun rejectsValuesContainingWhitespaceOrUnsafeCharacters() {
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "source=VOICE_RECOGNITION transcript=hola_mundo " +
                "decode_ms=12;secret audio_ms=250 session_id=private " +
                "source=phone_number"
        )

        assertEquals("source=VOICE_RECOGNITION audio_ms=250", safe)
    }
}
