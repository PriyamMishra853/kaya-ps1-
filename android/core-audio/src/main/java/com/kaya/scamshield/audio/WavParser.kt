package com.kaya.scamshield.audio

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin 16 kHz / 16-bit / mono PCM WAV parser that safely skips metadata chunks.
 */
object WavParser {
    data class ParsedWav(
        val sampleRateHz: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val pcmSamples: ShortArray
    )

    fun parse(inputStream: InputStream): ParsedWav {
        val bytes = inputStream.readBytes()
        require(bytes.size >= 44) { "WAV stream too short (${bytes.size} bytes)" }

        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = readFourCc(bb)
        require(riff == "RIFF") { "Expected RIFF header, found $riff" }
        bb.int // chunk size
        val wave = readFourCc(bb)
        require(wave == "WAVE") { "Expected WAVE format, found $wave" }

        var sampleRate = 0
        var channels = 0
        var bitsPerSample = 0
        var dataBytes: ByteArray? = null

        while (bb.remaining() >= 8) {
            val chunkId = readFourCc(bb)
            val chunkSize = bb.int
            require(chunkSize >= 0 && chunkSize <= bb.remaining()) {
                "Invalid chunk size $chunkSize for chunk $chunkId"
            }

            when (chunkId) {
                "fmt " -> {
                    require(chunkSize >= 16) { "Invalid fmt chunk size $chunkSize" }
                    val audioFormat = bb.short.toInt() and 0xFFFF
                    require(audioFormat == 1) { "Only uncompressed PCM (format=1) supported, got $audioFormat" }
                    channels = bb.short.toInt() and 0xFFFF
                    sampleRate = bb.int
                    bb.int // byteRate
                    bb.short // blockAlign
                    bitsPerSample = bb.short.toInt() and 0xFFFF
                    val remainingFmt = chunkSize - 16
                    if (remainingFmt > 0) {
                        bb.position(bb.position() + remainingFmt)
                    }
                }
                "data" -> {
                    val buf = ByteArray(chunkSize)
                    bb.get(buf)
                    dataBytes = buf
                }
                else -> {
                    bb.position(bb.position() + chunkSize)
                }
            }

            // RIFF chunks are word-aligned (even byte boundary)
            if (chunkSize % 2 == 1 && bb.hasRemaining()) {
                bb.get()
            }
        }

        val rawData = requireNotNull(dataBytes) { "WAV missing 'data' chunk" }
        require(sampleRate == AudioConstants.SAMPLE_RATE_HZ) {
            "Expected ${AudioConstants.SAMPLE_RATE_HZ} Hz WAV, got $sampleRate Hz"
        }
        require(channels == 1) { "Expected mono WAV, got $channels channels" }
        require(bitsPerSample == 16) { "Expected 16-bit PCM WAV, got $bitsPerSample-bit" }

        val sampleCount = rawData.size / 2
        val samples = ShortArray(sampleCount)
        ByteBuffer.wrap(rawData).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)

        return ParsedWav(
            sampleRateHz = sampleRate,
            channels = channels,
            bitsPerSample = bitsPerSample,
            pcmSamples = samples
        )
    }

    private fun readFourCc(bb: ByteBuffer): String {
        val chars = ByteArray(4)
        bb.get(chars)
        return String(chars, Charsets.US_ASCII)
    }
}
