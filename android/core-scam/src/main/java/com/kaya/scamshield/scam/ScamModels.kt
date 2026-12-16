package com.kaya.scamshield.scam

enum class RiskLevel {
    SAFE,
    CAUTION,
    HIGH_RISK
}

enum class TacticStage {
    S0_NEUTRAL,
    S1_IMPERSONATION,
    S2_PANIC_COERCION,
    S3_EXPLOIT_HOOK
}

data class OntologyEntry(
    val phrase: String,
    val weight: Float,
    val label: String
)

data class ScamOntology(
    val version: String,
    val impersonation: List<OntologyEntry>,
    val panicCoercion: List<OntologyEntry>,
    val exploitHook: List<OntologyEntry>,
    val benignAdvisory: List<OntologyEntry>
)

data class MatchedTrigger(
    val category: String,
    val phrase: String,
    val label: String,
    val score: Float
)

data class Tier1Result(
    val impersonationScore: Float,
    val panicScore: Float,
    val exploitScore: Float,
    val benignScore: Float,
    val matchedTriggers: List<MatchedTrigger>,
    val latencyMs: Long,
    val isNegated: Boolean = false
)

data class Tier2IntentScores(
    val impersonation: Float,
    val panicCoercion: Float,
    val exploitHook: Float,
    val benignAdvisory: Float,
    val latencyMs: Long,
    val pScam: Float = maxOf(impersonation, panicCoercion, exploitHook),
    val topArchetype: String? = null,
    val topArchetypeProb: Float = 0f,
    val hasTransformerOutputs: Boolean = false
)

data class ScamVerdict(
    val riskLevel: RiskLevel,
    val riskScore: Float,
    val activeStage: TacticStage,
    val oneLineReason: String,
    val matchedTriggers: List<String>,
    val tier1LatencyMs: Long = 0L,
    val tier2LatencyMs: Long = 0L,
    val evaluatedAtNanos: Long,
    val alertTitle: String = "SCAM ALERT — HIGH-RISK FRAUD DETECTED",
    val currentTurnTriggers: List<String> = matchedTriggers
)

interface ScamDetector {
    suspend fun initialize()
    suspend fun evaluate(
        canonicalText: String,
        rawText: String,
        acousticStressScore: Float,
        timestampMs: Long
    ): ScamVerdict
    fun resetSession()
    fun release()
}
