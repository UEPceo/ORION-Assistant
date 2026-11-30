package com.orion.voicelab.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream

class WavPcmDecoderTest {
    @Test
    fun decodesMonoPcm16WaveIntoNormalizedFloatSamples() {
        val wav = pcm16Wave(sampleRate = 16_000, channels = 1, samples = shortArrayOf(0, 16_384, -16_384, 32_767))
        val decoded = WavPcmDecoder.decode(wav)
        assertEquals(16_000, decoded.sampleRate)
        assertEquals(4, decoded.samples.size)
        assertEquals(0f, decoded.samples[0], 0.0001f)
        assertEquals(0.5f, decoded.samples[1], 0.0001f)
        assertEquals(-0.5f, decoded.samples[2], 0.0001f)
        assertEquals(32_767f / 32_768f, decoded.samples[3], 0.0001f)
    }

    @Test
    fun downmixesStereoPcm16WaveToMono() {
        val wav = pcm16Wave(sampleRate = 24_000, channels = 2, samples = shortArrayOf(16_384, -16_384, 8_192, 8_192))
        val decoded = WavPcmDecoder.decode(wav)
        assertEquals(24_000, decoded.sampleRate)
        assertEquals(2, decoded.samples.size)
        assertEquals(0f, decoded.samples[0], 0.0001f)
        assertEquals(0.25f, decoded.samples[1], 0.0001f)
    }

    @Test
    fun rejectsNonWaveAndTruncatedWaveData() {
        assertThrows(IllegalArgumentException::class.java) {
            WavPcmDecoder.decode(byteArrayOf(1, 2, 3, 4))
        }
        val truncated = pcm16Wave(16_000, 1, shortArrayOf(1)).copyOf(45)
        assertThrows(IllegalArgumentException::class.java) {
            WavPcmDecoder.decode(truncated)
        }
    }


    @Test
    fun rejectsDataChunkEndingMidSample() {
        val valid = pcm16Wave(16_000, 1, shortArrayOf(1))
        val malformed = valid.copyOf(valid.size + 1)
        malformed[4] = (malformed[4].toInt() + 1).toByte()
        malformed[40] = 3
        assertThrows(IllegalArgumentException::class.java) {
            WavPcmDecoder.decode(malformed)
        }
    }

    @Test
    fun rejectsInconsistentBlockAlignment() {
        val malformed = pcm16Wave(16_000, 1, shortArrayOf(1))
        malformed[32] = 4
        malformed[33] = 0
        assertThrows(IllegalArgumentException::class.java) {
            WavPcmDecoder.decode(malformed)
        }
    }

    @Test
    fun rejectsTruncatedOddSizedChunkPadding() {
        val valid = pcm16Wave(16_000, 1, shortArrayOf(1))
        val malformed = valid.copyOf(valid.size - 1)
        malformed[4] = (malformed[4].toInt() - 1).toByte()
        assertThrows(IllegalArgumentException::class.java) {
            WavPcmDecoder.decode(malformed)
        }
    }

    private fun pcm16Wave(sampleRate: Int, channels: Int, samples: ShortArray): ByteArray {
        val data = ByteArrayOutputStream()
        samples.forEach { value ->
            data.write(value.toInt() and 0xff)
            data.write((value.toInt() shr 8) and 0xff)
        }
        val payload = data.toByteArray()
        val out = ByteArrayOutputStream()
        fun ascii(value: String) = out.write(value.toByteArray(Charsets.US_ASCII))
        fun u16(value: Int) {
            out.write(value and 0xff)
            out.write((value shr 8) and 0xff)
        }
        fun u32(value: Int) {
            out.write(value and 0xff)
            out.write((value shr 8) and 0xff)
            out.write((value shr 16) and 0xff)
            out.write((value shr 24) and 0xff)
        }
        ascii("RIFF")
        u32(36 + payload.size)
        ascii("WAVE")
        ascii("fmt ")
        u32(16)
        u16(1)
        u16(channels)
        u32(sampleRate)
        u32(sampleRate * channels * 2)
        u16(channels * 2)
        u16(16)
        ascii("data")
        u32(payload.size)
        out.write(payload)
        return out.toByteArray()
    }
}
