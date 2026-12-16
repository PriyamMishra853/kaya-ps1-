package com.kaya.scamshield.asr

import com.kaya.scamshield.audio.SpeechChunk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptedDemoAsrAndCoordinatorTest {

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `coordinator streams scripted segments and honors thermal partial-stride shedding`() = runTest {
        val engine = ScriptedDemoAsrEngine(
            utterances = listOf(
                ScriptedUtterance(0L, 2000L, "Hello sir aapka bank account block hoga"),
                ScriptedUtterance(2200L, 4200L, "Abhi apna OTP bataiye")
            )
        )
        val coordinator = AsrPipelineCoordinator(engine)
        val chunks = MutableSharedFlow<SpeechChunk>(extraBufferCapacity = 8)
        val emitted = mutableListOf<TranscriptSegment>()

        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val collectJob = launch(dispatcher) {
            engine.transcripts.collect { emitted.add(it) }
        }
        coordinator.bind(this + dispatcher, chunks)
        runCurrent()

        // Normal mode: partial chunk emits tokens
        chunks.emit(SpeechChunk(ShortArray(512), startMs = 0L, endMs = 1000L, capturedAtNanos = 1L, avgStressScore = 0.2f, isEndpointFlush = false))
        runCurrent()
        assertEquals(1, emitted.size)
        assertTrue(emitted.first().isPartial)

        // Enable thermal throttling: partial chunk is shed, endpoint flush passes
        coordinator.thermalThrottleActive = true
        chunks.emit(SpeechChunk(ShortArray(512), startMs = 2200L, endMs = 3000L, capturedAtNanos = 2L, avgStressScore = 0.5f, isEndpointFlush = false))
        runCurrent()
        assertEquals(1, emitted.size)

        chunks.emit(SpeechChunk(ShortArray(512), startMs = 2200L, endMs = 4200L, capturedAtNanos = 3L, avgStressScore = 0.6f, isEndpointFlush = true))
        runCurrent()
        assertEquals(2, emitted.size)
        assertTrue(emitted.last().canonicalRomanText.contains("otp"))

        coordinator.unbind()
        collectJob.cancel()
    }
}
