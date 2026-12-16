package com.kaya.scamshield.audio

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class VadSegmenterAndStressTest {

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `segmenter emits rolling micro-chunks mid-speech and endpoint flush on silence`() = runTest {
        val ring = PcmRingBuffer()
        val segmenter = VadSegmenter(
            vadProcessor = EnergyZcrVadProcessor(speechMarginDb = 8f),
            ringBuffer = ring,
            speechThreshold = 0.45f,
            preRollFrames = 4,
            strideFrames = 8,     // ~256 ms stride
            maxWindowFrames = 32,
            hangoverFrames = 5
        )

        val chunks = mutableListOf<SpeechChunk>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            segmenter.speechChunks.collect { chunks.add(it) }
        }

        var frameIndex = 0L
        suspend fun pushFrames(count: Int, amplitude: Int) {
            repeat(count) {
                val samples = ShortArray(AudioConstants.FRAME_SAMPLES) { s ->
                    if (amplitude == 0) {
                        ((s % 7) - 3).toShort()
                    } else {
                        (amplitude * sin(2.0 * PI * 320.0 * s / AudioConstants.SAMPLE_RATE_HZ)).toInt().toShort()
                    }
                }
                segmenter.processFrame(
                    AudioFrame(
                        samples = samples,
                        relativeMs = frameIndex * AudioConstants.FRAME_DURATION_MS,
                        capturedAtNanos = frameIndex * 32_000_000L,
                        frameIndex = frameIndex
                    )
                )
                frameIndex++
            }
        }

        // 15 frames quiet baseline -> 22 frames active speech -> 8 frames silence
        pushFrames(15, 0)
        pushFrames(22, 9_000)
        pushFrames(8, 0)

        collectJob.cancel()

        assertTrue("Expected >= 2 chunks (rolling + endpoint flush), got ${chunks.size}", chunks.size >= 2)
        assertTrue("Expected at least one mid-speech rolling chunk", chunks.any { !it.isEndpointFlush })
        assertTrue("Expected final endpoint flush chunk", chunks.last().isEndpointFlush)

        segmenter.wipeSession()
        assertEquals(0L, ring.totalWrittenSamples())
    }

    @Test
    fun `acoustic stress extractor scores loud bursts higher than calm baseline`() {
        val extractor = AcousticStressExtractor()

        val calmFrame = ShortArray(512) { s ->
            (1_200 * sin(2.0 * PI * 220.0 * s / 16_000.0)).toInt().toShort()
        }
        repeat(10) { extractor.extract(calmFrame) }
        val calmFeatures = extractor.extract(calmFrame)

        val aggressiveBurst = ShortArray(512) { s ->
            (18_000 * sin(2.0 * PI * 680.0 * s / 16_000.0)).toInt().toShort()
        }
        var burstFeatures = extractor.extract(aggressiveBurst)
        repeat(5) { burstFeatures = extractor.extract(aggressiveBurst) }

        assertTrue(
            "Expected aggressive burst stress (${burstFeatures.stressScore}) > calm stress (${calmFeatures.stressScore})",
            burstFeatures.stressScore > calmFeatures.stressScore
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `dead mic or static hiss never emits spurious chunks to ASR`() = runTest {
        val segmenter = VadSegmenter(
            vadProcessor = EnergyZcrVadProcessor(speechMarginDb = 8f),
            ringBuffer = PcmRingBuffer(),
            speechThreshold = 0.35f,
            preRollFrames = 4,
            strideFrames = 8,
            maxWindowFrames = 32,
            hangoverFrames = 5
        )
        val chunks = mutableListOf<SpeechChunk>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            segmenter.speechChunks.collect { chunks.add(it) }
        }

        // Feed 90 frames (~2.8s) of digital mute / very faint static (peak <= 25 PCM < 0.010f)
        repeat(90) { idx ->
            val silentOrHiss = ShortArray(AudioConstants.FRAME_SAMPLES) { s -> ((s % 25) - 12).toShort() }
            segmenter.processFrame(
                AudioFrame(
                    samples = silentOrHiss,
                    relativeMs = idx * AudioConstants.FRAME_DURATION_MS,
                    capturedAtNanos = idx * 32_000_000L,
                    frameIndex = idx.toLong()
                )
            )
        }
        job.cancel()
        assertEquals("Dead mic / faint static must emit 0 ASR chunks", 0, chunks.size)
    }
}
