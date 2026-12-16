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

data class ScamVerdict(
    val riskLevel: RiskLevel,
    val riskScore: Float,
    val activeStage: TacticStage,
    val oneLineReason: String,
    val matchedTriggers: List<String>,
    val evaluatedAtNanos: Long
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
