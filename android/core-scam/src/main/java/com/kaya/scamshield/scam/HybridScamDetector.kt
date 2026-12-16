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
    private val nanoClock: () -> Long = { System.nanoTime() },
    private val maxClauseTokens: Int = 14
) : ScamDetector {

    private val tier1Matcher = Tier1FuzzyMatcher(ontology = ontology, nanoClock = nanoClock)
    private val rollingClauseTokens = ArrayDeque<String>()

    override suspend fun initialize() {
        // Ontology and Tier 2 scorer are injected ready; hook kept for lifecycle symmetry
    }

    override suspend fun evaluate(
        canonicalText: String,
        rawText: String,
        acousticStressScore: Float,
        timestampMs: Long
    ): ScamVerdict {
        val incomingTokens = canonicalText.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        val clauseText = synchronized(rollingClauseTokens) {
            for (tok in incomingTokens) {
                if (rollingClauseTokens.size >= maxClauseTokens) {
                    rollingClauseTokens.removeFirst()
                }
                rollingClauseTokens.addLast(tok)
            }
            rollingClauseTokens.joinToString(" ")
        }

        val t1 = tier1Matcher.match(clauseText)
        val t2 = tier2Scorer.score(clauseText)

        // Blend Tier 1 (deterministic high-precision fraud lexicon) & Tier 2 (contextual intent)
        val blendedImp = (0.55f * t1.impersonationScore + 0.45f * t2.impersonation).coerceIn(0f, 1f)
        val blendedPanic = (0.55f * t1.panicScore + 0.45f * t2.panicCoercion).coerceIn(0f, 1f)
        val blendedExploit = (0.60f * t1.exploitScore + 0.40f * t2.exploitHook).coerceIn(0f, 1f)
        val blendedBenign = (0.55f * t1.benignScore + 0.45f * t2.benignAdvisory).coerceIn(0f, 1f)

        val snapshot = stateMachine.recordAndEvaluate(
            timestampMs = timestampMs,
            impersonation = blendedImp,
            panicCoercion = blendedPanic,
            exploitHook = blendedExploit,
            benignAdvisory = blendedBenign,
            triggers = t1.matchedTriggers
        )

        // Escalation convergence bonus across stages S1 + S2 + S3
        var escalationBonus = 0f
        if (snapshot.impersonation >= 0.42f && snapshot.panicCoercion >= 0.48f) {
            escalationBonus += 0.16f
        }
        if (snapshot.exploitHook >= 0.50f && (snapshot.impersonation >= 0.40f || snapshot.panicCoercion >= 0.45f)) {
            escalationBonus += 0.22f
        }
        if (snapshot.panicCoercion >= 0.72f && snapshot.impersonation >= 0.45f) {
            // Covers Digital Arrest / Drugs / Warrant scams before money ask
            escalationBonus += 0.16f
        }
        if (snapshot.exploitHook >= 0.75f && snapshot.benignAdvisory < 0.35f) {
            // Direct AnyDesk/TeamViewer/OTP/PIN ask without defensive advisory
            escalationBonus += 0.20f
        }

        // Bounded acoustic stress fusion only when semantic risk cues already exist
        val semanticActivity = maxOf(snapshot.impersonation, snapshot.panicCoercion, snapshot.exploitHook)
        val acousticBoost = if (semanticActivity >= 0.30f) {
            (acousticStressScore.coerceIn(0f, 1f) * 0.12f)
        } else {
            0f
        }

        // Benign-context damping prevents false alarms on bank EMI reminders & casual calls
        val benignDamping = if (snapshot.exploitHook < 0.50f && snapshot.panicCoercion < 0.55f) {
            snapshot.benignAdvisory * 0.48f
        } else {
            snapshot.benignAdvisory * 0.15f
        }

        val baseRisk = 0.22f * snapshot.impersonation +
            0.34f * snapshot.panicCoercion +
            0.44f * snapshot.exploitHook

        val riskScore = (baseRisk + escalationBonus + acousticBoost - benignDamping).coerceIn(0f, 1f)

        val riskLevel = when {
            riskScore >= 0.65f -> RiskLevel.HIGH_RISK
            riskScore >= 0.42f -> RiskLevel.CAUTION
            else -> RiskLevel.SAFE
        }

        val oneLineReason = OneLineExplainer.explain(riskLevel, snapshot)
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
        stateMachine.reset()
    }

    override fun release() {
        resetSession()
        tier2Scorer.release()
    }

    private companion object {
        val WHITESPACE = Regex("""\s+""")
    }
}
