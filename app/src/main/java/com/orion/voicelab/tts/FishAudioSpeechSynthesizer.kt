package com.orion.voicelab.tts

import android.content.Context
import android.os.SystemClock
import com.orion.voicelab.data.VoiceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/** Fish Audio TTS for the Rajoy voice, retaining the existing local engine for all other voices. */
class FishAudioSpeechSynthesizer(
    private val context: Context,
    private val local: LocalSpeechSynthesizer
) : LocalSpeechSynthesizer {
    companion object {
        const val RAJOY_VOICE_ID = "fish_mariano_rajoy"
        const val FISH_REFERENCE_ID = "b173a4d0a7514a57b6b6081b193f31a4"
        private const val ENDPOINT = "https://api.fish.audio/v1/tts"
        private const val API_MODEL = "s2.1-pro-free"
        private const val MAX_RESPONSE_BYTES = 20 * 1024 * 1024
        private val RAJOY_PROFILE = VoiceProfile(
            id = RAJOY_VOICE_ID,
            displayName = "Mariano Rajoy · Fish Audio",
            speakerId = 0,
            description = "Voz comunitaria de Fish Audio · requiere Internet y API key.",
            modelDirectoryName = "fish-audio",
            modelFileName = "remote",
            isInstalled = true
        )
    }

    private val cancellationEpoch = AtomicLong(0L)
    @Volatile private var currentConnection: HttpURLConnection? = null
    @Volatile private var currentVoice: VoiceProfile = local.selectedVoice()

    override val engineDisplayName: String
        get() = if (currentVoice.id == RAJOY_VOICE_ID) "Fish Audio S2.1 Pro Free + sherpa-onnx" else local.engineDisplayName
    override val engineLicense: String
        get() = if (currentVoice.id == RAJOY_VOICE_ID) "Fish Audio API (servicio externo) · fallback local " + local.engineLicense else local.engineLicense

    override fun availableVoices(): List<VoiceProfile> = local.availableVoices() + RAJOY_PROFILE
    override fun selectedVoice(): VoiceProfile = currentVoice

    override fun selectVoice(voiceId: String) {
        if (voiceId == RAJOY_VOICE_ID) currentVoice = RAJOY_PROFILE
        else {
            local.selectVoice(voiceId)
            currentVoice = local.selectedVoice()
        }
    }

    // The remote Rajoy profile is not a local model. Loading it must not allocate
    // Sherpa VITS RAM or trigger the local TTS model's memory admission guard.
    override fun isModelInstalled(): Boolean = if (currentVoice.id == RAJOY_VOICE_ID) true else local.isModelInstalled()
    override fun isLoaded(): Boolean = local.isLoaded()
    override fun modelSizeMb(): Long = if (currentVoice.id == RAJOY_VOICE_ID) 0L else local.modelSizeMb()
    override suspend fun load(): Long = if (currentVoice.id == RAJOY_VOICE_ID) 0L else local.load()

    override suspend fun synthesize(
        text: String,
        onChunk: (samples: FloatArray, sampleRate: Int) -> Boolean
    ): SynthesisResult {
        if (currentVoice.id != RAJOY_VOICE_ID) return local.synthesize(text, onChunk)
        val apiKey = FishAudioCredentialStore.read(context).getOrElse { "" }
        if (apiKey.isBlank()) {
            // Missing credentials should degrade to a local voice rather than silence.
            return synthesizeLocalFallback(text, onChunk)
        }
        val epoch = cancellationEpoch.get()
        return try {
            synthesizeRemote(text, apiKey, epoch, onChunk)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (remoteError: Exception) {
            if (cancellationEpoch.get() != epoch) throw CancellationException("Síntesis Fish Audio cancelada.")
            // Do not lose the assistant's spoken response if the external provider is unavailable.
            synthesizeLocalFallback(text, onChunk)
        }
    }

    private suspend fun synthesizeLocalFallback(
        text: String,
        onChunk: (samples: FloatArray, sampleRate: Int) -> Boolean
    ): SynthesisResult {
        if (!local.isLoaded()) local.load()
        return local.synthesize(text, onChunk)
    }

    private suspend fun synthesizeRemote(
        text: String,
        apiKey: String,
        epoch: Long,
        onChunk: (FloatArray, Int) -> Boolean
    ): SynthesisResult = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "No hay texto para sintetizar." }
        val startedAt = SystemClock.elapsedRealtime()
        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer " + apiKey)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "audio/wav")
            setRequestProperty("model", API_MODEL)
        }
        currentConnection = connection
        try {
            val requestBody = "{\"text\":" + jsonString(cleanText) +
                ",\"reference_id\":\"" + FISH_REFERENCE_ID + "\",\"format\":\"wav\",\"sample_rate\":24000,\"language\":\"es\",\"latency\":\"balanced\"}"
            connection.outputStream.use { it.write(requestBody.toByteArray(Charsets.UTF_8)) }
            coroutineContext.ensureActive()
            if (cancellationEpoch.get() != epoch) throw CancellationException("Síntesis Fish Audio cancelada.")
            val status = connection.responseCode
            if (status !in 200..299) throw IllegalStateException("Fish Audio respondió HTTP " + status)
            val audio = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8_192)
                while (true) {
                    coroutineContext.ensureActive()
                    if (cancellationEpoch.get() != epoch) throw CancellationException("Síntesis Fish Audio cancelada.")
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(audio.size() + count <= MAX_RESPONSE_BYTES) {
                        "La respuesta de Fish Audio supera el límite de seguridad."
                    }
                    audio.write(buffer, 0, count)
                }
            }
            val wav = WavPcmDecoder.decode(audio.toByteArray())
            var deliveredSamples = 0L
            var offset = 0
            while (offset < wav.samples.size) {
                coroutineContext.ensureActive()
                if (cancellationEpoch.get() != epoch) throw CancellationException("Síntesis Fish Audio cancelada.")
                val end = minOf(offset + 4_096, wav.samples.size)
                if (!onChunk(wav.samples.copyOfRange(offset, end), wav.sampleRate)) break
                deliveredSamples += end - offset
                offset = end
            }
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            SynthesisResult(
                synthMs = elapsed,
                audioDurationMs = if (wav.sampleRate > 0) deliveredSamples * 1_000L / wav.sampleRate else 0L
            )
        } finally {
            if (currentConnection === connection) currentConnection = null
            connection.disconnect()
        }
    }

    override fun cancel() {
        cancellationEpoch.incrementAndGet()
        currentConnection?.disconnect()
        local.cancel()
    }

    override fun unload() = local.unload()
}

