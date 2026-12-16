package com.kaya.scamshield.audio

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Extracts lightweight PCM prosodic urgency/stress cues (< 1 ms per 32 ms frame).
 * Used as a bounded risk boost (0.0..0.12) in the hybrid scam engine.
 */
class AcousticStressExtractor {
    private var baselineRms: Float = 0.02f
    private var prevFrameRms: Float = 0.0f
    private var burstCount: Int = 0

    fun extract(samples: ShortArray): AcousticFeatures {
        if (samples.isEmpty()) {
            return AcousticFeatures(0f, -90f, 0f, 0f, 0f)
        }

        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSign = samples[0] >= 0

        for (i in samples.indices) {
            val norm = samples[i] / 32768.0
            sumSq += norm * norm
            val sign = samples[i] >= 0
            if (i > 0 && sign != prevSign) {
                zeroCrossings++
            }
            prevSign = sign
        }

        val rms = sqrt(sumSq / samples.size).toFloat().coerceIn(0f, 1f)
        val rmsDb = if (rms > 1e-6f) (20f * log10(rms)).coerceAtLeast(-90f) else -90f
        val zcr = zeroCrossings.toFloat() / samples.size.coerceAtLeast(1)

        // Update slow baseline during active audio, faster decay when quiet
        val alpha = if (rms > baselineRms) 0.08f else 0.02f
        baselineRms = ((1f - alpha) * baselineRms + alpha * rms).coerceAtLeast(0.01f)

        val spikeDelta = ((rms - prevFrameRms) / baselineRms).coerceAtLeast(0f)
        prevFrameRms = rms

        val ratioOverBaseline = (rms / baselineRms).coerceAtLeast(0f)
        if (ratioOverBaseline > 1.75f && rms > 0.05f) {
            burstCount = (burstCount + 1).coerceAtMost(15)
        } else {
            burstCount = (burstCount - 1).coerceAtLeast(0)
        }

        // Combine elevated loudness, sudden energy surge, and sustained burst cadence
        val loudnessFactor = ((rms - 0.04f) / 0.25f).coerceIn(0f, 1f)
        val spikeFactor = (spikeDelta / 2.5f).coerceIn(0f, 1f)
        val burstFactor = (burstCount / 10f).coerceIn(0f, 1f)
        val stress = (0.40f * loudnessFactor + 0.30f * spikeFactor + 0.30f * burstFactor).coerceIn(0f, 1f)

        return AcousticFeatures(
            rmsLinear = rms,
            rmsDb = rmsDb,
            zeroCrossingRate = zcr,
            energySpikeDelta = spikeDelta,
            stressScore = stress
        )
    }

    fun reset() {
        baselineRms = 0.02f
        prevFrameRms = 0.0f
        burstCount = 0
    }
}
