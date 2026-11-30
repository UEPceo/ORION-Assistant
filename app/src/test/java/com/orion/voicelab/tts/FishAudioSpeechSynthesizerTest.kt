package com.orion.voicelab.tts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.orion.voicelab.data.VoiceProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RobolectricTestRunner
import org.junit.runner.RunWith

@RunWith(RobolectricTestRunner::class)
class FishAudioSpeechSynthesizerTest {
    private lateinit var context: Context
    private lateinit var local: FakeLocalSynthesizer
    private lateinit var fish: FishAudioSpeechSynthesizer

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("orion_fish_audio_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
        local = FakeLocalSynthesizer()
        fish = FishAudioSpeechSynthesizer(context, local)
        fish.selectVoice(FishAudioSpeechSynthesizer.RAJOY_VOICE_ID)
    }

    @Test
    fun remoteVoiceDoesNotLoadLocalTtsModelDuringCallStartup() = runBlocking {
        assertTrue(fish.isModelInstalled())
        assertEquals(0L, fish.modelSizeMb())
        assertFalse(fish.isLoaded())
        assertEquals(0L, fish.load())
        assertEquals(0, local.loadCalls)
        assertFalse(local.loaded)
    }

    @Test
    fun missingRemoteCredentialFallsBackToLocalSpeech() = runBlocking {
        val chunks = mutableListOf<FloatArray>()
        val result = fish.synthesize("Prueba de voz", { samples, _ ->
            chunks += samples
            true
        })
        assertEquals(1, local.loadCalls)
        assertTrue(local.loaded)
        assertEquals(1, local.synthesizeCalls)
        assertTrue(chunks.isNotEmpty())
        assertEquals(40L, result.synthMs)
    }

    private class FakeLocalSynthesizer : LocalSpeechSynthesizer {
        private val voice = VoiceProfile("local", "Local", 0, "test")
        var loaded = false
        var loadCalls = 0
        var synthesizeCalls = 0

        override val engineDisplayName = "Fake local"
        override val engineLicense = "test"
        override fun availableVoices() = listOf(voice)
        override fun selectedVoice() = voice
        override fun selectVoice(voiceId: String) {}
        override fun isModelInstalled() = true
        override fun isLoaded() = loaded
        override fun modelSizeMb() = 25L
        override suspend fun load(): Long {
            loadCalls++
            loaded = true
            return 10L
        }
        override suspend fun synthesize(
            text: String,
            onChunk: (samples: FloatArray, sampleRate: Int) -> Boolean
        ): SynthesisResult {
            synthesizeCalls++
            onChunk(FloatArray(8) { 0.1f }, 16_000)
            return SynthesisResult(40L, 1L)
        }
        override fun cancel() {}
        override fun unload() { loaded = false }
    }
}
