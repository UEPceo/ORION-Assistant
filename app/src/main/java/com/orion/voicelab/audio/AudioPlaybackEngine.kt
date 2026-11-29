package com.orion.voicelab.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

private const val MAX_PCM_WRITE_CHUNK_SAMPLES = 2048
private const val AUDIO_DRAIN_POLL_MS = 5L
private const val AUDIO_DRAIN_TIMEOUT_MARGIN_MS = 2_000L

/**
 * Deterministic PCM write loop, separated from Android AudioTrack so partial writes,
 * cancellation and error returns can be regression-tested without physical audio.
 */
internal fun writePcmSamples(
    sampleCount: Int,
    isCancelled: () -> Boolean,
    write: (offset: Int, chunkSize: Int) -> Int
): Boolean {
    if (sampleCount < 0) return false
    if (sampleCount == 0) return !isCancelled()

    var offset = 0
    while (offset < sampleCount) {
        if (isCancelled()) return false
        val chunkSize = minOf(MAX_PCM_WRITE_CHUNK_SAMPLES, sampleCount - offset)
        val written = try {
            write(offset, chunkSize)
        } catch (_: Exception) {
            return false
        }
        if (written <= 0 || written > chunkSize) return false
        offset += written
    }
    return offset == sampleCount && !isCancelled()
}

interface AudioOutputSink {
    val isPlaying: Boolean
    fun setPlaybackStateListener(listener: ((Boolean) -> Unit)?)
    fun beginSession(sampleRate: Int)
    fun writeSamples(samples: FloatArray, sampleRate: Int): Boolean
    fun finishSessionGracefully()
    fun stopImmediately()
    fun release()
}

class AudioPlaybackEngine(
    onPlaybackStateChanged: ((Boolean) -> Unit)? = null
) : AudioOutputSink {

    private val lock = Any()
    private val cancelled = AtomicBoolean(false)
    private val playing = AtomicBoolean(false)

    @Volatile
    private var playbackStateListener: ((Boolean) -> Unit)? = onPlaybackStateChanged

    private var audioTrack: AudioTrack? = null
    private var currentSampleRate: Int = 0
    private var sessionFramesWritten: Long = 0L

    override val isPlaying: Boolean get() = playing.get()

    override fun setPlaybackStateListener(listener: ((Boolean) -> Unit)?) {
        playbackStateListener = listener
    }

    override fun beginSession(sampleRate: Int) {
        synchronized(lock) {
            cancelled.set(false)
            if (audioTrack != null && currentSampleRate == sampleRate) {
                try {
                    audioTrack?.pause()
                    audioTrack?.flush()
                    audioTrack?.play()
                    sessionFramesWritten = 0L
                    setPlayingState(true)
                    return
                } catch (_: Exception) {
                    releaseLocked()
                }
            } else {
                releaseLocked()
            }

            val rawMin = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT
            )
            val minBuf = if (rawMin <= 0) sampleRate else rawMin.coerceAtLeast(sampleRate / 2)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            try {
                track.play()
            } catch (error: Exception) {
                runCatching { track.release() }
                throw error
            }
            audioTrack = track
            currentSampleRate = sampleRate
            sessionFramesWritten = 0L
            setPlayingState(true)
        }
    }

    /**
     * Writes synthesized PCM float samples synchronously to AudioTrack.
     * Partial writes are retried; zero/negative/oversized results and exceptions fail
     * the chunk instead of silently reporting successful playback.
     */
    override fun writeSamples(samples: FloatArray, sampleRate: Int): Boolean {
        if (cancelled.get() || samples.isEmpty()) return !cancelled.get()

        val track = synchronized(lock) {
            if (cancelled.get()) return false
            if (audioTrack == null || currentSampleRate != sampleRate) {
                beginSession(sampleRate)
            }
            audioTrack
        } ?: return false

        // Soft clip to avoid distortion on speaker
        val safe = FloatArray(samples.size) { i -> samples[i].coerceIn(-0.98f, 0.98f) }
        return writePcmSamples(safe.size, { cancelled.get() }) { offset, chunk ->
            synchronized(lock) {
                if (cancelled.get() || audioTrack !== track || currentSampleRate != sampleRate) {
                    -1
                } else {
                    val written = track.write(safe, offset, chunk, AudioTrack.WRITE_BLOCKING)
                    if (written > 0) sessionFramesWritten += written
                    written
                }
            }
        }
    }

    /**
     * Waits for queued frames to reach the playback head before pausing and flushing.
     * This avoids truncating the final synthesized sentence by calling stop() as soon
     * as the TTS producer has finished writing into AudioTrack's buffer.
     */
    override fun finishSessionGracefully() {
        val track: AudioTrack?
        val framesToDrain: Long
        val sampleRate: Int
        synchronized(lock) {
            track = audioTrack
            framesToDrain = sessionFramesWritten
            sampleRate = currentSampleRate
        }

        if (track != null && sampleRate > 0 && framesToDrain > 0L && !cancelled.get()) {
            val estimatedAudioMs = framesToDrain * 1_000L / sampleRate
            val deadlineMs = SystemClock.elapsedRealtime() +
                estimatedAudioMs + AUDIO_DRAIN_TIMEOUT_MARGIN_MS
            while (!cancelled.get()) {
                val playedFrames = try {
                    track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
                } catch (_: Exception) {
                    break
                }
                if (playedFrames >= framesToDrain || SystemClock.elapsedRealtime() >= deadlineMs) break
                try {
                    Thread.sleep(AUDIO_DRAIN_POLL_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }

        synchronized(lock) {
            if (audioTrack === track) {
                if (!cancelled.get()) {
                    try {
                        audioTrack?.pause()
                    } catch (_: Exception) {
                    }
                    try {
                        audioTrack?.flush()
                    } catch (_: Exception) {
                    }
                }
                sessionFramesWritten = 0L
            }
            setPlayingState(false)
        }
    }

    override fun stopImmediately() {
        cancelled.set(true)
        setPlayingState(false)
        synchronized(lock) {
            cancelled.set(true)
            try {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.stop()
            } catch (_: Exception) {
            }
            sessionFramesWritten = 0L
        }
    }

    override fun release() {
        cancelled.set(true)
        setPlayingState(false)
        synchronized(lock) {
            cancelled.set(true)
            releaseLocked()
        }
    }

    private fun setPlayingState(active: Boolean) {
        val prev = playing.getAndSet(active)
        if (prev != active) {
            runCatching { playbackStateListener?.invoke(active) }
        }
    }

    private fun releaseLocked() {
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
        } catch (_: Exception) {
        }
        try {
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
        currentSampleRate = 0
        sessionFramesWritten = 0L
    }
}
