package com.kaya.scamshield.scam

/**
 * Extracts explicit Indian fraud-domain semantic evidence across English, Hindi, and Romanized Hinglish.
 * Prevents out-of-distribution neural hallucinations on normal everyday speech ("what are you doing",
 * "I am your friend") from poisoning the TacticStateMachine or raising false scam alerts.
 */
internal object FraudDomainGrounding {

    data class GroundingEvidence(
        val hasAuthorityOrAsset: Boolean,
        val hasCoercionOrThreat: Boolean,
        val hasExploitOrTransfer: Boolean,
        val hasStrongExploitOrLegalAnchor: Boolean,
        val axisCount: Int,
        val validatedCorpus: String
    )

    private val AUTHORITY_ASSET_RE = Regex(
        """\b(?:sbi|hdfc|icici|axis|kotak|pnb|rbi|bob|canara|paytm|phonepe|gpay|kyc|pan|aadhaar|bank|account|khata|credit\s+card|debit\s+card|atm\s+card|sim|trai|telecom|cbi|ncb|nia|police|cyber|crime|inspector|officer|vigilance|court|magistrate|customs|narcotics|fedex|dhl|bluedart|parcel|courier|bses|tpddl|msedcl|bijli|electricity|power\s+(?:cut|disconnect\w*|supply|department)|meter|echallan|challan|income\s+tax|tax\s+(?:dept|department|notice|refund|officer)|traffic\s+police|lottery|prize|kbc)\b"""
    )

    private val COERCION_THREAT_RE = Regex(
        """\b(?:block|blocked|band|suspend|suspended|freeze|frozen|deactivate|deactivated|disconnect|disconnected|disconnection|seize|seized|confiscat\w*|arrest|giraftari|digital\s+arrest|warrant|summons|legal|fir|laundering|drugs|mdma|contraband|fake\s+passport|police\s+case|penalty|(?:pay|traffic|court|challan|police|heavy|late)\s+fine|fine\s+(?:bhariye|bhejo|transfer|deposit|payment|amount|dena)|jail|custody|unauthorized|suspicious|compromised|expired|expire|mat\s+batana|disconnect\s+mat|stay\s+on\s+call|phone\s+mat\s+rakhna|camera\s+on|video\s+call|video\s+meeting|skype)\b"""
    )

    private val EXPLOIT_ACTION_RE = Regex(
        """\b(?:otp|pin|mpin|cvv|password|passcode|anydesk|teamviewer|quicksupport|rustdesk|screen\s+share|screen\s+sharing|remote\s+access|apk|security\s+deposit|clearance\s+fee|safe\s+account|processing\s+fee|processing\s+tax|registration\s+fee|upi\s+transfer|collect\s+request|upi|bail|verify|verification|code\s+share|code\s+bata\w*)\b"""
    )

    // Unambiguous fraud anchors where a single axis + neural confirmation can corroborate escalation
    private val STRONG_FRAUD_ANCHOR_RE = Regex(
        """\b(?:digital\s+arrest|arrest\s+warrant|legal\s+summons|video\s+meeting|video\s+call\s+verify|money\s+laundering|illegal\s+drugs|anydesk|teamviewer|quicksupport|rustdesk|screen\s+share|remote\s+access|safe\s+account|collect\s+request|apk\s+download|otp|mpin|upi\s+pin|atm\s+pin|cvv|security\s+deposit|clearance\s+fee|processing\s+tax|registration\s+fee|fine\s+bhariye)\b"""
    )

    private val ARCHETYPE_EVIDENCE: Map<String, Regex> = mapOf(
        "Bank_KYC_OTP" to Regex("""\b(?:bank|sbi|hdfc|icici|axis|kotak|pnb|rbi|bob|kyc|account|khata|card|atm|otp|pin|mpin|cvv|password)\b"""),
        "Digital_Arrest_Police" to Regex("""\b(?:police|cbi|ncb|nia|cyber|inspector|court|magistrate|arrest|giraftari|warrant|summons|legal|fir|trai|telecom|sim|laundering|video\s+call|video\s+meeting|skype)\b"""),
        "Courier_Customs_Drugs" to Regex("""\b(?:fedex|dhl|bluedart|courier|customs|parcel|drugs|mdma|narcotics|contraband|passport|seize|seized)\b"""),
        "ScreenShare_UPI_Trap" to Regex("""\b(?:anydesk|teamviewer|quicksupport|rustdesk|screen|remote|apk|upi|collect|refund|wapas|code)\b"""),
        "Electricity_Utility" to Regex("""\b(?:bses|tpddl|msedcl|bijli|electricity|power|meter|disconnect|disconnection)\b"""),
        "Tax_Challan_Threat" to Regex("""\b(?:income\s+tax|tax\s+(?:dept|department|notice|refund|officer)|challan|echallan|traffic\s+police|penalty|(?:pay|traffic|court|challan)\s+fine|apk)\b"""),
        "Job_Task_Scam" to Regex("""\b(?:job|task|hr|registration|salary|offer|fee)\b"""),
        "Lottery_Reward_Scam" to Regex("""\b(?:lottery|prize|reward|inaam|kbc|processing\s+tax|winner)\b""")
    )

    fun analyze(canonicalClause: String): GroundingEvidence {
        val text = canonicalClause.trim().lowercase()
        if (text.isEmpty()) {
            return GroundingEvidence(false, false, false, false, 0, "")
        }
        val hasAuth = AUTHORITY_ASSET_RE.containsMatchIn(text)
        val hasCoercion = COERCION_THREAT_RE.containsMatchIn(text)
        val hasExploit = EXPLOIT_ACTION_RE.containsMatchIn(text)
        val hasStrong = STRONG_FRAUD_ANCHOR_RE.containsMatchIn(text)
        val count = (if (hasAuth) 1 else 0) + (if (hasCoercion) 1 else 0) + (if (hasExploit) 1 else 0)
        return GroundingEvidence(
            hasAuthorityOrAsset = hasAuth,
            hasCoercionOrThreat = hasCoercion,
            hasExploitOrTransfer = hasExploit,
            hasStrongExploitOrLegalAnchor = hasStrong,
            axisCount = count,
            validatedCorpus = text
        )
    }

    /**
     * Ensures the ONNX predicted archetype is only used in explanations/titles if real words from that
     * fraud domain actually exist in the call transcript or Tier-1 triggers.
     */
    fun validateArchetype(
        predictedArchetype: String?,
        grounding: GroundingEvidence,
        triggers: List<MatchedTrigger>
    ): String? {
        if (predictedArchetype.isNullOrBlank()) return null
        val evidenceRegex = ARCHETYPE_EVIDENCE[predictedArchetype] ?: return null
        if (evidenceRegex.containsMatchIn(grounding.validatedCorpus)) {
            return predictedArchetype
        }
        val triggerCorpus = triggers.joinToString(" ") { "${it.phrase} ${it.label}".lowercase() }
        if (triggerCorpus.isNotBlank() && evidenceRegex.containsMatchIn(triggerCorpus)) {
            return predictedArchetype
        }
        // Fallback: pick whichever archetype actually matches the spoken transcript words
        return ARCHETYPE_EVIDENCE.entries.firstOrNull { (_, re) ->
            re.containsMatchIn(grounding.validatedCorpus) || (triggerCorpus.isNotBlank() && re.containsMatchIn(triggerCorpus))
        }?.key
    }
}
