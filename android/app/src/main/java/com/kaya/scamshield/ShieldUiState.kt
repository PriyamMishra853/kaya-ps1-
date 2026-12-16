package com.kaya.scamshield

import com.kaya.scamshield.benchmark.DemoScenario
import com.kaya.scamshield.benchmark.LatencyMeasurement
import com.kaya.scamshield.scam.RiskLevel
import com.kaya.scamshield.scam.TacticStage

enum class ShieldOperatingMode {
    LIVE_SPEAKERPHONE,
    DETERMINISTIC_DEMO
}

data class TranscriptUiItem(
    val id: String,
    val text: String,
    val timestampMs: Long,
    val isPartial: Boolean,
    val matchedTriggers: List<String>
)

data class PrivacyAuditReport(
    val zeroInternetPermission: Boolean,
    val internetPermissionsFound: List<String>,
    val modelsVerifiedCount: Int,
    val totalModelsExpected: Int
)

data class ShieldUiState(
    val isShieldActive: Boolean = false,
    val mode: ShieldOperatingMode = ShieldOperatingMode.DETERMINISTIC_DEMO,
    val useWhisperOnDemoWav: Boolean = false,
    val playDemoAudioAloud: Boolean = false,
    val scenarios: List<DemoScenario> = emptyList(),
    val selectedScenarioId: String = "scam_bank_otp",
    val riskLevel: RiskLevel = RiskLevel.SAFE,
    val riskScore: Float = 0f,
    val activeStage: TacticStage = TacticStage.S0_NEUTRAL,
    val oneLineReason: String = "Ready — tap Start Shield or run a stage demo scenario.",
    val matchedTriggers: List<String> = emptyList(),
    val transcriptEntries: List<TranscriptUiItem> = emptyList(),
    val vadSpeechProb: Float = 0f,
    val acousticStress: Float = 0f,
    val audioHealthDetail: String = "Idle",
    val asrHealthDetail: String = "Idle",
    val thermalThrottled: Boolean = false,
    val latestMeasurement: LatencyMeasurement? = null,
    val allMeasurements: List<LatencyMeasurement> = emptyList(),
    val privacyAudit: PrivacyAuditReport = PrivacyAuditReport(
        zeroInternetPermission = true,
        internetPermissionsFound = emptyList(),
        modelsVerifiedCount = 0,
        totalModelsExpected = 4
    ),
    val hasMicPermission: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val hasNotificationPermission: Boolean = true
)
