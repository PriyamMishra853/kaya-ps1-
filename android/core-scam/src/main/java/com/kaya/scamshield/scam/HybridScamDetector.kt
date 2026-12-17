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
    private var lastEvaluateTimestampMs: Long = -1L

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
        if (cleaned.isEmpty()) {
            return ScamVerdict(
                riskLevel = RiskLevel.SAFE,
                riskScore = 0f,
                activeStage = TacticStage.S0_NEUTRAL,
                oneLineReason = "No scam markers detected — conversation looks normal.",
                matchedTriggers = emptyList(),
                tier1LatencyMs = 0L,
                tier2LatencyMs = 0L,
                evaluatedAtNanos = nanoClock(),
                alertTitle = "SHIELD ACTIVE — SAFE",
                currentTurnTriggers = emptyList()
            )
        }

        // Reset sliding clause tokens across long pauses (>12s) so unrelated benign phrases don't merge.
        synchronized(rollingClauseTokens) {
            if (lastEvaluateTimestampMs >= 0L && (timestampMs - lastEvaluateTimestampMs) > CLAUSE_GAP_RESET_MS) {
                rollingClauseTokens.clear()
            }
            lastEvaluateTimestampMs = timestampMs
        }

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
            val last = rollingTurns.lastOrNull()
            if (last != null && cleaned.startsWith(last)) {
                rollingTurns.removeLast()
            }
            rollingTurns.addLast(cleaned)
            while (rollingTurns.size > 3) {
                rollingTurns.removeFirst()
            }
            ctx
        }

        val t1 = tier1Matcher.match(clauseText)
        val grounding = FraudDomainGrounding.analyze(clauseText)
        val onnxTurnText = if (incomingTokens.size >= 4) {
            cleaned
        } else {
            val recent = synchronized(rollingClauseTokens) {
                rollingClauseTokens.takeLast(minOf(rollingClauseTokens.size, 14)).joinToString(" ")
            }
            recent.ifEmpty { cleaned }
        }
        val t2 = tier2Scorer.scoreWithContext(
            latestTurn = onnxTurnText,
            contextWindowText = contextWindow
        )

        val clauseTokens = clauseText.split(WHITESPACE).filter { it.isNotEmpty() }
        val meaningfulTokens = clauseTokens.filter { it !in GREETING_FILLER_TOKENS }
        val substantiveNonMoneyTokens = meaningfulTokens.filter { !CASUAL_MONEY_NUMBER_TOKEN.matches(it) }
        val hasCorroboratedTier1Trigger = !t1.isNegated && t1.matchedTriggers.any { it.category != "BENIGN_ADVISORY" }
        val hasDomainEvidence = hasCorroboratedTier1Trigger ||
            grounding.hasStrongExploitOrLegalAnchor ||
            (grounding.hasCoercionOrThreat && grounding.axisCount >= 2)
        val allowNeuralStateIntoMachine = !t1.isNegated && hasDomainEvidence
        val distinctTurns = synchronized(rollingTurns) { rollingTurns.size }

        var riskScore: Float
        var riskLevel: RiskLevel
        val snapshot: RollingTacticSnapshot

        if (t2.hasTransformerOutputs) {
            val s1Turn = when {
                t1.isNegated -> 0f
                allowNeuralStateIntoMachine -> maxOf(t1.impersonationScore, t2.impersonation)
                grounding.axisCount == 1 -> t1.impersonationScore
                else -> 0f
            }
            val s2Turn = when {
                t1.isNegated -> 0f
                allowNeuralStateIntoMachine -> maxOf(t1.panicScore, t2.panicCoercion)
                grounding.axisCount == 1 -> t1.panicScore
                else -> 0f
            }
            val s3Turn = when {
                t1.isNegated -> 0f
                allowNeuralStateIntoMachine -> maxOf(t1.exploitScore, t2.exploitHook)
                grounding.axisCount == 1 -> t1.exploitScore
                else -> 0f
            }
            val benignTurn = if (t1.isNegated) maxOf(t1.benignScore, 0.88f) else t1.benignScore

            snapshot = stateMachine.recordAndEvaluate(
                timestampMs = timestampMs,
                impersonation = s1Turn,
                panicCoercion = s2Turn,
                exploitHook = s3Turn,
                benignAdvisory = benignTurn,
                triggers = if (hasDomainEvidence || grounding.axisCount > 0) t1.matchedTriggers else emptyList()
            )

            val effPScam = when {
                t1.isNegated -> minOf(t2.pScam, 0.32f)
                !hasDomainEvidence && grounding.axisCount == 0 -> minOf(t2.pScam, 0.08f)
                !hasDomainEvidence && grounding.axisCount == 1 -> minOf(t2.pScam, 0.25f)
                else -> t2.pScam
            }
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
            val acousticBoost = if (semanticActivity >= 0.32f && meaningfulTokens.isNotEmpty() && hasDomainEvidence) {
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

            // Intent Convergence & Domain-Grounded Safety Gates:
            // 1. Out-of-distribution general speech without fraud-domain anchors stays strictly SAFE.
            // 2. Greetings, casual money phrases, and pure Stage-1 intros without coercion/exploit stay SAFE.
            val t1ExploitConfirmed = !t1.isNegated && t1.exploitScore >= 0.55f
            val onnxExploitCorroborated = !t1.isNegated && allowNeuralStateIntoMachine && s3 >= 0.62f && (s1 >= 0.38f || s2 >= 0.42f)
            val stageEscalated = t1ExploitConfirmed ||
                onnxExploitCorroborated ||
                (allowNeuralStateIntoMachine && s1 >= 0.42f && s2 >= 0.46f)
            val isPureStage1Intro = (s1 >= 0.40f || t1.impersonationScore >= 0.40f) &&
                s2 < 0.42f && s3 < 0.45f && t1.panicScore < 0.35f && t1.exploitScore < 0.35f &&
                !stageEscalated

            val isPureGreeting = meaningfulTokens.isEmpty() ||
                (clauseTokens.size <= 3 && !hasCorroboratedTier1Trigger && meaningfulTokens.size <= 1)
            val isCasualMoneyOrShortPhrase = !hasCorroboratedTier1Trigger &&
                !stageEscalated &&
                (substantiveNonMoneyTokens.size <= 2 || clauseTokens.size <= 4)

            if (isPureGreeting || isCasualMoneyOrShortPhrase || t1.isNegated) {
                rawRisk = minOf(rawRisk, 0.22f)
            } else if (!hasDomainEvidence && grounding.axisCount == 0) {
                rawRisk = minOf(rawRisk, 0.08f)
            } else if (!hasCorroboratedTier1Trigger && grounding.axisCount == 1 && !grounding.hasStrongExploitOrLegalAnchor) {
                rawRisk = minOf(rawRisk, 0.28f)
            } else if (isPureStage1Intro) {
                rawRisk = minOf(rawRisk, (modelConfig.tauCaution - 0.10f).coerceAtLeast(0.40f))
            } else {
                // 3. Uncorroborated single-turn spike stays SAFE unless corroborated across turns/context
                val sustainedContext = allowNeuralStateIntoMachine &&
                    (distinctTurns >= 2 || substantiveNonMoneyTokens.size >= 6) &&
                    effPScam >= modelConfig.tauCaution &&
                    (s1 >= 0.38f || s2 >= 0.46f)
                if (!hasCorroboratedTier1Trigger && !stageEscalated && !sustainedContext) {
                    rawRisk = minOf(rawRisk, (modelConfig.tauCaution - 0.08f).coerceAtMost(0.45f))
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
            val hasFallbackCoercionOrExploit = snapshot.panicCoercion >= 0.42f || snapshot.exploitHook >= 0.45f ||
                t1.panicScore >= 0.35f || t1.exploitScore >= 0.35f
            val isCasualMoneyFallback = !hasCorroboratedTier1Trigger &&
                (substantiveNonMoneyTokens.size <= 2 || clauseTokens.size <= 4) &&
                !hasFallbackCoercionOrExploit
            riskScore = when {
                isPureGreetingFallback || isCasualMoneyFallback || t1.isNegated -> minOf(rawFallbackRisk, 0.22f)
                !hasFallbackCoercionOrExploit -> minOf(rawFallbackRisk, 0.38f)
                else -> rawFallbackRisk
            }
            riskLevel = when {
                riskScore >= 0.65f -> RiskLevel.HIGH_RISK
                riskScore >= 0.42f -> RiskLevel.CAUTION
                else -> RiskLevel.SAFE
            }
        }

        val rawArch = if (t2.topArchetypeProb >= 0.35f) t2.topArchetype else null
        val predictedArch = FraudDomainGrounding.validateArchetype(rawArch, grounding, snapshot.recentTriggers)
        val oneLineReason = OneLineExplainer.explain(
            riskLevel = riskLevel,
            snapshot = snapshot,
            predictedArchetype = predictedArch
        )
        val alertTitle = OneLineExplainer.headline(
            riskLevel = riskLevel,
            snapshot = snapshot,
            predictedArchetype = predictedArch,
            reason = oneLineReason
        )
        val triggerLabels = snapshot.recentTriggers
            .filter { it.category != "BENIGN_ADVISORY" }
            .map { it.phrase }
            .distinct()
            .take(5)
        val turnTriggerLabels = if (t1.isNegated) {
            emptyList()
        } else {
            t1.matchedTriggers
                .filter { it.category != "BENIGN_ADVISORY" }
                .map { it.phrase }
                .distinct()
                .take(4)
        }

        return ScamVerdict(
            riskLevel = riskLevel,
            riskScore = riskScore,
            activeStage = snapshot.activeStage,
            oneLineReason = oneLineReason,
            matchedTriggers = triggerLabels,
            tier1LatencyMs = t1.latencyMs,
            tier2LatencyMs = t2.latencyMs,
            evaluatedAtNanos = nanoClock(),
            alertTitle = alertTitle,
            currentTurnTriggers = turnTriggerLabels
        )
    }

    override fun resetSession() {
        synchronized(rollingClauseTokens) {
            rollingClauseTokens.clear()
            lastEvaluateTimestampMs = -1L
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
        const val CLAUSE_GAP_RESET_MS = 12_000L
        val WHITESPACE = Regex("""\s+""")
        val CASUAL_MONEY_NUMBER_TOKEN = Regex(
            """^(?:\d+(?:[.,]\d+)?|cash|rs|inr|rupaye|rupee|rupees|paisa|paise|hazar|hazaar|lakh|crore|emi|due|bill|rent|atm|salary)$"""
        )
        val GREETING_FILLER_TOKENS = setOf(
            "hello", "hi", "hey", "haan", "ha", "ji", "hanji", "bol", "boliye", "bolo",
            "kaun", "kon", "namaste", "namaskar", "sir", "madam", "maam", "bhai", "yaar",
            "ok", "okay", "theek", "thik", "acha", "achha", "awaaz", "aawaz", "aa", "rahi",
            "raha", "hai", "ho", "hun", "hoon", "main", "mein", "se", "kya", "haal",
            "ek", "minute", "rukiye", "ruko", "wait", "please", "sunai", "de", "baat",
            "kar", "good", "morning", "afternoon", "evening", "batana", "batao", "sab",
            "aapka", "aapki", "mujhe", "chahiye", "kal", "aaj", "abhi", "bhej", "karo"
        )
    }
}
