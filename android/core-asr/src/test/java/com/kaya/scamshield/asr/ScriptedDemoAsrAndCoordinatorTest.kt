package com.kaya.scamshield.asr

import com.kaya.scamshield.audio.SpeechChunk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `unbindAndJoin waits for in-flight ASR decode before engine release`() = runTest {
        val decodeStarted = CompletableDeferred<Unit>()
        val allowDecodeFinish = CompletableDeferred<Unit>()
        var decodingActive = false
        var releasedWhileDecoding = false

        val slowEngine = object : StreamingAsrEngine {
            private val _health = MutableStateFlow(AsrHealth(true, "slow", 0, 0, 0, "ok"))
            override val health: StateFlow<AsrHealth> = _health.asStateFlow()
            private val _transcripts = MutableSharedFlow<TranscriptSegment>()
            override val transcripts: Flow<TranscriptSegment> = _transcripts.asSharedFlow()
            override suspend fun initialize() = Unit
            override suspend fun processAudioChunk(pcm16k: ShortArray, startMs: Long, endMs: Long, isEndpointFlush: Boolean) {
                withContext(NonCancellable) {
                    decodingActive = true
                    try {
                        decodeStarted.complete(Unit)
                        allowDecodeFinish.await()
                    } finally {
                        decodingActive = false
                    }
                }
            }
            override fun resetSession() = Unit
            override fun release() {
                if (decodingActive) releasedWhileDecoding = true
            }
        }

        val coordinator = AsrPipelineCoordinator(slowEngine)
        val chunks = MutableSharedFlow<SpeechChunk>(extraBufferCapacity = 4)
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        coordinator.bind(this + dispatcher, chunks)
        runCurrent()

        chunks.emit(SpeechChunk(ShortArray(512), 0L, 500L, 1L, 0.2f, isEndpointFlush = true))
        decodeStarted.await()

        val unbindJob = launch(dispatcher) {
            coordinator.unbindAndJoin()
            slowEngine.release()
        }
        runCurrent()
        assertFalse("unbindAndJoin must not return before in-flight decode completes", unbindJob.isCompleted)

        allowDecodeFinish.complete(Unit)
        runCurrent()
        assertTrue(unbindJob.isCompleted)
        assertFalse("Engine must never be released while decode is in flight", releasedWhileDecoding)
    }
}
