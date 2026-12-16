package com.kaya.scamshield.asr

import kotlinx.coroutines.flow.Flow

data class TranscriptSegment(
    val id: String,
    val rawText: String,
    val canonicalRomanText: String,
    val startMs: Long,
    val endMs: Long,
    val emittedAtNanos: Long,
    val isPartial: Boolean = false
)

interface StreamingAsrEngine {
    val transcripts: Flow<TranscriptSegment>
    suspend fun initialize()
    suspend fun processAudioChunk(pcm16k: ShortArray, startMs: Long, endMs: Long)
    fun resetSession()
    fun release()
}
