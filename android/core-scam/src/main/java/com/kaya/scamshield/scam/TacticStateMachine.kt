package com.kaya.scamshield.scam

import kotlin.math.exp

data class RollingTacticSnapshot(
    val activeStage: TacticStage,
    val impersonation: Float,
    val panicCoercion: Float,
    val exploitHook: Float,
    val benignAdvisory: Float,
    val recentTriggers: List<MatchedTrigger>
)

/**
 * Tracks the 3-stage Indian social-engineering scam arc over a 45s rolling context window
 * with exponential time decay, preventing single-mention false positives on normal bank calls.
 */
class TacticStateMachine(
    private val windowMs: Long = 45_000L,
    private val decayTauMs: Double = 25_000.0,
    private val maxTurns: Int = 8
) {
    private data class TurnEvidence(
        val timestampMs: Long,
        val impersonation: Float,
        val panicCoercion: Float,
        val exploitHook: Float,
        val benignAdvisory: Float,
        val triggers: List<MatchedTrigger>
    )

    private val turns = ArrayDeque<TurnEvidence>()

    @Synchronized
    fun recordAndEvaluate(
        timestampMs: Long,
        impersonation: Float,
        panicCoercion: Float,
        exploitHook: Float,
        benignAdvisory: Float,
        triggers: List<MatchedTrigger>
    ): RollingTacticSnapshot {
        while (turns.isNotEmpty() && (timestampMs - turns.first().timestampMs) > windowMs) {
            turns.removeFirst()
        }
        while (turns.size >= maxTurns) {
            turns.removeFirst()
        }

        turns.addLast(
            TurnEvidence(
                timestampMs = timestampMs,
                impersonation = impersonation.coerceIn(0f, 1f),
                panicCoercion = panicCoercion.coerceIn(0f, 1f),
                exploitHook = exploitHook.coerceIn(0f, 1f),
                benignAdvisory = benignAdvisory.coerceIn(0f, 1f),
                triggers = triggers
            )
        )

        var impPeak = 0f
        var panicPeak = 0f
        var exploitPeak = 0f
        var benignPeak = 0f
        val collectedTriggers = LinkedHashMap<String, Pair<MatchedTrigger, Long>>()

        for (turn in turns) {
            val age = (timestampMs - turn.timestampMs).coerceAtLeast(0L)
            val decay = exp(-age / decayTauMs).toFloat().coerceIn(0.15f, 1f)

            impPeak = maxOf(impPeak, turn.impersonation * decay)
            panicPeak = maxOf(panicPeak, turn.panicCoercion * decay)
            exploitPeak = maxOf(exploitPeak, turn.exploitHook * decay)
            benignPeak = maxOf(benignPeak, turn.benignAdvisory * decay)

            for (trig in turn.triggers) {
                val existing = collectedTriggers[trig.phrase]
                if (existing == null || trig.score >= existing.first.score || turn.timestampMs >= existing.second) {
                    val bestScore = if (existing == null) trig.score else maxOf(trig.score, existing.first.score)
                    collectedTriggers[trig.phrase] = trig.copy(score = bestScore) to turn.timestampMs
                }
            }
        }

        val stage = when {
            exploitPeak >= 0.50f -> TacticStage.S3_EXPLOIT_HOOK
            panicPeak >= 0.48f -> TacticStage.S2_PANIC_COERCION
            impPeak >= 0.42f -> TacticStage.S1_IMPERSONATION
            else -> TacticStage.S0_NEUTRAL
        }

        // Prefer newly observed triggers while preserving high-severity threats in the active window
        val rankedTriggers = collectedTriggers.values
            .sortedByDescending { (trig, seenAt) ->
                val age = (timestampMs - seenAt).coerceAtLeast(0L)
                val recencyBoost = exp(-age / 10_000.0).toFloat() * 0.14f
                trig.score + recencyBoost
            }
            .map { it.first }

        return RollingTacticSnapshot(
            activeStage = stage,
            impersonation = impPeak,
            panicCoercion = panicPeak,
            exploitHook = exploitPeak,
            benignAdvisory = benignPeak,
            recentTriggers = rankedTriggers
        )
    }

    @Synchronized
    fun reset() {
        turns.clear()
    }
}
