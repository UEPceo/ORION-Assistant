package com.orion.voicelab.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmShortFrameAccumulatorTest {
    @Test
    fun combinesPartialReadsIntoOneExactVadWindow() {
        val accumulator = PcmShortFrameAccumulator(frameSize = 4)
        val frames = mutableListOf<ShortArray>()
        accumulator.append(shortArrayOf(1, 2), 2) { frames += it }
        assertEquals(0, frames.size)
        accumulator.append(shortArrayOf(3, 4, 5), 3) { frames += it }
        assertEquals(1, frames.size)
        assertArrayEquals(shortArrayOf(1, 2, 3, 4), frames.single())
    }

    @Test
    fun emitsMultipleFramesAndRetainsTrailingPartialSamples() {
        val accumulator = PcmShortFrameAccumulator(frameSize = 3)
        val frames = mutableListOf<ShortArray>()
        accumulator.append(shortArrayOf(1, 2, 3, 4, 5), 5) { frames += it }
        assertEquals(1, frames.size)
        assertArrayEquals(shortArrayOf(1, 2, 3), frames[0])
        accumulator.append(shortArrayOf(6), 1) { frames += it }
        assertEquals(2, frames.size)
        assertArrayEquals(shortArrayOf(4, 5, 6), frames[1])
    }

    @Test
    fun resetDiscardsIncompleteFrame() {
        val accumulator = PcmShortFrameAccumulator(frameSize = 3)
        val frames = mutableListOf<ShortArray>()
        accumulator.append(shortArrayOf(1, 2), 2) { frames += it }
        accumulator.reset()
        accumulator.append(shortArrayOf(7, 8, 9), 3) { frames += it }
        assertEquals(1, frames.size)
        assertArrayEquals(shortArrayOf(7, 8, 9), frames.single())
    }
}
