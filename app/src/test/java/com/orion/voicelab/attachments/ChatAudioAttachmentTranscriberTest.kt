package com.orion.voicelab.attachments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAudioAttachmentTranscriberTest {
    @Test
    fun resamplingPreservesSamplesWhenRatesMatch() {
        val input = floatArrayOf(-1f, -0.5f, 0f, 0.5f, 1f)
        val output = ChatAudioAttachmentTranscriber.resample(input, 16_000, 16_000)
        assertTrue(input.contentEquals(output))
        assertTrue(input !== output)
    }

    @Test
    fun resamplingConvertsDurationToSixteenKhz() {
        val input = FloatArray(48_000) { 0.25f }
        val output = ChatAudioAttachmentTranscriber.resample(input, 48_000, 16_000)
        assertEquals(16_000, output.size)
        assertTrue(output.all { kotlin.math.abs(it - 0.25f) < 0.0001f })
    }

    @Test
    fun resamplingBoundsOutputToNinetySeconds() {
        // At 16 kHz, MAX_SAMPLES + 100 represents 90 seconds plus 100 samples.
        // Using equal rates isolates the output cap without allocating a 90-second 192 kHz buffer.
        val input = FloatArray(ChatAudioAttachmentTranscriber.MAX_SAMPLES + 100)
        val output = ChatAudioAttachmentTranscriber.resample(input, 16_000, 16_000)
        assertEquals(ChatAudioAttachmentTranscriber.MAX_SAMPLES, output.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun resamplingRejectsInvalidSampleRate() {
        ChatAudioAttachmentTranscriber.resample(floatArrayOf(0f), 0, 16_000)
    }
}
