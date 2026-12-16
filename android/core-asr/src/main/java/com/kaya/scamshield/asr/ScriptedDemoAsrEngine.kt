package com.kaya.scamshield.asr

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

data class ScriptedUtterance(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

/**
 * Deterministic JVM/harness ASR engine aligned to demo_scenarios.json timestamps.
 * Used for pure JVM pipeline integration tests or when native ASR libraries are unavailable.
 */
class ScriptedDemoAsrEngine(
    private val utterances: List<ScriptedUtterance>,
    private val deduper: TranscriptOverlapDeduper = TranscriptOverlapDeduper(),
    private val nanoClock: () -> Long = { System.nanoTime() }
) : StreamingAsrEngine {

    private val _health = MutableStateFlow(
        AsrHealth(
            initialized = true,
            modelName = "scripted-demo-harness",
            lastChunkLatencyMs = 0L,
            avgChunkLatencyMs = 0L,
            chunksProcessed = 0L,
            detail = "Scripted Harness Ready"
        )
    )
    override val health: StateFlow<AsrHealth> = _health.asStateFlow()

    private val _transcripts = MutableSharedFlow<TranscriptSegment>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val transcripts: Flow<TranscriptSegment> = _transcripts.asSharedFlow()

    private val seq = AtomicLong(0L)
    private var count = 0L

    override suspend fun initialize() {
        _health.value = _health.value.copy(initialized = true)
    }

    override suspend fun processAudioChunk(
        pcm16k: ShortArray,
        startMs: Long,
        endMs: Long,
        isEndpointFlush: Boolean
    ) {
        val overlapping = utterances.filter { u ->
            u.endMs >= startMs && u.startMs <= endMs
        }
        if (overlapping.isEmpty()) return

        // Proportionally slice words of active utterance up to endMs for realistic mid-speech streaming
        val combinedRaw = overlapping.joinToString(" ") { u ->
            val words = u.text.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return@joinToString ""
            val duration = (u.endMs - u.startMs).coerceAtLeast(1L)
            val progress = ((endMs - u.startMs).toFloat() / duration.toFloat()).coerceIn(0.15f, 1.0f)
            val takeCount = kotlin.math.ceil(words.size * progress).toInt().coerceIn(1, words.size)
            words.take(takeCount).joinToString(" ")
        }.trim()

        val canonical = HinglishNormalizer.normalize(combinedRaw)
        val (deltaRaw, deltaCanonical) = deduper.appendAndExtractDelta(combinedRaw, canonical)
        count++

        _health.value = _health.value.copy(
            lastChunkLatencyMs = 1L,
            avgChunkLatencyMs = 1L,
            chunksProcessed = count,
            detail = "Scripted stream active"
        )

        if (deltaCanonical.isNotEmpty()) {
            _transcripts.emit(
                TranscriptSegment(
                    id = "demo-seg-${seq.incrementAndGet()}",
                    rawText = deltaRaw.ifEmpty { deltaCanonical },
                    canonicalRomanText = deltaCanonical,
                    startMs = startMs,
                    endMs = endMs,
                    emittedAtNanos = nanoClock(),
                    inferenceLatencyMs = 1L,
                    isPartial = !isEndpointFlush
                )
            )
        }
    }

    override fun resetSession() {
        deduper.reset()
        count = 0L
    }

    override fun release() {
        resetSession()
    }
}
