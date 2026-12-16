package com.kaya.scamshield.asr

/**
 * Merges overlapping rolling ASR micro-chunks without repeating boundary tokens.
 * Prevents double-triggering scam rules when VadSegmenter emits 416ms-strided windows.
 */
class TranscriptOverlapDeduper(
    private val maxHistoryTokens: Int = 24
) {
    private val recentCanonicalTokens = ArrayDeque<String>()

    /**
     * Given a newly decoded chunk ([rawText] and [canonicalText]), returns only the new
     * non-overlapping suffix tokens as a pair (deltaRaw, deltaCanonical).
     * Returns empty strings if the entire chunk is already covered by recent history.
     */
    @Synchronized
    fun appendAndExtractDelta(rawText: String, canonicalText: String): Pair<String, String> {
        val rawClean = HinglishNormalizer.stripAsrArtifacts(rawText)
        val canonClean = canonicalText.trim()
        if (canonClean.isEmpty()) return "" to ""

        val newCanonTokens = canonClean.split(WHITESPACE).filter { it.isNotEmpty() }
        val newRawTokens = rawClean.split(WHITESPACE).filter { it.isNotEmpty() }
        if (newCanonTokens.isEmpty()) return "" to ""

        val historyList = recentCanonicalTokens.toList()
        val overlap = findOverlapLength(historyList, newCanonTokens)

        if (overlap >= newCanonTokens.size) {
            return "" to ""
        }

        val deltaCanonTokens = newCanonTokens.subList(overlap, newCanonTokens.size)
        for (tok in deltaCanonTokens) {
            if (recentCanonicalTokens.size >= maxHistoryTokens) {
                recentCanonicalTokens.removeFirst()
            }
            recentCanonicalTokens.addLast(tok)
        }

        // Map token overlap count onto raw tokens safely (lengths may differ slightly due to rewriting)
        val rawDropCount = if (newRawTokens.size == newCanonTokens.size) {
            overlap
        } else {
            ((overlap.toFloat() / newCanonTokens.size) * newRawTokens.size).toInt()
                .coerceIn(0, newRawTokens.size)
        }
        val deltaRaw = if (rawDropCount < newRawTokens.size) {
            newRawTokens.subList(rawDropCount, newRawTokens.size).joinToString(" ")
        } else {
            deltaCanonTokens.joinToString(" ")
        }

        return deltaRaw to deltaCanonTokens.joinToString(" ")
    }

    @Synchronized
    fun reset() {
        recentCanonicalTokens.clear()
    }

    private fun findOverlapLength(history: List<String>, incoming: List<String>): Int {
        if (history.isEmpty() || incoming.isEmpty()) return 0
        val maxK = minOf(history.size, incoming.size)
        for (k in maxK downTo 1) {
            var matches = true
            for (i in 0 until k) {
                val histTok = history[history.size - k + i]
                val incTok = incoming[i]
                if (!tokensRoughlyMatch(histTok, incTok)) {
                    matches = false
                    break
                }
            }
            if (matches) return k
        }
        return 0
    }

    private fun tokensRoughlyMatch(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length >= 4 && b.length >= 4) {
            return levenshteinDistance(a, b) <= 1
        }
        return false
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val cur = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = cur
            }
        }
        return dp[b.length]
    }

    private companion object {
        val WHITESPACE = Regex("""\s+""")
    }
}
