package com.kaya.scamshield.scam

/**
 * Generates concise, grounded one-line explanations (<= 115 chars) strictly from detected
 * authority claims, coercion tactics, and exploit hooks. Zero LLM hallucination risk.
 */
object OneLineExplainer {

    private val ARCHETYPE_EXPLANATIONS = mapOf(
        "Bank_KYC_OTP" to "Bank/KYC impersonation pressuring for OTP, PIN, or urgent verification.",
        "Digital_Arrest_Police" to "Fake Police/CBI/Court threat demanding money or 'digital arrest' clearance.",
        "Courier_Customs_Drugs" to "Fake courier/customs claim about seized parcel or drugs demanding payment.",
        "ScreenShare_UPI_Trap" to "Urgent pressure to install screen-sharing app or approve a UPI/PIN transfer.",
        "Electricity_Utility" to "Utility disconnection threat pushing immediate payment or callback.",
        "Tax_Challan_Threat" to "Fake tax/e-challan demand using penalty or confiscation pressure.",
        "Job_Task_Scam" to "Suspicious job/task offer asking upfront registration fee or payment.",
        "Lottery_Reward_Scam" to "Fake prize/lottery claim asking fee or personal details to unlock reward."
    )

    fun explain(
        riskLevel: RiskLevel,
        snapshot: RollingTacticSnapshot,
        predictedArchetype: String? = null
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
                val first = exploitLabels[0].removeSuffix(" screen-share request").removeSuffix(" request")
                val second = exploitLabels[1].removeSuffix(" request")
                if (exploitLabels[0].contains("screen-share")) {
                    "$first / $second"
                } else {
                    "$first / $second request"
                }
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
            predictedArchetype != null && ARCHETYPE_EXPLANATIONS.containsKey(predictedArchetype) ->
                ARCHETYPE_EXPLANATIONS.getValue(predictedArchetype)
            riskLevel == RiskLevel.HIGH_RISK ->
                "High-confidence social engineering pattern detected."
            else ->
                "Possible impersonation or urgency cue — verify caller independently."
        }

        return if (sentence.length <= 115) sentence else sentence.take(112) + "..."
    }
}
