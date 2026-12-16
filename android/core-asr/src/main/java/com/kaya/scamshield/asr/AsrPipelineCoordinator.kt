package com.kaya.scamshield.asr

import com.kaya.scamshield.audio.SpeechChunk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Connects Core-Audio SpeechChunk emissions into the active StreamingAsrEngine,
 * supporting thermal-throttling stride shedding (skipping partial chunks under thermal load).
 */
class AsrPipelineCoordinator(
    private val asrEngine: StreamingAsrEngine
) {
    @Volatile
    var thermalThrottleActive: Boolean = false

    private var job: Job? = null

    fun bind(scope: CoroutineScope, speechChunks: Flow<SpeechChunk>) {
        job?.cancel()
        job = scope.launch {
            speechChunks.collect { chunk ->
                if (thermalThrottleActive && !chunk.isEndpointFlush) {
                    return@collect
                }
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
        job?.cancel()
        job = null
    }
}
