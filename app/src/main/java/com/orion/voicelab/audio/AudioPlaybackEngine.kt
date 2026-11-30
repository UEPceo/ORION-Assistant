package com.orion.voicelab.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val MAX_PCM_WRITE_CHUNK_SAMPLES = 2048
private const val AUDIO_DRAIN_POLL_MS = 5L
private const val AUDIO_DRAIN_TIMEOUT_MARGIN_MS = 2_000L
private const val PLAYBACK_HEAD_MASK = 0xFFFF_FFFFL

/** RMS envelope normalized for a compact voice-activity visualization. */
internal fun normalizedPcmRms(samples: FloatArray, offset: Int = 0, count: Int = samples.size - offset): Float {
    if (offset < 0 || count <= 0 || offset + count > samples.size) return 0f
    var sumSquares = 0.0
    for (index in offset until offset + count) {
        val sample = samples[index].toDouble()
        sumSquares += sample * sample
    }
    return ((kotlin.math.sqrt(sumSquares / count) * 4.5).toFloat()).coerceIn(0f, 1f)
}

internal fun playbackFramesSince(startFrames: Long, currentFrames: Long): Long =
    (currentFrames - startFrames) and PLAYBACK_HEAD_MASK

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

/**
 * Polls a playback-head counter with a deterministic timeout/cancellation contract.
 * Returns true only if all target frames were consumed before the deadline.
 */
internal fun awaitPlaybackDrain(
    targetFrames: Long,
    timeoutMs: Long,
    shouldContinue: () -> Boolean,
    playbackHeadFrames: () -> Long,
    elapsedRealtimeMs: () -> Long,
    sleep: (Long) -> Boolean
): Boolean {
    if (targetFrames <= 0L) return true
    val deadline = elapsedRealtimeMs() + timeoutMs.coerceAtLeast(0L)
    while (shouldContinue()) {
        val played = try { playbackHeadFrames() } catch (_: Exception) { return false }
        if (played >= targetFrames) return true
        if (elapsedRealtimeMs() >= deadline) return false
        if (!sleep(AUDIO_DRAIN_POLL_MS)) return false
    }
    return false
}

interface AudioOutputSink {
    val isPlaying: Boolean
    fun setPlaybackStateListener(listener: ((Boolean) -> Unit)?)
    fun setPlaybackLevelListener(listener: ((Float) -> Unit)?) {}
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
    private val sessionGeneration = AtomicLong(0L)

    @Volatile
    private var playbackStateListener: ((Boolean) -> Unit)? = onPlaybackStateChanged

    @Volatile
    private var playbackLevelListener: ((Float) -> Unit)? = null

    private var audioTrack: AudioTrack? = null
    private var currentSampleRate: Int = 0
    private var sessionFramesWritten: Long = 0L
    private var sessionPlaybackHeadStart: Long = 0L

    override val isPlaying: Boolean get() = playing.get()

    override fun setPlaybackStateListener(listener: ((Boolean) -> Unit)?) {
        playbackStateListener = listener
    }

    override fun setPlaybackLevelListener(listener: ((Float) -> Unit)?) {
        playbackLevelListener = listener
    }

    override fun beginSession(sampleRate: Int) {
        synchronized(lock) {
            sessionGeneration.incrementAndGet()
            cancelled.set(false)
            if (audioTrack != null && currentSampleRate == sampleRate) {
                try {
                    audioTrack?.pause()
                    audioTrack?.flush()
                    audioTrack?.play()
                    sessionFramesWritten = 0L
                    sessionPlaybackHeadStart = audioTrack?.playbackHeadPosition?.toLong()?.and(PLAYBACK_HEAD_MASK) ?: 0L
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
            sessionPlaybackHeadStart = track.playbackHeadPosition.toLong() and PLAYBACK_HEAD_MASK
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
            val written = synchronized(lock) {
                if (cancelled.get() || audioTrack !== track || currentSampleRate != sampleRate) {
                    -1
                } else {
                    val accepted = track.write(safe, offset, chunk, AudioTrack.WRITE_BLOCKING)
                    if (accepted > 0) sessionFramesWritten += accepted
                    accepted
                }
            }
            if (written > 0) {
                // Report only samples accepted by AudioTrack; never block PCM delivery on UI work.
                runCatching { playbackLevelListener?.invoke(normalizedPcmRms(safe, offset, written)) }
            }
            written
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
        val generation: Long
        val generationPlaybackHeadStart: Long
        synchronized(lock) {
            track = audioTrack
            framesToDrain = sessionFramesWritten
            sampleRate = currentSampleRate
            generation = sessionGeneration.get()
            generationPlaybackHeadStart = sessionPlaybackHeadStart
        }

        if (track != null && sampleRate > 0 && framesToDrain > 0L) {
            val estimatedAudioMs = framesToDrain * 1_000L / sampleRate
            awaitPlaybackDrain(
                targetFrames = framesToDrain,
                timeoutMs = estimatedAudioMs + AUDIO_DRAIN_TIMEOUT_MARGIN_MS,
                shouldContinue = { !cancelled.get() && sessionGeneration.get() == generation },
                playbackHeadFrames = {
                    playbackFramesSince(
                        generationPlaybackHeadStart,
                        track.playbackHeadPosition.toLong() and PLAYBACK_HEAD_MASK
                    )
                },
                elapsedRealtimeMs = SystemClock::elapsedRealtime,
                sleep = { delayMs ->
                    try {
                        Thread.sleep(delayMs)
                        true
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        false
                    }
                }
            )
        }

        synchronized(lock) {
            // A new session may begin while the previous session is draining. Its
            // generation/track must not be paused or flushed by this stale finisher.
            if (audioTrack === track && sessionGeneration.get() == generation) {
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
                setPlayingState(false)
            }
        }
    }

    override fun stopImmediately() {
        synchronized(lock) {
            sessionGeneration.incrementAndGet()
            cancelled.set(true)
            setPlayingState(false)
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
        synchronized(lock) {
            sessionGeneration.incrementAndGet()
            cancelled.set(true)
            setPlayingState(false)
            releaseLocked()
        }
    }

    private fun setPlayingState(active: Boolean) {
        val prev = playing.getAndSet(active)
        if (!active) runCatching { playbackLevelListener?.invoke(0f) }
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
