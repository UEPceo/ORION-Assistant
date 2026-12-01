package com.orion.voicelab.attachments

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.orion.voicelab.asr.SpeechRecognitionEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/** Decodes bounded audio attachments locally and reuses the already-loaded Moonshine engine. */
object ChatAudioAttachmentTranscriber {
    const val TARGET_RATE = 16_000
    const val MAX_BYTES = 8L * 1024L * 1024L
    const val MAX_DURATION_MS = 90_000L
    const val MAX_SAMPLES = TARGET_RATE * 90
    private const val MAX_DECODED_SAMPLES = 4_320_000 // 18 MiB of Float PCM; supports 90 s at 48 kHz
    private const val TIMEOUT_US = 10_000L

    suspend fun transcribe(context: Context, uri: Uri, recognizer: SpeechRecognitionEngine): ChatAttachment =
        withContext(Dispatchers.IO) {
            var name = "audio"
            var size: Long? = null
            val resolver = context.contentResolver
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) {
                    val n = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = it.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0) name = it.getString(n).orEmpty().ifBlank { "audio" }
                    if (s >= 0 && !it.isNull(s)) size = it.getLong(s)
                }
            }
            val mime = resolver.getType(uri)?.lowercase() ?: "audio/*"
            if (size != null && size!! > MAX_BYTES) {
                return@withContext ChatAttachment(displayName = name, mimeType = mime, sizeBytes = size, note = "El audio supera el límite de 8 MB.")
            }
            val temp = File.createTempFile("orion-audio-", ".media", context.cacheDir)
            try {
                var copied = 0L
                val input = resolver.openInputStream(uri) ?: error("No se pudo abrir el audio.")
                input.use { source ->
                    temp.outputStream().use { target ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            copied += count
                            require(copied <= MAX_BYTES) { "El audio supera el límite de 8 MB." }
                            target.write(buffer, 0, count)
                        }
                    }
                }
                val job = currentCoroutineContext()[Job]
                val samples = decode(temp) { job?.isActive != false }
                require(samples.isNotEmpty()) { "No se encontró audio decodificable." }
                require(recognizer.isLoaded()) { "El modelo de voz de ORION no está cargado." }
                val result = recognizer.transcribe(samples, TARGET_RATE)
                ChatAttachment(
                    displayName = name,
                    mimeType = mime,
                    sizeBytes = size ?: copied,
                    extractedText = result.text.trim().take(12_000),
                    note = if (result.text.isBlank()) "No se detectó voz reconocible." else "Audio transcrito localmente."
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ChatAttachment(
                    displayName = name,
                    mimeType = mime,
                    sizeBytes = size,
                    note = "No se pudo transcribir el audio: " + error.message.orEmpty().take(180)
                )
            } finally {
                temp.delete()
            }
        }

    private fun decode(file: File, isActive: () -> Boolean): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                if (candidate.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    track = i
                    format = candidate
                    break
                }
            }
            require(track >= 0 && format != null) { "No se encontró una pista de audio." }
            val sourceRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            require(sourceRate in 8_000..192_000 && channels in 1..8) { "Audio con parámetros no compatibles." }
            if (format.containsKey(MediaFormat.KEY_DURATION)) {
                require(format.getLong(MediaFormat.KEY_DURATION) <= MAX_DURATION_MS * 1000L) {
                    "El audio supera los 90 segundos permitidos."
                }
            }
            extractor.selectTrack(track)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val mono = PcmBuffer(min(sourceRate * 10, MAX_SAMPLES), MAX_DECODED_SAMPLES)
            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false
            var idleCycles = 0
            val maxIdleCycles = 12_000
            var encoding = android.media.AudioFormat.ENCODING_PCM_16BIT
            var decodedRate = sourceRate
            var decodedChannels = channels
            while (!outputEnded) {
                if (!isActive()) throw CancellationException("Transcripción cancelada")
                if (!inputEnded) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index) ?: error("Búfer de audio no disponible.")
                        val count = extractor.readSampleData(buffer, 0)
                        if (count < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(index, 0, count, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                when (val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            decodedRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            require(decodedRate in 8_000..192_000) { "Frecuencia de audio decodificada no compatible." }
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            decodedChannels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            require(decodedChannels in 1..8) { "Número de canales decodificados no compatible." }
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            encoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        idleCycles++
                        check(idleCycles < maxIdleCycles) { "El códec de audio no terminó la decodificación." }
                    }
                    else -> if (index >= 0) {
                        idleCycles = 0
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null && info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            appendMono(mono, buffer.slice(), decodedChannels, encoding)
                            require(mono.size.toLong() * 1_000L / decodedRate <= MAX_DURATION_MS) {
                                "El audio supera los 90 segundos permitidos."
                            }
                        }
                        outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        codec.releaseOutputBuffer(index, false)
                    }
                }
            }
            return resample(mono.release(), decodedRate, TARGET_RATE)
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            try { codec?.release() } catch (_: Exception) { }
            extractor.release()
        }
    }

    private fun appendMono(target: PcmBuffer, bytes: ByteBuffer, channels: Int, encoding: Int) {
        bytes.order(ByteOrder.LITTLE_ENDIAN)
        val width = when (encoding) {
            android.media.AudioFormat.ENCODING_PCM_8BIT -> 1
            android.media.AudioFormat.ENCODING_PCM_16BIT -> 2
            android.media.AudioFormat.ENCODING_PCM_FLOAT, android.media.AudioFormat.ENCODING_PCM_32BIT -> 4
            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            else -> error("Codificación PCM del dispositivo no compatible.")
        }
        val frameSize = width * channels
        while (bytes.remaining() >= frameSize) {
            var sum = 0f
            repeat(channels) {
                sum += when (encoding) {
                    android.media.AudioFormat.ENCODING_PCM_8BIT -> ((bytes.get().toInt() and 255) - 128) / 128f
                    android.media.AudioFormat.ENCODING_PCM_16BIT -> bytes.short / 32768f
                    android.media.AudioFormat.ENCODING_PCM_FLOAT -> bytes.float.coerceIn(-1f, 1f)
                    android.media.AudioFormat.ENCODING_PCM_32BIT -> (bytes.int / 2_147_483_648.0).toFloat()
                    android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                        val b0 = bytes.get().toInt() and 255
                        val b1 = bytes.get().toInt() and 255
                        val b2 = bytes.get().toInt()
                        val value = (b2 shl 16) or (b1 shl 8) or b0
                        (if (value and 0x800000 != 0) value or -0x1000000 else value) / 8_388_608f
                    }
                    else -> 0f
                }
            }
            target.append((sum / channels).coerceIn(-1f, 1f))
        }
    }

    private class PcmBuffer(initialCapacity: Int, private val maxCapacity: Int) {
        private var values = FloatArray(initialCapacity.coerceAtLeast(1).coerceAtMost(maxCapacity))
        var size: Int = 0
            private set

        fun append(value: Float) {
            check(size < maxCapacity) {
                "El audio supera el límite seguro de memoria de decodificación. Prueba con un archivo de menor duración o frecuencia."
            }
            if (size == values.size) {
                val nextSize = min(maxCapacity, values.size * 2)
                values = values.copyOf(nextSize)
            }
            values[size++] = value
        }

        fun release(): FloatArray {
            val result = if (size == values.size) values else values.copyOf(size)
            values = FloatArray(0)
            size = 0
            return result
        }
    }

    internal fun resample(input: FloatArray, sourceRate: Int, targetRate: Int): FloatArray {
        require(sourceRate > 0 && targetRate > 0)
        if (input.isEmpty()) return FloatArray(0)
        if (sourceRate == targetRate) return input.copyOf(min(input.size, MAX_SAMPLES))
        val count = min(MAX_SAMPLES, (input.size.toLong() * targetRate / sourceRate).toInt().coerceAtLeast(1))
        return FloatArray(count) { i ->
            val position = i.toDouble() * sourceRate / targetRate
            val left = position.toInt().coerceIn(0, input.lastIndex)
            val right = min(left + 1, input.lastIndex)
            val fraction = (position - left).toFloat()
            input[left] * (1f - fraction) + input[right] * fraction
        }
    }
}