internal object WavPcmDecoder {
    data class DecodedAudio(val samples: FloatArray, val sampleRate: Int)

    fun decode(bytes: ByteArray): DecodedAudio {
        require(bytes.size >= 44 && ascii(bytes, 0, 4) == "RIFF" && ascii(bytes, 8, 4) == "WAVE") {
            "Fish Audio no devolvió un WAV válido."
        }
        val riffSize = uint32(bytes, 4)
        val riffEndLong = riffSize + 8L
        require(riffSize >= 4L && riffEndLong <= bytes.size.toLong()) {
            "El tamaño declarado del contenedor WAV no es válido."
        }
        val riffEnd = riffEndLong.toInt()
        var offset = 12
        var format = -1
        var channels = 0
        var sampleRate = 0
        var byteRate = 0L
        var blockAlign = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0
        while (offset < riffEnd) {
            require(offset + 8 <= riffEnd) { "Cabecera de bloque WAV truncada." }
            val id = ascii(bytes, offset, 4)
            val sizeLong = uint32(bytes, offset + 4)
            require(sizeLong <= Int.MAX_VALUE) { "Bloque WAV demasiado grande." }
            val size = sizeLong.toInt()
            val body = offset + 8
            val paddedEnd = body.toLong() + size + (size and 1)
            require(paddedEnd <= riffEnd.toLong()) { "El WAV contiene un bloque truncado." }
            when (id) {
                "fmt " -> {
                    require(size >= 16) { "Cabecera WAV incompleta." }
                    format = uint16(bytes, body)
                    channels = uint16(bytes, body + 2)
                    sampleRate = uint32(bytes, body + 4).toInt()
                    byteRate = uint32(bytes, body + 8)
                    blockAlign = uint16(bytes, body + 12)
                    bitsPerSample = uint16(bytes, body + 14)
                }
                "data" -> {
                    dataOffset = body
                    dataSize = size
                }
            }
            offset = paddedEnd.toInt()
        }
        require(offset == riffEnd) { "El contenedor WAV termina en una posición no válida." }
        require(format == 1 || format == 3) { "Formato WAV no compatible." }
        require(channels in 1..2 && sampleRate in 8_000..96_000) { "Parámetros WAV no compatibles." }
        require((format == 1 && bitsPerSample in setOf(16, 24, 32)) ||
            (format == 3 && bitsPerSample == 32)) { "Profundidad WAV no compatible." }
        require(dataOffset >= 0 && dataSize > 0) { "El WAV no contiene audio." }
        val bytesPerSample = bitsPerSample / 8
        val frameBytes = bytesPerSample * channels
        require(blockAlign == frameBytes && byteRate == sampleRate.toLong() * frameBytes) {
            "La cabecera WAV declara una alineación o tasa de bytes incoherente."
        }
        require(dataSize % frameBytes == 0) { "El bloque de audio termina a mitad de una muestra." }
        val frameCount = dataSize / frameBytes
        require(frameCount in 1..(sampleRate * 180)) { "Duración WAV fuera del límite permitido." }
        val samples = FloatArray(frameCount)
        var source = dataOffset
        for (frame in 0 until frameCount) {
            var mixed = 0f
            repeat(channels) {
                val value = when {
                    format == 3 -> java.lang.Float.intBitsToFloat(uint32(bytes, source).toInt())
                    bitsPerSample == 16 -> signed16(bytes, source) / 32768f
                    bitsPerSample == 24 -> signed24(bytes, source) / 8_388_608f
                    else -> signed32(bytes, source) / 2_147_483_648f
                }
                mixed += if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f
                source += bytesPerSample
            }
            samples[frame] = (mixed / channels).coerceIn(-1f, 1f)
        }
        return DecodedAudio(samples, sampleRate)
    }

    private fun ascii(b: ByteArray, o: Int, n: Int) = String(b, o, n, Charsets.US_ASCII)
    private fun uint16(b: ByteArray, o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8)
    private fun uint32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 255) or ((b[o + 1].toLong() and 255) shl 8) or
            ((b[o + 2].toLong() and 255) shl 16) or ((b[o + 3].toLong() and 255) shl 24)
    private fun signed16(b: ByteArray, o: Int): Int = uint16(b, o).let { if (it >= 0x8000) it - 0x10000 else it }
    private fun signed24(b: ByteArray, o: Int): Int {
        val v = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16)
        return if (v and 0x800000 != 0) v or -0x1000000 else v
    }
    private fun signed32(b: ByteArray, o: Int): Int = uint32(b, o).toInt()
}

private fun jsonString(value: String): String = buildString(value.length + 2) {
    append('"')
    value.forEach { ch ->
        when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
        }
    }
    append('"')
}
