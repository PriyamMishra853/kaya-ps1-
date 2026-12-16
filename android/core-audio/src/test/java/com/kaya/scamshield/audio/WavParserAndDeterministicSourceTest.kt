package com.kaya.scamshield.audio

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class WavParserAndDeterministicSourceTest {

    @Test
    fun `parses valid 16k mono wav skipping metadata chunks`() {
        val pcm = ShortArray(1024) { i -> (5000 * sin(2.0 * PI * 440.0 * i / 16000.0)).toInt().toShort() }
        val wavBytes = buildWavWithListChunk(pcm)

        val parsed = WavParser.parse(ByteArrayInputStream(wavBytes))
        assertEquals(16_000, parsed.sampleRateHz)
        assertEquals(1, parsed.channels)
        assertEquals(16, parsed.bitsPerSample)
        assertEquals(1024, parsed.pcmSamples.size)
        assertEquals(pcm[100], parsed.pcmSamples[100])
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `deterministic source emits frames and fires trigger markers at spoken timestamp`() = runTest {
        // 3200 samples = 200 ms @ 16 kHz -> 7 frames of 512 (last zero-padded)
        val totalSamples = 3200
        val pcm = ShortArray(totalSamples) { 1000 }
        val wavBytes = buildWavWithListChunk(pcm)

        val firedMarkers = mutableListOf<Pair<String, Long>>()
        var fakeClock = 1_000_000_000L
        val completed = CompletableDeferred<Unit>()
        val testDispatcher = UnconfinedTestDispatcher(testScheduler)

        val source = DeterministicWavAudioSource(
            streamProvider = { ByteArrayInputStream(wavBytes) },
            triggers = listOf(
                AudioTriggerMarker(
                    id = "otp_ask",
                    spokenAtMs = 96L,
                    expectedCategory = "EXPLOIT_HOOK",
                    phraseHint = "apna OTP bataiye"
                )
            ),
            realTimePacing = false,
            dispatcher = testDispatcher,
            nanoClock = {
                fakeClock += 1_000_000L
                fakeClock
            },
            onTriggerReached = { marker, nanos ->
                firedMarkers.add(marker.id to nanos)
            },
            onCompleted = { completed.complete(Unit) }
        )

        val emittedFrames = mutableListOf<AudioFrame>()
        val collector = launch(testDispatcher) {
            source.frames.take(7).toList(emittedFrames)
        }
        source.start(this)
        completed.await()
        collector.join()
        source.stop()

        assertEquals(7, emittedFrames.size)
        assertEquals(512, emittedFrames.first().samples.size)
        assertEquals(1, firedMarkers.size)
        assertEquals("otp_ask", firedMarkers.first().first)
        assertTrue(firedMarkers.first().second > 1_000_000_000L)
    }

    private fun buildWavWithListChunk(samples: ShortArray): ByteArray {
        val dataBytes = ByteBuffer.allocate(samples.size * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply { samples.forEach { putShort(it) } }
            .array()

        val listPayload = "INFO".toByteArray(Charsets.US_ASCII)
        val totalRiffSize = 4 + (8 + 16) + (8 + listPayload.size) + (8 + dataBytes.size)

        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeIntLe(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun writeShortLe(v: Short) = out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v).array())

        writeAscii("RIFF")
        writeIntLe(totalRiffSize)
        writeAscii("WAVE")

        // fmt chunk
        writeAscii("fmt ")
        writeIntLe(16)
        writeShortLe(1) // PCM
        writeShortLe(1) // mono
        writeIntLe(16_000)
        writeIntLe(16_000 * 2)
        writeShortLe(2)
        writeShortLe(16)

        // extra LIST chunk to verify parser skips non-data chunks cleanly
        writeAscii("LIST")
        writeIntLe(listPayload.size)
        out.write(listPayload)

        // data chunk
        writeAscii("data")
        writeIntLe(dataBytes.size)
        out.write(dataBytes)

        return out.toByteArray()
    }
}
