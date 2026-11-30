package com.orion.voicelab.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.sqrt

data class AudioCaptureCapabilities(
    val audioSourceName: String,
    val sampleRateHz: Int,
    val aecAvailable: Boolean,
    val aecActive: Boolean,
    val nsAvailable: Boolean,
    val nsActive: Boolean
)

interface VoiceInputController {
    val isRunning: Boolean
    val isMuted: Boolean
    fun setMuted(value: Boolean)
    fun start(listener: VoiceInputEngine.Listener): Boolean
    fun stop()
}

class VoiceInputEngine(
    private val sampleRate: Int = 16_000,
    private val windowSamples: Int = 512,
    private val useVoiceCommunicationSource: Boolean = true
) : VoiceInputController {
    interface Listener {
        fun onCaptureStarted(capabilities: AudioCaptureCapabilities)
        fun onAudioFrame(samples: FloatArray, rmsNormalized: Float)
        fun onError(message: String)
        fun onCaptureStopped()
    }

    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)

    override val isRunning: Boolean get() = running.get()
    override val isMuted: Boolean get() = muted.get()

    override fun setMuted(value: Boolean) {
        muted.set(value)
    }

    @SuppressLint("MissingPermission")
    override fun start(listener: Listener): Boolean {
        if (!running.compareAndSet(false, true)) return false

        thread(name = "OrionVoiceInput") {
            var audioRecord: AudioRecord? = null
            var aec: AcousticEchoCanceler? = null
            var ns: NoiseSuppressor? = null
            try {
                val minBuffer = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                check(minBuffer > 0) { "No se pudo obtener el búfer de audio" }

                val source = if (useVoiceCommunicationSource) {
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION
                } else {
                    MediaRecorder.AudioSource.VOICE_RECOGNITION
                }
                val sourceName = if (useVoiceCommunicationSource) {
                    "VOICE_COMMUNICATION"
                } else {
                    "VOICE_RECOGNITION"
                }

                audioRecord = AudioRecord(
                    source,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer * 2, windowSamples * 8)
                )
                check(audioRecord.state == AudioRecord.STATE_INITIALIZED) {
                    "No se pudo inicializar el micrófono"
                }

                val aecAvail = AcousticEchoCanceler.isAvailable()
                var aecActive = false
                if (useVoiceCommunicationSource && aecAvail) {
                    try {
                        aec = AcousticEchoCanceler.create(audioRecord.audioSessionId)
                        if (aec != null) {
                            val rc = aec.setEnabled(true)
                            aecActive = (rc == AudioEffect.SUCCESS) && aec.enabled
                        }
                    } catch (_: Exception) {
                        aecActive = false
                    }
                }

                val nsAvail = NoiseSuppressor.isAvailable()
                var nsActive = false
                if (useVoiceCommunicationSource && nsAvail) {
                    try {
                        ns = NoiseSuppressor.create(audioRecord.audioSessionId)
                        if (ns != null) {
                            val rc = ns.setEnabled(true)
                            nsActive = (rc == AudioEffect.SUCCESS) && ns.enabled
                        }
                    } catch (_: Exception) {
                        nsActive = false
                    }
                }

                if (!running.get()) return@thread
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                if (!running.get()) return@thread
                audioRecord.startRecording()
                if (!running.get()) return@thread
                listener.onCaptureStarted(
                    AudioCaptureCapabilities(
                        audioSourceName = sourceName,
                        sampleRateHz = sampleRate,
                        aecAvailable = aecAvail,
                        aecActive = aecActive,
                        nsAvailable = nsAvail,
                        nsActive = nsActive
                    )
                )

                val shortBuffer = ShortArray(windowSamples)
                val floatBuffer = FloatArray(windowSamples)
                val frameAccumulator = PcmShortFrameAccumulator(windowSamples)

                while (running.get()) {
                    val count = audioRecord.read(shortBuffer, 0, shortBuffer.size)
                    if (count < 0) error("Error de lectura del micrófono ($count)")
                    if (count == 0) continue

                    // AudioRecord may return partial reads. Silero expects stable 512-sample
                    // windows, and the barge-in gate measures time in those same 32 ms frames.
                    frameAccumulator.append(shortBuffer, count) { pcmFrame ->
                        val isMicMuted = muted.get()
                        var sumSq = 0.0
                        for (i in 0 until windowSamples) {
                            val sample = if (isMicMuted) 0f else pcmFrame[i] / 32768.0f
                            floatBuffer[i] = sample
                            sumSq += sample * sample
                        }
                        val normalized = if (isMicMuted) {
                            0f
                        } else {
                            (sqrt(sumSq / windowSamples).toFloat() * 4.5f).coerceIn(0f, 1f)
                        }
                        listener.onAudioFrame(floatBuffer, normalized)
                    }
                }
            } catch (e: SecurityException) {
                listener.onError("Permiso de micrófono requerido: ${e.message ?: "denegado"}")
            } catch (e: Exception) {
                listener.onError(e.message ?: "error de captura de audio")
            } finally {
                running.set(false)
                try { aec?.release() } catch (_: Exception) {}
                try { ns?.release() } catch (_: Exception) {}
                try { audioRecord?.stop() } catch (_: Exception) {}
                try { audioRecord?.release() } catch (_: Exception) {}
                listener.onCaptureStopped()
            }
        }
        return true
    }

    override fun stop() {
        running.set(false)
    }
}



/** Reassembles partial AudioRecord reads into fixed-size PCM frames. */
internal class PcmShortFrameAccumulator(private val frameSize: Int) {
    private val pending = ShortArray(frameSize)
    private var pendingCount = 0

    init {
        require(frameSize > 0)
    }

    fun append(input: ShortArray, count: Int, onFrame: (ShortArray) -> Unit) {
        require(count in 0..input.size)
        var sourceOffset = 0
        while (sourceOffset < count) {
            val copied = minOf(frameSize - pendingCount, count - sourceOffset)
            input.copyInto(
                destination = pending,
                destinationOffset = pendingCount,
                startIndex = sourceOffset,
                endIndex = sourceOffset + copied
            )
            pendingCount += copied
            sourceOffset += copied
            if (pendingCount == frameSize) {
                onFrame(pending.copyOf())
                pendingCount = 0
            }
        }
    }

    fun reset() {
        pendingCount = 0
    }
}
