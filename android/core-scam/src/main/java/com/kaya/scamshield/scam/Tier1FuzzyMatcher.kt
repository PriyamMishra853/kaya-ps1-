package com.kaya.scamshield.scam

/**
 * Tier 1 (< 10 ms): Canonical & Jaro-Winkler fuzzy Hinglish matcher with anti-fraud negation guards.
 */
class Tier1FuzzyMatcher(
    private val ontology: ScamOntology,
    private val nanoClock: () -> Long = { System.nanoTime() }
) {
    private val defensiveOtpGuards = listOf(
        Regex("""\b(?:never|do\s+not|dont|don\s+t|mat|nahi|na|bilkul)\b.{0,44}\b(?:share|bata|batana|bataiye|maang|maangta|dijiye|diya|dena|deni|install|transfer|pay)\b.{0,44}\b(?:otp|pin|cvv|anydesk|teamviewer|quicksupport|password|paisa|paise|money|code)\b"""),
        Regex("""\b(?:otp|pin|cvv|password|anydesk|teamviewer|quicksupport|code|paisa|transfer)\b.{0,44}\b(?:nahi\s+maangta|nahi\s+maangti|nahi\s+kehta|never\s+ask|do\s+not\s+share|mat\s+batana|mat\s+dena|mat\s+dijiye|na\s+karein|transfer\s+na\s+karein|kabhi\s+nahi)\b"""),
        Regex("""\b(?:cbi|ncb|police|bank|officer)\b.{0,38}\b(?:kabhi\s+bhi|kabhi|never|nahi)\b.{0,38}\b(?:digital\s+arrest|paisa|money|video\s+call|otp|pin|password)\b"""),
        Regex("""\bkisi\s+(?:extra\s+)?(?:action|verification|payment)\s+ki\s+zaroorat\s+nahi\b"""),
        Regex("""\bno\s+(?:extra|further)\s+action\s+(?:is\s+)?required\b"""),
        Regex("""\b(?:1930|sanchar\s+saathi)\b.{0,28}\breport\s+karein\b"""),
        Regex("""\bpaisa\s+transfer\s+na\s+karein\b""")
    )

    private val doorstepDeliveryGuard = Regex(
        """\b(?:amazon|flipkart|swiggy|zomato|bluedart|delivery|rider|courier)\b.{0,44}\b(?:gate|door|bhaiya|par\s+hai|par\s+khada|guard|delivery\s+partner|delivery\s+boy|niche\s+aaiye)\b"""
    )

    private val deliveryScamOverride = Regex(
        """\b(?:stuck|incomplete\s+payment|pay\s+rs|account\s+suspension|customs\s+duty|drugs|seized|narcotics)\b"""
    )

    fun match(canonicalText: String): Tier1Result {
        val tStart = nanoClock()
        val text = canonicalText.trim().lowercase()
        if (text.isEmpty()) {
            return Tier1Result(0f, 0f, 0f, 0f, emptyList(), 0L, isNegated = false)
        }

        val tokens = text.split(WHITESPACE).filter { it.isNotEmpty() }
        val bigrams = buildBigrams(tokens)
        val matched = mutableListOf<MatchedTrigger>()

        val isDefensiveOtpAdvisory = defensiveOtpGuards.any { it.containsMatchIn(text) }
        val isDoorstepDelivery = doorstepDeliveryGuard.containsMatchIn(text) && !deliveryScamOverride.containsMatchIn(text)

        var benignScore = matchCategory("BENIGN_ADVISORY", text, tokens, bigrams, ontology.benignAdvisory, matched)
            .let { base -> if (isDefensiveOtpAdvisory) maxOf(base, 0.88f) else base }

        val impScore = if (isDefensiveOtpAdvisory) 0f else matchCategory("IMPERSONATION", text, tokens, bigrams, ontology.impersonation, matched)
        val panicScore = if (isDefensiveOtpAdvisory) 0f else matchCategory("PANIC_COERCION", text, tokens, bigrams, ontology.panicCoercion, matched)

        var exploitScore = if (isDefensiveOtpAdvisory || (isDoorstepDelivery && panicScore < 0.3f)) {
            0f
        } else {
            matchCategory("EXPLOIT_HOOK", text, tokens, bigrams, ontology.exploitHook, matched)
        }

        // If defensive advisory caught OTP/PIN educational sentence, ensure no stray exploit score
        if (isDefensiveOtpAdvisory) {
            exploitScore = 0f
        }

        val latencyMs = ((nanoClock() - tStart) / 1_000_000L).coerceAtLeast(0L)
        return Tier1Result(
            impersonationScore = impScore,
            panicScore = panicScore,
            exploitScore = exploitScore,
            benignScore = benignScore,
            matchedTriggers = matched,
            latencyMs = latencyMs,
            isNegated = isDefensiveOtpAdvisory || (isDoorstepDelivery && panicScore < 0.3f)
        )
    }

    private fun matchCategory(
        category: String,
        fullText: String,
        tokens: List<String>,
        bigrams: List<String>,
        entries: List<OntologyEntry>,
        outMatches: MutableList<MatchedTrigger>
    ): Float {
        var topWeight = 0f
        var bonusAccum = 0f

        for (entry in entries) {
            val hit = containsPhraseOrFuzzy(fullText, tokens, bigrams, entry.phrase)
            if (hit > 0f) {
                val effective = (entry.weight * hit).coerceIn(0f, 1f)
                outMatches.add(
                    MatchedTrigger(
                        category = category,
                        phrase = entry.phrase,
                        label = entry.label,
                        score = effective
                    )
                )
                if (effective > topWeight) {
                    bonusAccum += topWeight * 0.25f
                    topWeight = effective
                } else {
                    bonusAccum += effective * 0.25f
                }
            }
        }
        return (topWeight + bonusAccum).coerceIn(0f, 1f)
    }

    private fun containsPhraseOrFuzzy(
        fullText: String,
        tokens: List<String>,
        bigrams: List<String>,
        phrase: String
    ): Float {
        // Exact word-boundary match
        val exactRegex = Regex("""(?:^|\s)${Regex.escape(phrase)}(?:$|\s)""")
        if (exactRegex.containsMatchIn(fullText)) {
            return 1.0f
        }

        // Fuzzy match for single words >= 5 chars or 2-word phrases >= 8 chars
        val phraseWords = phrase.split(' ')
        if (phraseWords.size == 1 && phrase.length >= 5) {
            for (tok in tokens) {
                if (tok.length >= 4 && jaroWinkler(tok, phrase) >= 0.89) {
                    return 0.88f
                }
            }
        } else if (phraseWords.size == 2 && phrase.length >= 8) {
            for (bi in bigrams) {
                if (jaroWinkler(bi, phrase) >= 0.90) {
                    return 0.88f
                }
            }
        }
        return 0f
    }

    private fun buildBigrams(tokens: List<String>): List<String> {
        if (tokens.size < 2) return emptyList()
        return List(tokens.size - 1) { i -> "${tokens[i]} ${tokens[i + 1]}" }
    }

    internal fun jaroWinkler(s1: String, s2: String): Double {
        if (s1 == s2) return 1.0
        val maxDist = (maxOf(s1.length, s2.length) / 2) - 1
        val s1Matches = BooleanArray(s1.length)
        val s2Matches = BooleanArray(s2.length)
        var matches = 0

        for (i in s1.indices) {
            val start = maxOf(0, i - maxDist)
            val end = minOf(i + maxDist + 1, s2.length)
            for (j in start until end) {
                if (s2Matches[j] || s1[i] != s2[j]) continue
                s1Matches[i] = true
                s2Matches[j] = true
                matches++
                break
            }
        }
        if (matches == 0) return 0.0

        var t = 0
        var k = 0
        for (i in s1.indices) {
            if (!s1Matches[i]) continue
            while (!s2Matches[k]) k++
            if (s1[i] != s2[k]) t++
            k++
        }

        val m = matches.toDouble()
        val jaro = ((m / s1.length) + (m / s2.length) + ((m - t / 2.0) / m)) / 3.0
        var prefix = 0
        for (i in 0 until minOf(4, s1.length, s2.length)) {
            if (s1[i] == s2[i]) prefix++ else break
        }
        return jaro + 0.1 * prefix * (1.0 - jaro)
    }

    private companion object {
        val WHITESPACE = Regex("""\s+""")
    }
}
