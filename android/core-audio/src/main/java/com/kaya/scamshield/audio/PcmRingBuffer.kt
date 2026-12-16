package com.kaya.scamshield.audio

/**
 * Thread-safe bounded circular PCM buffer supporting zero-retention wipe on call termination.
 */
class PcmRingBuffer(
    val capacity: Int = AudioConstants.RING_BUFFER_CAPACITY
) {
    private val buffer = ShortArray(capacity)
    private val lock = Any()
    private var totalWritten: Long = 0L

    fun write(samples: ShortArray) {
        if (samples.isEmpty()) return
        synchronized(lock) {
            for (sample in samples) {
                val idx = (totalWritten % capacity).toInt()
                buffer[idx] = sample
                totalWritten++
            }
        }
    }

    fun totalWrittenSamples(): Long = synchronized(lock) { totalWritten }

    /**
     * Reads up to [requestedCount] most recent samples in chronological order.
     */
    fun readLast(requestedCount: Int): ShortArray {
        if (requestedCount <= 0) return ShortArray(0)
        synchronized(lock) {
            val available = minOf(totalWritten, capacity.toLong()).toInt()
            val count = minOf(requestedCount, available)
            if (count == 0) return ShortArray(0)

            val out = ShortArray(count)
            val startGlobal = totalWritten - count
            for (i in 0 until count) {
                val idx = ((startGlobal + i) % capacity).toInt()
                out[i] = buffer[idx]
            }
            return out
        }
    }

    /**
     * Reads [count] samples starting from [fromGlobalSampleIndex] if still retained in the ring.
     */
    fun readRange(fromGlobalSampleIndex: Long, count: Int): ShortArray {
        if (count <= 0) return ShortArray(0)
        synchronized(lock) {
            val earliestRetained = maxOf(0L, totalWritten - capacity)
            val clampedStart = maxOf(fromGlobalSampleIndex, earliestRetained)
            val available = (totalWritten - clampedStart).toInt().coerceAtLeast(0)
            val toRead = minOf(count, available)
            if (toRead == 0) return ShortArray(0)

            val out = ShortArray(toRead)
            for (i in 0 until toRead) {
                val idx = ((clampedStart + i) % capacity).toInt()
                out[i] = buffer[idx]
            }
            return out
        }
    }

    /**
     * Explicitly zeroes out all stored audio samples to enforce zero-retention privacy.
     */
    fun wipe() {
        synchronized(lock) {
            buffer.fill(0)
            totalWritten = 0L
        }
    }
}
