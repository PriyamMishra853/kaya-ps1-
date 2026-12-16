package com.kaya.scamshield.scam

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.InputStream
import java.nio.FloatBuffer
import kotlin.math.exp

interface Tier2IntentScorer {
    val backendName: String
    fun score(canonicalText: String): Tier2IntentScores
    fun release()
}

/**
 * Android runtime Tier 2 ONNX classifier executing assets/models/scam_intent_v1.onnx (< 5 ms).
 */
class OnnxTier2Scorer(
    modelBytes: ByteArray,
    private val nanoClock: () -> Long = { System.nanoTime() }
) : Tier2IntentScorer {

    override val backendName: String = "OnnxRuntimeIntentV1"

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(1)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        session = env.createSession(modelBytes, opts)
    }

    @Synchronized
    override fun score(canonicalText: String): Tier2IntentScores {
        val tStart = nanoClock()
        val features = HinglishFeatureVectorizer.vectorize(canonicalText)
        var tensor: OnnxTensor? = null
        var result: OrtSession.Result? = null

        return try {
            tensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(features),
                longArrayOf(1L, HinglishFeatureVectorizer.FEATURE_DIM.toLong())
            )
            result = session.run(mapOf("input" to tensor))
            @Suppress("UNCHECKED_CAST")
            val probs = (result.get(0).value as Array<FloatArray>)[0]
            val latencyMs = ((nanoClock() - tStart) / 1_000_000L).coerceAtLeast(0L)
            Tier2IntentScores(
                impersonation = probs.getOrElse(0) { 0f }.coerceIn(0f, 1f),
                panicCoercion = probs.getOrElse(1) { 0f }.coerceIn(0f, 1f),
                exploitHook = probs.getOrElse(2) { 0f }.coerceIn(0f, 1f),
                benignAdvisory = probs.getOrElse(3) { 0f }.coerceIn(0f, 1f),
                latencyMs = latencyMs
            )
        } finally {
            result?.close()
            tensor?.close()
        }
    }

    @Synchronized
    override fun release() {
        session.close()
    }
}

/**
 * Pure Kotlin calibrated linear/sigmoid scorer loaded from rules/scam_intent_weights_v1.json.
 * Produces identical probabilities to OnnxTier2Scorer for JVM unit tests and fallback paths.
 */
class CalibratedWeightsTier2Scorer(
    private val weights: Array<FloatArray>,
    private val biases: FloatArray,
    private val nanoClock: () -> Long = { System.nanoTime() }
) : Tier2IntentScorer {

    override val backendName: String = "CalibratedLinearFallback"

    override fun score(canonicalText: String): Tier2IntentScores {
        val tStart = nanoClock()
        val features = HinglishFeatureVectorizer.vectorize(canonicalText)
        val probs = FloatArray(4)

        for (c in 0 until minOf(4, weights.size)) {
            var z = biases[c]
            val w = weights[c]
            for (i in features.indices) {
                val fv = features[i]
                if (fv != 0f) {
                    z += w[i] * fv
                }
            }
            probs[c] = sigmoid(z).coerceIn(0f, 1f)
        }

        val latencyMs = ((nanoClock() - tStart) / 1_000_000L).coerceAtLeast(0L)
        return Tier2IntentScores(
            impersonation = probs[0],
            panicCoercion = probs[1],
            exploitHook = probs[2],
            benignAdvisory = probs[3],
            latencyMs = latencyMs
        )
    }

    override fun release() = Unit

    private fun sigmoid(z: Float): Float {
        return if (z >= 0f) {
            1f / (1f + exp(-z))
        } else {
            val ez = exp(z)
            ez / (1f + ez)
        }
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromJsonStream(inputStream: InputStream): CalibratedWeightsTier2Scorer {
            val json = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = SimpleJsonParser.parseObject(json)
            val biasesList = root["biases"] as List<Number>
            val weightsList = root["weights"] as List<List<Number>>

            val biases = FloatArray(biasesList.size) { i -> biasesList[i].toFloat() }
            val weights = Array(weightsList.size) { r ->
                val row = weightsList[r]
                FloatArray(row.size) { c -> row[c].toFloat() }
            }
            return CalibratedWeightsTier2Scorer(weights = weights, biases = biases)
        }
    }
}
