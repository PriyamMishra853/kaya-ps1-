package com.kaya.scamshield.scam

/**
 * Generates concise, grounded one-line explanations (<= 115 chars) and threat-specific
 * alert titles strictly from detected authority claims, coercion tactics, exploit hooks,
 * and active stage/archetype evidence. Zero LLM hallucination risk.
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

    private val ARCHETYPE_AUTHORITIES = mapOf(
        "Bank_KYC_OTP" to "Bank / KYC Desk",
        "Digital_Arrest_Police" to "Police / CBI",
        "Courier_Customs_Drugs" to "Courier / Customs",
        "ScreenShare_UPI_Trap" to "Support Desk",
        "Electricity_Utility" to "Electricity Dept",
        "Tax_Challan_Threat" to "Tax / Traffic Dept",
        "Job_Task_Scam" to "HR / Job Desk",
        "Lottery_Reward_Scam" to "Prize / Lottery Desk"
    )

    private val ARCHETYPE_PANICS = mapOf(
        "Bank_KYC_OTP" to "account-block threat",
        "Digital_Arrest_Police" to "digital arrest threat",
        "Courier_Customs_Drugs" to "seized-parcel threat",
        "ScreenShare_UPI_Trap" to "urgent verification pressure",
        "Electricity_Utility" to "power-cut threat",
        "Tax_Challan_Threat" to "penalty / legal threat",
        "Job_Task_Scam" to "closing-slot urgency",
        "Lottery_Reward_Scam" to "expiring-prize pressure"
    )

    private val ARCHETYPE_EXPLOITS = mapOf(
        "Bank_KYC_OTP" to "OTP / PIN",
        "Digital_Arrest_Police" to "security deposit transfer",
        "Courier_Customs_Drugs" to "clearance payment",
        "ScreenShare_UPI_Trap" to "screen-sharing app / UPI PIN",
        "Electricity_Utility" to "immediate bill transfer",
        "Tax_Challan_Threat" to "fine / APK install",
        "Job_Task_Scam" to "upfront registration fee",
        "Lottery_Reward_Scam" to "processing fee / OTP"
    )

    fun headline(
        riskLevel: RiskLevel,
        snapshot: RollingTacticSnapshot,
        predictedArchetype: String? = null,
        reason: String = ""
    ): String {
        if (riskLevel == RiskLevel.SAFE) {
            return "SHIELD ACTIVE — SAFE"
        }

        val sig = buildSignalCorpus(snapshot, predictedArchetype, reason)
        val hasScreenShare = containsAny(
            sig,
            "anydesk", "teamviewer", "quicksupport", "screen-shar", "screen shar",
            "remote access", "apk", "screenshare_upi_trap"
        )
        val hasCourierDrugs = containsAny(
            sig,
            "fedex", "dhl", "bluedart", "courier", "customs", "drugs", "mdma",
            "narcotics", "parcel", "seize", "contraband", "courier_customs_drugs"
        )
        val hasPoliceArrest = containsAny(
            sig,
            "digital-arrest", "digital arrest", "arrest", "warrant", "cbi", "police",
            "cyber", "giraftari", "fir", "custody", "digital_arrest_police"
        )
        val hasUtility = containsAny(
            sig,
            "electricity", "bijli", "bses", "tpddl", "msedcl", "tata power",
            "power-cut", "power-disconnection", "utility", "electricity_utility"
        )
        val hasTaxOrChallan = containsAny(
            sig,
            "challan", "echallan", "income tax", "traffic", "tax_challan_threat"
        )
        val hasJobOrLottery = containsAny(
            sig,
            "registration fee", "processing tax", "lottery", "prize", "job_task_scam", "lottery_reward_scam"
        )
        val hasOtpPin = containsAny(
            sig,
            "otp", "atm pin", "mpin", "cvv", "password", "kyc", "account-block", "bank_kyc_otp"
        )
        val hasMoneyTransfer = containsAny(
            sig,
            "upi", "deposit", "transfer", "collect", "safe-account", "clearance fee", "fine"
        )

        if (riskLevel == RiskLevel.CAUTION) {
            return when {
                hasScreenShare -> "CAUTION — SUSPICIOUS REMOTE APP REQUEST"
                hasCourierDrugs && hasPoliceArrest -> "CAUTION — UNVERIFIED PARCEL & POLICE CLAIM"
                hasPoliceArrest -> "CAUTION — UNVERIFIED POLICE / LEGAL CLAIM"
                hasCourierDrugs -> "CAUTION — SUSPICIOUS PARCEL / CUSTOMS CLAIM"
                hasUtility -> "CAUTION — VERIFY UTILITY / POWER CLAIM"
                hasTaxOrChallan -> "CAUTION — VERIFY TAX / CHALLAN CLAIM"
                hasMoneyTransfer -> "CAUTION — VERIFY PAYMENT / UPI REQUEST"
                hasOtpPin -> "CAUTION — VERIFY BANK / KYC CLAIM"
                else -> "CAUTION — SUSPICIOUS CALL CUE"
            }
        }

        return when {
            hasCourierDrugs && hasPoliceArrest -> "SCAM ALERT — FAKE COURIER & POLICE THREAT"
            hasPoliceArrest -> "SCAM ALERT — FAKE POLICE / DIGITAL ARREST"
            hasUtility -> "SCAM ALERT — FAKE UTILITY / POWER-CUT THREAT"
            hasTaxOrChallan -> "SCAM ALERT — FAKE TAX / E-CHALLAN THREAT"
            hasScreenShare -> "SCAM ALERT — DO NOT INSTALL / SCREEN-SHARE"
            hasCourierDrugs -> "SCAM ALERT — FAKE COURIER / PARCEL THREAT"
            hasJobOrLottery -> "SCAM ALERT — FAKE OFFER / FEE TRAP"
            hasOtpPin && !hasMoneyTransfer -> "SCAM ALERT — DO NOT SHARE OTP / PIN"
            hasMoneyTransfer && !hasOtpPin -> "SCAM ALERT — DO NOT SEND MONEY / UPI PIN"
            hasOtpPin -> "SCAM ALERT — DO NOT SHARE OTP OR PAY"
            else -> "SCAM ALERT — HIGH-RISK FRAUD DETECTED"
        }
    }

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

        val authorityLabels = snapshot.recentTriggers
            .filter { it.category == "IMPERSONATION" }
            .map { it.label }
            .distinct()
            .take(2)
        val tier1Authority = when (authorityLabels.size) {
            0 -> null
            1 -> authorityLabels[0]
            else -> {
                val combined = "${authorityLabels[0]} / ${authorityLabels[1]}"
                if (combined.length <= 32) combined else authorityLabels[0]
            }
        }

        val panicTriggers = snapshot.recentTriggers.filter { it.category == "PANIC_COERCION" }
        val tier1Panic = (
            panicTriggers.firstOrNull { it.phrase != "turant" && it.phrase != "do ghante mein" }
                ?: panicTriggers.firstOrNull()
            )?.label

        val exploitLabels = snapshot.recentTriggers
            .filter { it.category == "EXPLOIT_HOOK" }
            .map { cleanExploitLabel(it.label) }
            .distinct()
            .take(2)
        val tier1Exploit = when (exploitLabels.size) {
            0 -> null
            1 -> exploitLabels[0]
            else -> "${exploitLabels[0]} / ${exploitLabels[1]}"
        }

        val authority = tier1Authority
            ?: if (snapshot.impersonation >= 0.48f) ARCHETYPE_AUTHORITIES[predictedArchetype] else null
        val panic = tier1Panic
            ?: if (snapshot.panicCoercion >= 0.48f) {
                ARCHETYPE_PANICS[predictedArchetype] ?: "urgent threat / coercion"
            } else null
        val exploit = tier1Exploit
            ?: if (snapshot.exploitHook >= 0.50f) {
                ARCHETYPE_EXPLOITS[predictedArchetype] ?: "sensitive details / money"
            } else null

        if (riskLevel == RiskLevel.CAUTION) {
            val cautionSentence = when {
                authority != null && panic != null ->
                    "Caution: $authority claim paired with $panic — verify independently."
                authority != null && exploit != null ->
                    "Caution: $authority claim asking for $exploit — verify independently."
                panic != null ->
                    "Caution: high-pressure $panic detected — verify caller before acting."
                exploit != null ->
                    "Caution: unverified request for $exploit — do not share or pay."
                authority != null ->
                    "Caution: unverified $authority claim — confirm on official number."
                predictedArchetype != null && ARCHETYPE_EXPLANATIONS.containsKey(predictedArchetype) ->
                    "Caution: possible ${ARCHETYPE_AUTHORITIES[predictedArchetype] ?: "scam"} cue — verify caller."
                else ->
                    "Caution: suspicious pressure cue — verify caller independently."
            }
            return clamp115(cautionSentence)
        }

        val sentence = when {
            authority != null && exploit != null && panic != null ->
                "Claims $authority, uses $panic, and asks for $exploit."
            authority != null && exploit != null ->
                "Claims $authority and asks for $exploit."
            exploit != null && panic != null ->
                "Uses $panic and asks for $exploit."
            authority != null && panic != null ->
                "Claims $authority using $panic."
            exploit != null ->
                "Suspicious demand for $exploit during live call."
            panic != null ->
                "High-pressure $panic detected during call."
            predictedArchetype != null && ARCHETYPE_EXPLANATIONS.containsKey(predictedArchetype) ->
                ARCHETYPE_EXPLANATIONS.getValue(predictedArchetype)
            else ->
                "High-confidence scam coercion pattern detected on call."
        }

        return clamp115(sentence)
    }

    private fun cleanExploitLabel(label: String): String {
        return label
            .removeSuffix(" request")
            .removeSuffix(" demand")
            .trim()
    }

    private fun buildSignalCorpus(
        snapshot: RollingTacticSnapshot,
        predictedArchetype: String?,
        reason: String
    ): String {
        val triggerText = snapshot.recentTriggers.joinToString(" ") { "${it.phrase} ${it.label}" }
        return "$triggerText ${predictedArchetype.orEmpty()} $reason".lowercase()
    }

    private fun containsAny(corpus: String, vararg needles: String): Boolean {
        return needles.any { corpus.contains(it) }
    }

    private fun clamp115(text: String): String {
        return if (text.length <= 115) text else text.take(112) + "..."
    }
}
