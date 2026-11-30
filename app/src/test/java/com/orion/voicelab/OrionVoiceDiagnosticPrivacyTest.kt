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


    @Test
    fun freeFormMessagesAreNeverNeededByDiagnosticMetadata() {
        val secretLikeInput = "transcript=call me at 600123123 token=ghp_abcdefghijklmnopqrstuvwxyz123456"
        assertEquals("unknown", OrionCrashDiagnostics.sanitizeDiagnosticLabel(secretLikeInput))
        assertEquals(
            "voice_lab_asr",
            OrionCrashDiagnostics.sanitizeDiagnosticLabel("voice_lab_asr")
        )
    }

    @Test
    fun throwableSummaryKeepsFailureOriginButOmitsExceptionMessage() {
        val error = IllegalStateException("private transcript and token=ghp_abcdefghijklmnopqrstuvwxyz123456").apply {
            stackTrace = arrayOf(
                StackTraceElement("com.orion.voice.ConversationEngine", "runTurn", "ConversationEngine.kt", 91)
            )
        }

        val summary = OrionCrashDiagnostics.formatThrowableWithoutMessages(error)

        org.junit.Assert.assertTrue(summary.contains("IllegalStateException"))
        org.junit.Assert.assertTrue(summary.contains("ConversationEngine#runTurn:91"))
        org.junit.Assert.assertFalse(summary.contains("private transcript"))
        org.junit.Assert.assertFalse(summary.contains("ghp_"))
    }

    @Test
    fun nativeTraceKeepsOnlyStackFrameShapedLines() {
        val trace = """
            tombstone for process
            #00 pc 0000000000012345 /data/app/lib/arm64/liborion.so
            user transcript: meet me at the station
            at com.orion.Audio.writePcm(Audio.kt:22)
        """.trimIndent()

        val safe = OrionCrashDiagnostics.sanitizeNativeTrace(trace)

        org.junit.Assert.assertTrue(safe.contains("#00 pc"))
        org.junit.AssertTrue(safe.contains("Audio.writePcm"))
        org.junit.Assert.assertFalse(safe.contains("user transcript"))
    }

}
