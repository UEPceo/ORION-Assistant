package com.orion.voicelab.tts

import com.orion.voicelab.model.ModelManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SherpaOnnxVoiceCatalogTest {
    @Test
    fun rajoyStylePresetUsesGenericSpanishMaleVoiceAndBoundedSlowerRate() {
        val voice = SherpaOnnxSpeechSynthesizer.SPANISH_VOICES.single { it.id == "rajoy_style" }

        assertEquals("Estilo Rajoy · voz genérica", voice.displayName)
        assertEquals(1, voice.speakerId)
        assertEquals(ModelManager.TTS_DIR_NAME, voice.modelDirectoryName)
        assertEquals(ModelManager.TTS_MODEL_FILE, voice.modelFileName)
        assertTrue(voice.speed in 0.75f..1.25f)
        assertTrue(voice.speed < 1.0f)
        assertTrue(voice.description.contains("no reproduce ni clona"))
        assertFalse(voice.downloadUrl != null)
    }
}
