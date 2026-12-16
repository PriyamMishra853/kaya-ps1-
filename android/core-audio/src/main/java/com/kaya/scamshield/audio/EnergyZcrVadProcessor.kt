package com.kaya.scamshield.audio

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Lightweight adaptive Energy + Zero-Crossing-Rate VAD fallback.
 * Used in pure JVM unit tests or if ONNX Runtime / Silero asset cannot be loaded.
 */
class EnergyZcrVadProcessor(
    private val speechMarginDb: Float = 9.0f
) : VadProcessor {

    override val name: String = "EnergyZcrVad"

    private var noiseFloorDb: Float = -55f
    private var smoothedProb: Float = 0f

    override fun detectSpeechProbability(frame512: ShortArray): Float {
        if (frame512.isEmpty()) return 0f

        var sumSq = 0.0
        var zc = 0
        var prevPositive = frame512[0] >= 0
        for (i in frame512.indices) {
            val v = frame512[i] / 32768.0
            sumSq += v * v
            val pos = frame512[i] >= 0
            if (i > 0 && pos != prevPositive) zc++
            prevPositive = pos
        }

        val rms = sqrt(sumSq / frame512.size).toFloat().coerceAtLeast(1e-6f)
        val db = (20f * log10(rms)).coerceAtLeast(-90f)
        val zcr = zc.toFloat() / frame512.size

        // Update noise floor slowly only when energy isn't way above floor
        if (db < noiseFloorDb + speechMarginDb) {
            noiseFloorDb = 0.94f * noiseFloorDb + 0.06f * db
        }

        val snrDb = db - noiseFloorDb
        // Voiced speech typically sits in ZCR [0.02..0.38] and rises >= 9 dB over comfort noise
        val zcrWeight = if (zcr in 0.01f..0.45f) 1.0f else 0.45f
        val rawProb = (((snrDb - 4f) / 14f) * zcrWeight).coerceIn(0f, 1f)
        smoothedProb = 0.45f * smoothedProb + 0.55f * rawProb
        return smoothedProb.coerceIn(0f, 1f)
    }

    override fun reset() {
        noiseFloorDb = -55f
        smoothedProb = 0f
    }

    override fun release() {
        reset()
    }
}
