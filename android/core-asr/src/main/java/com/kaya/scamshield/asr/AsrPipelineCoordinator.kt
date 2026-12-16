package com.kaya.scamshield.asr

import com.kaya.scamshield.audio.SpeechChunk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Connects Core-Audio SpeechChunk emissions into the active StreamingAsrEngine,
 * using a bounded DROP_OLDEST channel so slow Whisper inference never stalls live mic capture
 * and thermal-throttling can shed intermediate partial chunks.
 */
class AsrPipelineCoordinator(
    private val asrEngine: StreamingAsrEngine
) {
    @Volatile
    var thermalThrottleActive: Boolean = false

    private var collectorJob: Job? = null
    private var workerJob: Job? = null
    private var queue: Channel<SpeechChunk>? = null

    fun bind(scope: CoroutineScope, speechChunks: Flow<SpeechChunk>) {
        unbind()
        val ch = Channel<SpeechChunk>(capacity = 2, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        queue = ch

        collectorJob = scope.launch {
            speechChunks.collect { chunk ->
                if (thermalThrottleActive && !chunk.isEndpointFlush) {
                    return@collect
                }
                ch.trySend(chunk)
            }
        }

        workerJob = scope.launch {
            for (chunk in ch) {
                asrEngine.processAudioChunk(
                    pcm16k = chunk.pcm16k,
                    startMs = chunk.startMs,
                    endMs = chunk.endMs,
                    isEndpointFlush = chunk.isEndpointFlush
                )
            }
        }
    }

    fun unbind() {
        collectorJob?.cancel()
        collectorJob = null
        workerJob?.cancel()
        workerJob = null
        queue?.close()
        queue = null
    }
}
