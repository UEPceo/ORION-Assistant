package com.orion.voicelab.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPlaybackEngineTest {

    @Test
    fun drainCountsFramesRelativeToSessionStart() {
        assertEquals(300L, playbackFramesSince(100L, 400L))
    }

    @Test
    fun relativePlaybackHeadCalculationHandlesUnsignedWraparound() {
        assertEquals(48L, playbackFramesSince(0xFFFF_FFF0L, 0x20L))
    }

    @Test
    fun emptyPcmIsSuccessfulWithoutCallingWriter() {
        var calls = 0

        assertTrue(writePcmSamples(0, { false }) { _, _ ->
            calls++
            1
        })
        assertEquals(0, calls)
    }

    @Test
    fun negativeSampleCountIsRejected() {
        assertFalse(writePcmSamples(-1, { false }) { _, _ -> 1 })
    }

    @Test
    fun writesLargePcmInBoundedChunksAndCompletes() {
        val chunks = mutableListOf<Pair<Int, Int>>()

        val result = writePcmSamples(5_000, { false }) { offset, size ->
            chunks += offset to size
            size
        }

        assertTrue(result)
        assertEquals(listOf(0 to 2_048, 2_048 to 2_048, 4_096 to 904), chunks)
    }

    @Test
    fun retriesPartialWritesUntilEverySampleIsAccepted() {
        val offsets = mutableListOf<Int>()
        var writtenSamples = 0

        val result = writePcmSamples(4_000, { false }) { offset, size ->
            offsets += offset
            val accepted = minOf(size, 777)
            writtenSamples += accepted
            accepted
        }

        assertTrue(result)
        assertEquals(4_000, writtenSamples)
        assertEquals(listOf(0, 777, 1_554, 2_331, 3_108, 3_885), offsets)
    }

    @Test
    fun zeroWriteIsFailureRatherThanSuccessfulTruncation() {
        assertFalse(writePcmSamples(10, { false }) { _, _ -> 0 })
    }

    @Test
    fun negativeAudioTrackErrorIsFailure() {
        assertFalse(writePcmSamples(10, { false }) { _, _ -> -6 })
    }

    @Test
    fun oversizedWriteResultIsRejected() {
        assertFalse(writePcmSamples(10, { false }) { _, size -> size + 1 })
    }

    @Test
    fun writerExceptionIsFailure() {
        assertFalse(writePcmSamples(10, { false }) { _, _ ->
            throw IllegalStateException("AudioTrack released")
        })
    }

    @Test
    fun cancellationBeforeFirstChunkDoesNotCallWriter() {
        var calls = 0

        assertFalse(writePcmSamples(100, { true }) { _, _ ->
            calls++
            100
        })
        assertEquals(0, calls)
    }

    @Test
    fun cancellationBetweenChunksStopsWriting() {
        var cancelled = false
        var calls = 0

        val result = writePcmSamples(5_000, { cancelled }) { _, size ->
            calls++
            cancelled = true
            size
        }

        assertFalse(result)
        assertEquals(1, calls)
    }
    @Test
    fun drainWaitsUntilPlaybackHeadReachesTarget() {
        var now = 0L
        var head = 0L
        val drained = awaitPlaybackDrain(
            targetFrames = 100L,
            timeoutMs = 100L,
            shouldContinue = { true },
            playbackHeadFrames = { head.also { head += 25L } },
            elapsedRealtimeMs = { now },
            sleep = { delay -> now += delay; true }
        )
        assertTrue(drained)
        assertTrue(head >= 100L)
    }

    @Test
    fun drainStopsAtTimeoutWithoutPretendingItCompleted() {
        var now = 0L
        val drained = awaitPlaybackDrain(
            targetFrames = 100L,
            timeoutMs = 10L,
            shouldContinue = { true },
            playbackHeadFrames = { 0L },
            elapsedRealtimeMs = { now },
            sleep = { delay -> now += delay; true }
        )
        assertFalse(drained)
        assertEquals(10L, now)
    }

    @Test
    fun drainStopsWhenSessionIsCancelled() {
        var active = true
        var now = 0L
        val drained = awaitPlaybackDrain(
            targetFrames = 100L,
            timeoutMs = 100L,
            shouldContinue = { active },
            playbackHeadFrames = { 0L },
            elapsedRealtimeMs = { now },
            sleep = { delay -> now += delay; active = false; true }
        )
        assertFalse(drained)
    }

    @Test
    fun staleDrainStopsWhenPlaybackSessionGenerationChanges() {
        var generation = 7L
        var now = 0L
        val capturedGeneration = generation
        val drained = awaitPlaybackDrain(
            targetFrames = 100L,
            timeoutMs = 100L,
            shouldContinue = { generation == capturedGeneration },
            playbackHeadFrames = { 0L },
            elapsedRealtimeMs = { now },
            sleep = { delay -> now += delay; generation = 8L; true }
        )
        assertFalse(drained)
    }

    @Test
    fun playbackHeadReadFailureFailsDrainSafely() {
        var now = 0L
        val drained = awaitPlaybackDrain(
            targetFrames = 100L,
            timeoutMs = 100L,
            shouldContinue = { true },
            playbackHeadFrames = { throw IllegalStateException("track unavailable") },
            elapsedRealtimeMs = { now },
            sleep = { delay -> now += delay; true }
        )
        assertFalse(drained)
        assertEquals(0L, now)
    }

    @Test
    fun interruptedDrainStopsAndPreservesInterruptSignal() {
        var now = 0L
        val drained = awaitPlaybackDrain(
            targetFrames = 100L,
            timeoutMs = 100L,
            shouldContinue = { true },
            playbackHeadFrames = { 0L },
            elapsedRealtimeMs = { now },
            sleep = { Thread.currentThread().interrupt(); false }
        )
        assertFalse(drained)
        assertTrue(Thread.currentThread().isInterrupted)
        Thread.interrupted() // clear the test thread's interrupt flag
    }


    @Test
    fun zeroFrameDrainCompletesImmediatelyWithoutPolling() {
        var calls = 0
        assertTrue(
            awaitPlaybackDrain(
                targetFrames = 0L,
                timeoutMs = 0L,
                shouldContinue = { calls++; true },
                playbackHeadFrames = { calls++; 0L },
                elapsedRealtimeMs = { calls++; 0L },
                sleep = { calls++; true }
            )
        )
        assertEquals(0, calls)
    }


    @Test
    fun negativeDrainTimeoutIsClampedToImmediateDeadline() {
        var sleeps = 0
        assertFalse(
            awaitPlaybackDrain(
                targetFrames = 1L,
                timeoutMs = -10L,
                shouldContinue = { true },
                playbackHeadFrames = { 0L },
                elapsedRealtimeMs = { 5L },
                sleep = { sleeps++; true }
            )
        )
        assertEquals(0, sleeps)
    }


    @Test
    fun drainCompletesImmediatelyWhenPlaybackHeadAlreadyReachedTarget() {
        var sleeps = 0
        assertTrue(
            awaitPlaybackDrain(
                targetFrames = 50L,
                timeoutMs = 10L,
                shouldContinue = { true },
                playbackHeadFrames = { 50L },
                elapsedRealtimeMs = { 0L },
                sleep = { sleeps++; true }
            )
        )
        assertEquals(0, sleeps)
    }


    @Test
    fun playbackEnvelopeMeasuresOnlyAcceptedPcmRange() {
        val samples = floatArrayOf(0f, 0.1f, 0.1f, 0.1f, 0f)
        assertEquals(0.45f, normalizedPcmRms(samples, offset = 1, count = 3), 0.0001f)
    }

    @Test
    fun playbackEnvelopeIsSilentForZeroSamplesAndClampedForLoudAudio() {
        assertEquals(0f, normalizedPcmRms(floatArrayOf(0f, 0f)), 0f)
        assertEquals(1f, normalizedPcmRms(floatArrayOf(1f, -1f)), 0f)
    }

    @Test
    fun playbackEnvelopeRejectsInvalidRanges() {
        val samples = floatArrayOf(0.2f, 0.4f)
        assertEquals(0f, normalizedPcmRms(samples, offset = -1, count = 1), 0f)
        assertEquals(0f, normalizedPcmRms(samples, offset = 1, count = 2), 0f)
        assertEquals(0f, normalizedPcmRms(samples, offset = 0, count = 0), 0f)
    }

}
