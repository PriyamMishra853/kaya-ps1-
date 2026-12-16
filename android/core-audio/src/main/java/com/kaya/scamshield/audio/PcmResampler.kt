package com.kaya.scamshield.audio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin audio downmixer, linear resampler (to 16 kHz mono PCM), and WAV wrapper.
 * Used to convert arbitrary local voice recordings strictly in RAM with zero disk persistence.
 */
object PcmResampler {

    fun downmixToMono(interleavedSamples: ShortArray, channels: Int): ShortArray {
        if (interleavedSamples.isEmpty()) return ShortArray(0)
        if (channels <= 1) return interleavedSamples
        val frameCount = interleavedSamples.size / channels
        val mono = ShortArray(frameCount)
        for (i in 0 until frameCount) {
            var sum = 0L
            val base = i * channels
            for (c in 0 until channels) {
                sum += interleavedSamples[base + c].toLong()
            }
            mono[i] = (sum / channels).coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong()).toShort()
        }
        return mono
    }

    fun resampleTo16kMono(monoSamples: ShortArray, srcSampleRateHz: Int): ShortArray {
        if (monoSamples.isEmpty() || srcSampleRateHz <= 0) return ShortArray(0)
        if (srcSampleRateHz == AudioConstants.SAMPLE_RATE_HZ) return monoSamples

        val ratio = srcSampleRateHz.toDouble() / AudioConstants.SAMPLE_RATE_HZ.toDouble()
        val outLen = ((monoSamples.size.toDouble() / ratio).toInt()).coerceAtLeast(1)
        val out = ShortArray(outLen)
        val lastIdx = monoSamples.size - 1

        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, lastIdx)
            val idx1 = (idx0 + 1).coerceAtMost(lastIdx)
            val frac = srcPos - idx0
            val interpolated = monoSamples[idx0] * (1.0 - frac) + monoSamples[idx1] * frac
            out[i] = interpolated.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    fun encodeWav16kMono(mono16kSamples: ShortArray): ByteArray {
        val dataSize = mono16kSamples.size * 2
        val totalSize = 44 + dataSize
        val baos = ByteArrayOutputStream(totalSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM fmt chunk size
        header.putShort(1) // PCM format = 1
        header.putShort(1) // mono
        header.putInt(AudioConstants.SAMPLE_RATE_HZ)
        header.putInt(AudioConstants.SAMPLE_RATE_HZ * 2) // byte rate
        header.putShort(2) // block align
        header.putShort(16) // bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        baos.write(header.array())

        val sampleBuf = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (s in mono16kSamples) {
            sampleBuf.putShort(s)
        }
        baos.write(sampleBuf.array())
        return baos.toByteArray()
    }
}
