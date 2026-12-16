package com.kaya.scamshield.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.math.PI
import kotlin.math.sin

class PcmResamplerTest {

    @Test
    fun `downmixes stereo and resamples 48kHz PCM to 16kHz WavParser-compatible WAV`() {
        val srcRate = 48_000
        val srcFrames = 48_000 // 1.0 sec
        val stereo = ShortArray(srcFrames * 2) { idx ->
            val frame = idx / 2
            val v = (8_000 * sin(2.0 * PI * 440.0 * frame / srcRate)).toInt().toShort()
            v
        }

        val mono48k = PcmResampler.downmixToMono(stereo, channels = 2)
        assertEquals(srcFrames, mono48k.size)

        val mono16k = PcmResampler.resampleTo16kMono(mono48k, srcSampleRateHz = srcRate)
        assertEquals(16_000, mono16k.size)

        val wavBytes = PcmResampler.encodeWav16kMono(mono16k)
        val parsed = WavParser.parse(ByteArrayInputStream(wavBytes))
        assertEquals(16_000, parsed.sampleRateHz)
        assertEquals(1, parsed.channels)
        assertEquals(16, parsed.bitsPerSample)
        assertEquals(16_000, parsed.pcmSamples.size)
        assertTrue(parsed.pcmSamples.any { kotlin.math.abs(it.toInt()) > 5_000 })
    }
}
