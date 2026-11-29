package com.orion.voicelab

import org.junit.Assert.assertEquals
import org.junit.Test

class OrionVoiceDiagnosticPrivacyTest {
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

        assertEquals("source=VOICE_RECOGNITION decode_ms=12 audio_ms=250", safe)
    }
    @Test
    fun allowsCorrelatedConversationStagesWithoutPersistingTranscriptOrErrorText() {
        assertEquals(
            "conversation_turn_stage",
            OrionCrashDiagnostics.sanitizeVoiceEventName("conversation_turn_stage")
        )
        assertEquals(
            "other",
            OrionCrashDiagnostics.sanitizeVoiceEventName("user transcript")
        )
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "turn=12 stage=assistant_commit_completed characters=48 " +
                "pcm_chunks=3 transcript=hola_mundo detail=private_text"
        )
        assertEquals(
            "turn=12 stage=assistant_commit_completed characters=48 pcm_chunks=3",
            safe
        )
    }

}
