package com.kaya.scamshield.audio

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Combines PcmRingBuffer, VadProcessor, and AcousticStressExtractor to emit:
 *  - Live [vadEvents] (every 32 ms frame) for HUD visualization
 *  - Rolling [speechChunks] (every ~416 ms stride while speaking + endpoint flush) for ASR
 */
class VadSegmenter(
    private val vadProcessor: VadProcessor,
    private val ringBuffer: PcmRingBuffer = PcmRingBuffer(),
    private val stressExtractor: AcousticStressExtractor = AcousticStressExtractor(),
    private val speechThreshold: Float = 0.45f,
    private val preRollFrames: Int = 8,        // 256 ms
    private val strideFrames: Int = 14,        // 448 ms between rolling ASR chunks
    private val maxWindowFrames: Int = 86,     // ~2752 ms rolling context (avoids mid-acronym OTP clipping)
    private val hangoverFrames: Int = 13       // 416 ms silence before endpoint flush
) {
    private val _vadEvents = MutableSharedFlow<VadEvent>(extraBufferCapacity = 64)
    val vadEvents: Flow<VadEvent> = _vadEvents.asSharedFlow()

    private val _speechChunks = MutableSharedFlow<SpeechChunk>(extraBufferCapacity = 32)
    val speechChunks: Flow<SpeechChunk> = _speechChunks.asSharedFlow()

    private var inSpeech = false
    private var speechStartSampleIdx = 0L
    private var speechStartMs = 0L
    private var framesSinceLastEmit = 0
    private var silenceRunFrames = 0
    private var stressSum = 0f
    private var stressCount = 0

    suspend fun processFrame(frame: AudioFrame) {
        val sampleStartBeforeWrite = ringBuffer.totalWrittenSamples()
        ringBuffer.write(frame.samples)

        val prob = vadProcessor.detectSpeechProbability(frame.samples)
        val isSpeechFrame = prob >= speechThreshold
        val features = stressExtractor.extract(frame.samples)

        _vadEvents.emit(
            VadEvent(
                frame = frame,
                speechProbability = prob,
                isSpeech = isSpeechFrame,
                features = features
            )
        )

        if (isSpeechFrame) {
            silenceRunFrames = 0
            stressSum += features.stressScore
            stressCount++

            if (!inSpeech) {
                inSpeech = true
                val preRollSamples = (preRollFrames * AudioConstants.FRAME_SAMPLES).toLong()
                speechStartSampleIdx = maxOf(0L, sampleStartBeforeWrite - preRollSamples)
                speechStartMs = maxOf(0L, frame.relativeMs - preRollFrames * AudioConstants.FRAME_DURATION_MS)
                framesSinceLastEmit = 0
            }

            framesSinceLastEmit++
            if (framesSinceLastEmit >= strideFrames) {
                emitRollingChunk(
                    endMs = frame.relativeMs + AudioConstants.FRAME_DURATION_MS,
                    capturedAtNanos = frame.capturedAtNanos,
                    isEndpointFlush = false
                )
                framesSinceLastEmit = 0
            }
        } else if (inSpeech) {
            silenceRunFrames++
            framesSinceLastEmit++
            if (silenceRunFrames >= hangoverFrames) {
                emitRollingChunk(
                    endMs = frame.relativeMs + AudioConstants.FRAME_DURATION_MS,
                    capturedAtNanos = frame.capturedAtNanos,
                    isEndpointFlush = true
                )
                resetUtteranceState()
            }
        }
    }

    private suspend fun emitRollingChunk(
        endMs: Long,
        capturedAtNanos: Long,
        isEndpointFlush: Boolean
    ) {
        val totalWritten = ringBuffer.totalWrittenSamples()
        val maxWindowSamples = maxWindowFrames * AudioConstants.FRAME_SAMPLES
        val utteranceSamples = (totalWritten - speechStartSampleIdx).toInt().coerceAtLeast(0)
        if (utteranceSamples == 0) return

        val readCount = minOf(utteranceSamples, maxWindowSamples)
        val readFrom = totalWritten - readCount
        val pcm = ringBuffer.readRange(readFrom, readCount)
        if (pcm.isEmpty()) return

        val windowMs = (pcm.size.toLong() * 1_000L) / AudioConstants.SAMPLE_RATE_HZ
        val chunkStartMs = maxOf(speechStartMs, endMs - windowMs)
        val avgStress = if (stressCount > 0) (stressSum / stressCount).coerceIn(0f, 1f) else 0f

        _speechChunks.emit(
            SpeechChunk(
                pcm16k = pcm,
                startMs = chunkStartMs,
                endMs = endMs,
                capturedAtNanos = capturedAtNanos,
                avgStressScore = avgStress,
                isEndpointFlush = isEndpointFlush
            )
        )
    }

    private fun resetUtteranceState() {
        inSpeech = false
        speechStartSampleIdx = 0L
        speechStartMs = 0L
        framesSinceLastEmit = 0
        silenceRunFrames = 0
        stressSum = 0f
        stressCount = 0
    }

    fun wipeSession() {
        resetUtteranceState()
        vadProcessor.reset()
        stressExtractor.reset()
        ringBuffer.wipe()
    }
}
