package com.kaya.scamshield.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmRingBufferTest {

    @Test
    fun `wrap-around readLast returns exact chronological samples`() {
        val ring = PcmRingBuffer(capacity = 5)
        ring.write(shortArrayOf(1, 2, 3))
        ring.write(shortArrayOf(4, 5, 6, 7))

        assertEquals(7L, ring.totalWrittenSamples())
        assertArrayEquals(shortArrayOf(3, 4, 5, 6, 7), ring.readLast(5))
        assertArrayEquals(shortArrayOf(6, 7), ring.readLast(2))
    }

    @Test
    fun `readRange clamps evicted samples safely`() {
        val ring = PcmRingBuffer(capacity = 4)
        ring.write(shortArrayOf(10, 20, 30, 40, 50, 60))

        // Samples 0..1 were overwritten; earliest retained is index 2 (value 30)
        val range = ring.readRange(fromGlobalSampleIndex = 0L, count = 6)
        assertArrayEquals(shortArrayOf(30, 40, 50, 60), range)
    }

    @Test
    fun `wipe zeroes stored state for zero-retention privacy`() {
        val ring = PcmRingBuffer(capacity = 8)
        ring.write(shortArrayOf(100, 200, 300, 400))
        ring.wipe()

        assertEquals(0L, ring.totalWrittenSamples())
        assertEquals(0, ring.readLast(8).size)
    }
}
