package com.kaya.scamshield.scam

/**
 * Multi-tier hybrid on-device scam detector:
 *  - Tier 1 (< 10 ms): Canonical & Jaro-Winkler fuzzy Hinglish matcher + defensive guards
 *  - Tier 2 (< 15 ms): Quantized ONNX / calibrated multi-label intent classifier
 *  - State Machine: 45s rolling 3-stage Indian scam escalation arc + bounded acoustic stress fusion
 *  - Explainer: Grounded 1-line reason template
 */
class HybridScamDetector(
    private val ontology: ScamOntology,
    private val tier2Scorer: Tier2IntentScorer,
    private val stateMachine: TacticStateMachine = TacticStateMachine(),
    private val modelConfig: ScamModelConfig = ScamModelConfig(),
    private val nanoClock: () -> Long = { System.nanoTime() },
    private val maxClauseTokens: Int = 28
) : ScamDetector {

    private val tier1Matcher = Tier1FuzzyMatcher(ontology = ontology, nanoClock = nanoClock)
    private val rollingClauseTokens = ArrayDeque<String>()
    private val rollingTurns = ArrayDeque<String>()

    override suspend fun initialize() {
        // Ontology and Tier 2 scorer are injected ready; hook kept for lifecycle symmetry
    }

    override suspend fun evaluate(
        canonicalText: String,
        rawText: String,
        acousticStressScore: Float,
        timestampMs: Long
    ): ScamVerdict {
        val cleaned = canonicalText.trim()
        val incomingTokens = cleaned.split(WHITESPACE).filter { it.isNotEmpty() }
        val clauseText = synchronized(rollingClauseTokens) {
            for (tok in incomingTokens) {
                if (rollingClauseTokens.size >= maxClauseTokens) {
                    rollingClauseTokens.removeFirst()
                }
                rollingClauseTokens.addLast(tok)
            }
            rollingClauseTokens.joinToString(" ")
        }

        val contextWindow = synchronized(rollingTurns) {
            val ctx = rollingTurns.takeLast(2).joinToString(" | ")
            if (cleaned.isNotEmpty()) {
                val last = rollingTurns.lastOrNull()
                if (last != null && cleaned.startsWith(last)) {
                    rollingTurns.removeLast()
                }
                rollingTurns.addLast(cleaned)
                while (rollingTurns.size > 3) {
                    rollingTurns.removeFirst()
                }
            }
            ctx
        }

        val t1 = tier1Matcher.match(clauseText)
        val t2 = tier2Scorer.scoreWithContext(
            latestTurn = if (cleaned.isNotEmpty()) cleaned else clauseText,
            contextWindowText = contextWindow
        )

        val clauseTokens = clauseText.split(WHITESPACE).filter { it.isNotEmpty() }
        val meaningfulTokens = clauseTokens.filter { it !in GREETING_FILLER_TOKENS }
        val hasCorroboratedTier1Trigger = !t1.isNegated && t1.matchedTriggers.any { it.category != "BENIGN_ADVISORY" }

        var riskScore: Float
        var riskLevel: RiskLevel
        val snapshot: RollingTacticSnapshot

        if (t2.hasTransformerOutputs) {
            val s1Turn = maxOf(t1.impersonationScore, if (t1.isNegated) 0f else t2.impersonation)
            val s2Turn = maxOf(t1.panicScore, if (t1.isNegated) 0f else t2.panicCoercion)
            val s3Turn = if (t1.isNegated) 0f else maxOf(t1.exploitScore, t2.exploitHook)
            val benignTurn = maxOf(t1.benignScore, if (t1.isNegated) 0.88f else t2.benignAdvisory * 0.65f)

            snapshot = stateMachine.recordAndEvaluate(
                timestampMs = timestampMs,
                impersonation = s1Turn,
                panicCoercion = s2Turn,
                exploitHook = s3Turn,
                benignAdvisory = benignTurn,
                triggers = t1.matchedTriggers
            )

            val effPScam = if (t1.isNegated) minOf(t2.pScam, 0.32f) else t2.pScam
            val l1ExploitScore = if (t1.isNegated) {
                0f
            } else {
                (0.25f * t1.impersonationScore + 0.35f * t1.panicScore + 0.72f * t1.exploitScore)
                    .coerceIn(0f, 1f)
            }
            val core = maxOf(modelConfig.wL1 * l1ExploitScore, modelConfig.wOnnx * effPScam)

            val s1 = maxOf(t1.impersonationScore, snapshot.impersonation)
            val s2 = maxOf(t1.panicScore, snapshot.panicCoercion)
            val s3 = if (t1.isNegated) 0f else maxOf(t1.exploitScore, snapshot.exploitHook)

            var arcBonus = 0f
            if (s1 >= 0.42f && s2 >= 0.48f) arcBonus += modelConfig.bS1S2
            if (s3 >= 0.50f && (s1 >= 0.38f || s2 >= 0.42f)) arcBonus += modelConfig.bS3Arc
            if (t1.exploitScore >= 0.85f && !t1.isNegated && t1.benignScore < 0.35f) {
                arcBonus += modelConfig.bDirectExploit
            }

            val semanticActivity = maxOf(s1, s2, s3, effPScam)
            val acousticBoost = if (semanticActivity >= 0.32f && meaningfulTokens.isNotEmpty()) {
                (acousticStressScore.coerceIn(0f, 1f) * 0.12f).coerceAtMost(0.12f)
            } else {
                0f
            }

            val benignDamping = if (t1.isNegated || (s3 < 0.45f && s2 < 0.50f)) {
                t1.benignScore * modelConfig.dBenignStrong
            } else {
                t1.benignScore * modelConfig.dBenignWeak
            }

            var rawRisk = (core + arcBonus + acousticBoost - benignDamping).coerceIn(0f, 1f)

            // Multi-Signal Corroboration & Minimum Greeting Gate:
            // 1. Short pure greetings/fillers ("hello", "hello kaun", "haan ji") must ALWAYS stay SAFE.
            val isPureGreeting = meaningfulTokens.isEmpty() ||
                (clauseTokens.size <= 3 && !hasCorroboratedTier1Trigger && meaningfulTokens.size <= 1)
            if (isPureGreeting) {
                rawRisk = minOf(rawRisk, 0.12f)
            } else {
                // 2. Single short uncorroborated ONNX spike cannot trigger HIGH_RISK without Tier1 / Stage arc / >=5 content tokens
                val stageEscalated = (s1 >= 0.42f && s2 >= 0.48f) || s3 >= 0.55f
                val sustainedContext = meaningfulTokens.size >= 5 && effPScam >= modelConfig.tauHigh
                if (!hasCorroboratedTier1Trigger && !stageEscalated && !sustainedContext) {
                    rawRisk = minOf(rawRisk, (modelConfig.tauHigh - 0.05f).coerceAtLeast(modelConfig.tauCaution))
                }
            }

            riskScore = rawRisk
            riskLevel = when {
                riskScore >= modelConfig.tauHigh -> RiskLevel.HIGH_RISK
                riskScore >= modelConfig.tauCaution -> RiskLevel.CAUTION
                else -> RiskLevel.SAFE
            }
        } else {
            // Legacy linear fallback blend
            val blendedImp = (0.55f * t1.impersonationScore + 0.45f * t2.impersonation).coerceIn(0f, 1f)
            val blendedPanic = (0.55f * t1.panicScore + 0.45f * t2.panicCoercion).coerceIn(0f, 1f)
            val blendedExploit = if (t1.isNegated) {
                0f
            } else {
                (0.60f * t1.exploitScore + 0.40f * t2.exploitHook).coerceIn(0f, 1f)
            }
            val blendedBenign = (0.55f * t1.benignScore + 0.45f * t2.benignAdvisory).coerceIn(0f, 1f)

            snapshot = stateMachine.recordAndEvaluate(
                timestampMs = timestampMs,
                impersonation = blendedImp,
                panicCoercion = blendedPanic,
                exploitHook = blendedExploit,
                benignAdvisory = blendedBenign,
                triggers = t1.matchedTriggers
            )

            var escalationBonus = 0f
            if (snapshot.impersonation >= 0.42f && snapshot.panicCoercion >= 0.48f) {
                escalationBonus += 0.16f
            }
            if (snapshot.exploitHook >= 0.50f && (snapshot.impersonation >= 0.40f || snapshot.panicCoercion >= 0.45f)) {
                escalationBonus += 0.22f
            }
            if (snapshot.panicCoercion >= 0.72f && snapshot.impersonation >= 0.45f) {
                escalationBonus += 0.16f
            }
            if (snapshot.exploitHook >= 0.75f && snapshot.benignAdvisory < 0.35f) {
                escalationBonus += 0.20f
            }

            val semanticActivity = maxOf(snapshot.impersonation, snapshot.panicCoercion, snapshot.exploitHook)
            val acousticBoost = if (semanticActivity >= 0.30f) {
                (acousticStressScore.coerceIn(0f, 1f) * 0.12f)
            } else {
                0f
            }

            val benignDamping = if (snapshot.exploitHook < 0.50f && snapshot.panicCoercion < 0.55f) {
                snapshot.benignAdvisory * 0.48f
            } else {
                snapshot.benignAdvisory * 0.15f
            }

            val baseRisk = 0.22f * snapshot.impersonation +
                0.34f * snapshot.panicCoercion +
                0.44f * snapshot.exploitHook

            val rawFallbackRisk = (baseRisk + escalationBonus + acousticBoost - benignDamping).coerceIn(0f, 1f)
            val isPureGreetingFallback = meaningfulTokens.isEmpty() ||
                (clauseTokens.size <= 3 && !hasCorroboratedTier1Trigger && meaningfulTokens.size <= 1)
            riskScore = if (isPureGreetingFallback) minOf(rawFallbackRisk, 0.12f) else rawFallbackRisk
            riskLevel = when {
                riskScore >= 0.65f -> RiskLevel.HIGH_RISK
                riskScore >= 0.42f -> RiskLevel.CAUTION
                else -> RiskLevel.SAFE
            }
        }

        val oneLineReason = OneLineExplainer.explain(
            riskLevel = riskLevel,
            snapshot = snapshot,
            predictedArchetype = if (t2.topArchetypeProb >= 0.35f) t2.topArchetype else null
        )
        val triggerLabels = snapshot.recentTriggers
            .filter { it.category != "BENIGN_ADVISORY" }
            .map { it.phrase }
            .distinct()
            .take(5)

        return ScamVerdict(
            riskLevel = riskLevel,
            riskScore = riskScore,
            activeStage = snapshot.activeStage,
            oneLineReason = oneLineReason,
            matchedTriggers = triggerLabels,
            tier1LatencyMs = t1.latencyMs,
            tier2LatencyMs = t2.latencyMs,
            evaluatedAtNanos = nanoClock()
        )
    }

    override fun resetSession() {
        synchronized(rollingClauseTokens) {
            rollingClauseTokens.clear()
        }
        synchronized(rollingTurns) {
            rollingTurns.clear()
        }
        stateMachine.reset()
    }

    override fun release() {
        resetSession()
        tier2Scorer.release()
    }

    private companion object {
        val WHITESPACE = Regex("""\s+""")
        val GREETING_FILLER_TOKENS = setOf(
            "hello", "hi", "hey", "haan", "ha", "ji", "hanji", "bol", "boliye", "bolo",
            "kaun", "kon", "namaste", "namaskar", "sir", "madam", "maam", "bhai", "yaar",
            "ok", "okay", "theek", "thik", "acha", "achha", "awaaz", "aawaz", "aa", "rahi",
            "raha", "hai", "ho", "hun", "hoon", "main", "mein", "se", "kya", "haal",
            "ek", "minute", "rukiye", "ruko", "wait", "please", "sunai", "de", "baat",
            "kar", "good", "morning", "afternoon", "evening", "batana", "batao", "sab"
        )
    }
}
