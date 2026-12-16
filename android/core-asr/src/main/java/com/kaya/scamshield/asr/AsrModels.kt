package com.kaya.scamshield.asr

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class AsrConfig(
    val encoderAssetPath: String = "models/whisper/tiny-encoder.int8.onnx",
    val decoderAssetPath: String = "models/whisper/tiny-decoder.int8.onnx",
    val tokensAssetPath: String = "models/whisper/tiny-tokens.txt",
    // "en" decodes Indian English + Romanized Hinglish cleanly in Whisper Tiny without Devanagari/Arabic drift
    val language: String = "en",
    val task: String = "transcribe",
    val numThreads: Int = 2,
    val softChunkTimeoutMs: Long = 1_500L,
    val useAssetManager: Boolean = true
)

data class AsrHealth(
    val initialized: Boolean,
    val modelName: String,
    val lastChunkLatencyMs: Long,
    val avgChunkLatencyMs: Long,
    val chunksProcessed: Long,
    val detail: String
)

data class TranscriptSegment(
    val id: String,
    val rawText: String,
    val canonicalRomanText: String,
    val startMs: Long,
    val endMs: Long,
    val emittedAtNanos: Long,
    val inferenceLatencyMs: Long = 0L,
    val isPartial: Boolean = false
)

interface StreamingAsrEngine {
    val health: StateFlow<AsrHealth>
    val transcripts: Flow<TranscriptSegment>

    suspend fun initialize()
    suspend fun processAudioChunk(
        pcm16k: ShortArray,
        startMs: Long,
        endMs: Long,
        isEndpointFlush: Boolean = false
    )
    fun resetSession()
    fun release()
}
