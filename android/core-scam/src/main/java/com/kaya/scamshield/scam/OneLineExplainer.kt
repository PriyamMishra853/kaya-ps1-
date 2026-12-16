package com.kaya.scamshield.scam

/**
 * Generates concise, grounded one-line explanations (<= 115 chars) strictly from detected
 * authority claims, coercion tactics, and exploit hooks. Zero LLM hallucination risk.
 */
object OneLineExplainer {

    fun explain(
        riskLevel: RiskLevel,
        snapshot: RollingTacticSnapshot
    ): String {
        if (riskLevel == RiskLevel.SAFE) {
            return if (snapshot.benignAdvisory >= 0.45f) {
                "Routine reminder or anti-fraud advisory detected — no scam pressure."
            } else {
                "No scam markers detected — conversation looks normal."
            }
        }

        val authority = snapshot.recentTriggers
            .firstOrNull { it.category == "IMPERSONATION" }
            ?.label

        val panic = snapshot.recentTriggers
            .firstOrNull { it.category == "PANIC_COERCION" }
            ?.label

        val exploitLabels = snapshot.recentTriggers
            .filter { it.category == "EXPLOIT_HOOK" }
            .map { it.label }
            .distinct()
            .take(2)
        val exploit = when (exploitLabels.size) {
            0 -> null
            1 -> exploitLabels[0]
            else -> {
                val first = exploitLabels[0].removeSuffix(" request")
                val second = exploitLabels[1].removeSuffix(" request")
                "$first / $second request"
            }
        }

        val sentence = when {
            authority != null && exploit != null && panic != null ->
                "Impersonates $authority & pressures $exploit under $panic."
            authority != null && exploit != null ->
                "Impersonates $authority & demands $exploit."
            exploit != null && panic != null ->
                "Uses $panic to demand $exploit."
            authority != null && panic != null ->
                "Impersonates $authority using $panic."
            exploit != null ->
                "Suspicious $exploit detected during live call."
            panic != null ->
                "High-pressure $panic detected during call."
            riskLevel == RiskLevel.HIGH_RISK ->
                "High-confidence social engineering pattern detected."
            else ->
                "Possible impersonation or urgency cue — verify caller independently."
        }

        return if (sentence.length <= 115) sentence else sentence.take(112) + "..."
    }
}
