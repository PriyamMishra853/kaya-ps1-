package com.kaya.scamshield.scam

import kotlin.math.sqrt

/**
 * Deterministic 1024-dim FNV-1a hashed word/bigram/char-4gram L2 vectorizer.
 * Mirrors tools/scam-model-trainer/train_and_export_onnx.py identically.
 */
object HinglishFeatureVectorizer {
    const val FEATURE_DIM = 1024

    fun vectorize(canonicalText: String, dim: Int = FEATURE_DIM): FloatArray {
        val vec = FloatArray(dim)
        val tokens = canonicalText.trim().lowercase().split(WHITESPACE).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return vec

        for (i in tokens.indices) {
            val tok = tokens[i]
            val wIdx = (fnv1a32("w:$tok") % dim).toInt()
            vec[wIdx] += 1.0f

            if (i + 1 < tokens.size) {
                val bi = "b:${tok}_${tokens[i + 1]}"
                val bIdx = (fnv1a32(bi) % dim).toInt()
                vec[bIdx] += 1.25f
            }

            val padded = "<$tok>"
            if (padded.length >= 4) {
                for (c in 0..(padded.length - 4)) {
                    val sub = "c:${padded.substring(c, c + 4)}"
                    val cIdx = (fnv1a32(sub) % dim).toInt()
                    vec[cIdx] += 0.35f
                }
            }
        }

        var sumSq = 0.0
        for (v in vec) {
            if (v != 0f) sumSq += v * v
        }
        val norm = sqrt(sumSq).toFloat()
        if (norm > 0f) {
            for (i in vec.indices) {
                if (vec[i] != 0f) vec[i] /= norm
            }
        }
        return vec
    }

    internal fun fnv1a32(text: String): Long {
        var h = 0x811C9DC5L
        val bytes = text.toByteArray(Charsets.UTF_8)
        for (b in bytes) {
            h = h xor (b.toLong() and 0xFFL)
            h = (h * 0x01000193L) and 0xFFFFFFFFL
        }
        return h
    }

    private val WHITESPACE = Regex("""\s+""")
}
