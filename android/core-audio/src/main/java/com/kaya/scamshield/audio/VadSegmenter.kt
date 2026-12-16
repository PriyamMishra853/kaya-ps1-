package com.kaya.scamshield.audio

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlin.math.abs

/**
 * Combines PcmRingBuffer, VadProcessor, and AcousticStressExtractor to emit:
 *  - Live [vadEvents] (every 32 ms frame) for HUD visualization
 *  - Rolling [speechChunks] (~1.44s cadence -> ~1.9-2.2s end-to-end read+detect cycle under 3s SLA)
 *    and endpoint flush on natural pauses (~576 ms silence) for continuous paragraph breaks.
 */
class VadSegmenter(
    private val vadProcessor: VadProcessor,
    private val ringBuffer: PcmRingBuffer = PcmRingBuffer(),
    private val stressExtractor: AcousticStressExtractor = AcousticStressExtractor(),
    private val speechThreshold: Float = 0.22f,
    private val preRollFrames: Int = 10,        // 320 ms
    private val strideFrames: Int = 45,         // 1440 ms (~2s continuous evaluation cycle with Whisper)
    private val maxWindowFrames: Int = 125,     // ~4.0 s rolling phrase context so acronyms/context never clip
    private val hangoverFrames: Int = 18        // 576 ms silence before natural pause break
) {
    private val _vadEvents = MutableSharedFlow<VadEvent>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val vadEvents: Flow<VadEvent> = _vadEvents.asSharedFlow()

    private val _speechChunks = MutableSharedFlow<SpeechChunk>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val speechChunks: Flow<SpeechChunk> = _speechChunks.asSharedFlow()

    private var inSpeech = false
    private var speechStartSampleIdx = 0L
    private var speechStartMs = 0L
    private var framesSinceLastEmit = 0
    private var silenceRunFrames = 0
    private var voicedFramesInUtterance = 0
    private var maxPeakInUtterance = 0f
    private var lastFrameEndMs = 0L
    private var lastFrameCapturedNanos = 0L
    private var stressSum = 0f
    private var stressCount = 0

    suspend fun processFrame(frame: AudioFrame) {
        lastFrameEndMs = frame.relativeMs + AudioConstants.FRAME_DURATION_MS
        lastFrameCapturedNanos = frame.capturedAtNanos
        val sampleStartBeforeWrite = ringBuffer.totalWrittenSamples()
        ringBuffer.write(frame.samples)

        val features = stressExtractor.extract(frame.samples)
        val isEnergyQualified = features.peakLinear >= 0.010f && features.rmsLinear >= 0.002f
        // Pre-VAD Soft-AGC on quiet speakerphone speech so Silero VAD sees audible caller audio
        val vadInput = boostQuietSpeakerphoneFrame(frame.samples, features.peakLinear)
        val prob = vadProcessor.detectSpeechProbability(vadInput)
        val energySpeechFallback = features.rmsDb > -36f &&
            features.zeroCrossingRate in 0.015f..0.42f &&
            prob >= 0.10f
        val isSpeechFrame = (prob >= speechThreshold || energySpeechFallback) && isEnergyQualified

        _vadEvents.emit(
            VadEvent(
                frame = frame,
                speechProbability = if (isEnergyQualified) prob else minOf(prob, 0.15f),
                isSpeech = isSpeechFrame,
                features = features
            )
        )

        if (isSpeechFrame) {
            silenceRunFrames = 0
            voicedFramesInUtterance++
            if (features.peakLinear > maxPeakInUtterance) {
                maxPeakInUtterance = features.peakLinear
            }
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
            if (framesSinceLastEmit >= strideFrames && voicedFramesInUtterance >= 2) {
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
                if (voicedFramesInUtterance >= 2 && maxPeakInUtterance >= 0.012f) {
                    emitRollingChunk(
                        endMs = frame.relativeMs + AudioConstants.FRAME_DURATION_MS,
                        capturedAtNanos = frame.capturedAtNanos,
                        isEndpointFlush = true
                    )
                }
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
        voicedFramesInUtterance = 0
        maxPeakInUtterance = 0f
        stressSum = 0f
        stressCount = 0
    }

    suspend fun flushPending() {
        if (inSpeech && voicedFramesInUtterance >= 2 && maxPeakInUtterance >= 0.012f) {
            emitRollingChunk(
                endMs = lastFrameEndMs,
                capturedAtNanos = lastFrameCapturedNanos,
                isEndpointFlush = true
            )
        }
        resetUtteranceState()
    }

    fun wipeSession() {
        resetUtteranceState()
        vadProcessor.reset()
        stressExtractor.reset()
        ringBuffer.wipe()
    }

    private fun boostQuietSpeakerphoneFrame(samples: ShortArray, peakLinear: Float): ShortArray {
        if (peakLinear !in 0.005f..0.22f) return samples
        val gain = (0.35f / peakLinear).coerceAtMost(6.0f)
        return ShortArray(samples.size) { idx ->
            val scaled = (samples[idx] * gain).toInt()
            scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
