package com.kaya.scamshield.audio

object AudioConstants {
    const val SAMPLE_RATE_HZ = 16_000
    const val FRAME_SAMPLES = 512          // 32 ms @ 16 kHz (native Silero VAD v5 window)
    const val FRAME_DURATION_MS = 32L
    const val SILERO_CONTEXT_SAMPLES = 64  // 4 ms context prepended for Silero VAD v5
    const val RING_BUFFER_SECONDS = 10
    const val RING_BUFFER_CAPACITY = SAMPLE_RATE_HZ * RING_BUFFER_SECONDS
}

enum class AudioMode {
    LIVE_SPEAKERPHONE,
    DETERMINISTIC_WAV
}

data class AudioFrame(
    val samples: ShortArray,
    val relativeMs: Long,
    val capturedAtNanos: Long,
    val frameIndex: Long
)

data class AcousticFeatures(
    val rmsLinear: Float,
    val rmsDb: Float,
    val zeroCrossingRate: Float,
    val energySpikeDelta: Float,
    val stressScore: Float,
    val peakLinear: Float = rmsLinear,
    val lowBandEnergy: Float = 0f,
    val midBandEnergy: Float = 0f,
    val highBandEnergy: Float = 0f
)

data class VadEvent(
    val frame: AudioFrame,
    val speechProbability: Float,
    val isSpeech: Boolean,
    val features: AcousticFeatures
)

data class SpeechChunk(
    val pcm16k: ShortArray,
    val startMs: Long,
    val endMs: Long,
    val capturedAtNanos: Long,
    val avgStressScore: Float,
    val isEndpointFlush: Boolean
)

data class AudioTriggerMarker(
    val id: String,
    val spokenAtMs: Long,
    val expectedCategory: String,
    val phraseHint: String
)

data class AudioSourceHealth(
    val mode: AudioMode,
    val aecEnabled: Boolean,
    val nsEnabled: Boolean,
    val sampleRateHz: Int,
    val active: Boolean,
    val detail: String,
    val audioSourceName: String = "DEFAULT",
    val deadMicDetected: Boolean = false,
    val peakAmplitude: Float = 0f,
    val isClientSilenced: Boolean = false
)
