package com.orion.voicelab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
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
    fun allowsDetailedPipelineStagesAndOnlySafeMetadata() {
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "turn=4 stage=llm_generation_completed elapsed_ms=1200 first_token_ms=340 " +
                "tokens=28 characters=96 error_type=IllegalStateException transcript=private"
        )
        assertEquals(
            "turn=4 stage=llm_generation_completed elapsed_ms=1200 first_token_ms=340 " +
                "tokens=28 characters=96 error_type=IllegalStateException",
            safe
        )
    }

    @Test
    fun rejectsUnsafeDiagnosticFailureLabelsAndUnknownStages() {
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "turn=4 stage=audio_playback_started call_active=false session_valid=true " +
                "generation_current=false error_type=private%20user%20text"
        )
        assertEquals(
            "turn=4 stage=audio_playback_started call_active=false session_valid=true generation_current=false",
            safe
        )
    }

    @Test
    fun distinguishesDegradedTtsFromSuccessfulPlayback() {
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "turn=5 stage=tts_pipeline_degraded completed=true playback_failed=true tts_ms=640"
        )
        assertEquals(
            "turn=5 stage=tts_pipeline_degraded completed=true playback_failed=true tts_ms=640",
            safe
        )
    }

    @Test
    fun classifiesCaptureAsrAndLlmFailureStagesWithoutErrorMessages() {
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "turn=8 stage=asr_failed error_type=IllegalArgumentException transcript=private"
        )
        assertEquals(
            "turn=8 stage=asr_failed error_type=IllegalArgumentException",
            safe
        )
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

        assertTrue(summary.contains("IllegalStateException"))
        assertTrue(summary.contains("ConversationEngine#runTurn:91"))
        assertFalse(summary.contains("private transcript"))
        assertFalse(summary.contains("ghp_"))
    }


    @Test
    fun exportRedactionRemovesFishAudioAndSocialBrokerCredentials() {
        val fishKey = "fish_audio_key_0123456789ABCDEF"
        val socialToken = "social_session_token_abcdefghijklmnopqrstuvwxyz012345"
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTYifQ.signaturepayload0123456789"
        val input = "fish_audio_api_key=$fishKey social_broker_token=$socialToken sessionToken=$socialToken Authorization: Bearer abcdefghijklmnopqrstuvwxyz012345 $jwt"
        val safe = OrionCrashDiagnostics.sanitizeDiagnosticExportText(input)

        assertFalse(safe.contains(fishKey))
        assertFalse(safe.contains(socialToken))
        assertFalse(safe.contains("abcdefghijklmnopqrstuvwxyz012345"))
        assertFalse(safe.contains(jwt))
        assertTrue(safe.contains("[REDACTED]"))
        assertTrue(safe.contains("[REDACTED_JWT]"))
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

        assertTrue(safe.contains("#00 pc"))
        assertTrue(safe.contains("Audio.writePcm"))
        assertFalse(safe.contains("user transcript"))
    }

    @Test
    fun allowsPipelineStartedStageAndRejectsTranscriptMetadata() {
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "turn=3 stage=llm_pipeline_started transcript=private call_active=true"
        )
        assertEquals("turn=3 stage=llm_pipeline_started call_active=true", safe)
    }

    @Test
    fun allowsTurnCorrelationIdAndEmptyOutputFlag() {
        val safe = OrionCrashDiagnostics.sanitizeVoiceEventDetails(
            "turn_id=42 stage=assistant_reply_empty llm_text_empty=true"
        )
        assertEquals("turn_id=42 stage=assistant_reply_empty llm_text_empty=true", safe)
    }

}
