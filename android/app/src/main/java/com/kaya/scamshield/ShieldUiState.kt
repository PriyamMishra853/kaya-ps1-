package com.kaya.scamshield

import com.kaya.scamshield.audio.LiveMicSourcePreference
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
    val mode: ShieldOperatingMode = ShieldOperatingMode.LIVE_SPEAKERPHONE,
    val useWhisperOnDemoWav: Boolean = false,
    val playDemoAudioAloud: Boolean = true,
    val scenarios: List<DemoScenario> = emptyList(),
    val selectedScenarioId: String = "scam_bank_otp",
    val riskLevel: RiskLevel = RiskLevel.SAFE,
    val riskScore: Float = 0f,
    val activeStage: TacticStage = TacticStage.S0_NEUTRAL,
    val alertTitle: String = "SHIELD READY",
    val oneLineReason: String = "Ready — tap Live Call Shield during calls or test Demo mode.",
    val matchedTriggers: List<String> = emptyList(),
    val transcriptEntries: List<TranscriptUiItem> = emptyList(),
    val uploadedAudioName: String? = null,
    // Live audio, pitch/frequency bands & Dead-Mic watchdog diagnostics
    val vadSpeechProb: Float = 0f,
    val acousticStress: Float = 0f,
    val voiceEnergy: Float = 0f,
    val lowBandEnergy: Float = 0f,
    val midBandEnergy: Float = 0f,
    val highBandEnergy: Float = 0f,
    val deadMicDetected: Boolean = false,
    val audioSourceName: String = "AUTO",
    val selectedMicSource: LiveMicSourcePreference = LiveMicSourcePreference.AUTO,
    val asrLanguageCode: String = "en",
    val isTelephonyCallActive: Boolean = false,
    val audioModeLabel: String = "NORMAL",
    val isSpeakerphoneOn: Boolean = false,
    val isClientSilenced: Boolean = false,
    val headsetConnected: Boolean = false,
    val voiceRmsDb: Float = -60f,
    val audioHealthDetail: String = "Idle",
    val asrHealthDetail: String = "Idle",
    val thermalThrottled: Boolean = false,
    val latestMeasurement: LatencyMeasurement? = null,
    val allMeasurements: List<LatencyMeasurement> = emptyList(),
    val privacyAudit: PrivacyAuditReport = PrivacyAuditReport(
        zeroInternetPermission = true,
        internetPermissionsFound = emptyList(),
        modelsVerifiedCount = 0,
        totalModelsExpected = 6
    ),
    val hasMicPermission: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val hasPhonePermission: Boolean = false,
    val hasSmsPermission: Boolean = false,
    // Skippable Guardian Mode state
    val guardianConfig: GuardianConfig = GuardianConfig(),
    val showGuardianSetup: Boolean = false,
    val guardianStatusMessage: String? = null
)
