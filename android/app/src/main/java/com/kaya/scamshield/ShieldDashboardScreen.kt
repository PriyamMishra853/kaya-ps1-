package com.kaya.scamshield

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kaya.scamshield.audio.LiveMicSourcePreference
import com.kaya.scamshield.scam.RiskLevel
import com.kaya.scamshield.scam.TacticStage

private val BgCanvas = Color(0xFF0A101D)
private val CardSurface = Color(0xFF131C31)
private val CardBorder = Color(0xFF233252)
private val SafeEmerald = Color(0xFF10B981)
private val CautionAmber = Color(0xFFF59E0B)
private val DangerCrimson = Color(0xFFEF4444)
private val AccentCyan = Color(0xFF22D3EE)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF94A3B8)

@Composable
fun ShieldDashboardScreen(
    state: ShieldUiState,
    pickedContactPhone: String?,
    onRequestMicPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestSmsPermission: () -> Unit,
    onPickContact: () -> Unit,
    onOpenGuardianSetup: () -> Unit,
    onSaveGuardianConfig: (GuardianConfig) -> Unit,
    onSendTestGuardianSms: (GuardianConfig) -> Unit,
    onSkipGuardianSetup: () -> Unit,
    onSelectMode: (ShieldOperatingMode) -> Unit,
    onSelectScenario: (String) -> Unit,
    onSelectMicSource: (LiveMicSourcePreference) -> Unit,
    onSelectAsrLanguage: (String) -> Unit,
    onToggleWhisperDemo: (Boolean) -> Unit,
    onTogglePlayAloud: (Boolean) -> Unit,
    onStartLive: () -> Unit,
    onStartDemo: () -> Unit,
    onStopAndWipe: () -> Unit,
    onClearBenchmarks: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.showGuardianSetup) {
        GuardianSetupDialog(
            initialConfig = state.guardianConfig,
            pickedPhoneFromContacts = pickedContactPhone,
            hasSmsPermission = state.hasSmsPermission,
            statusMessage = state.guardianStatusMessage,
            onPickContact = onPickContact,
            onRequestSmsPermission = onRequestSmsPermission,
            onSendTestSms = onSendTestGuardianSms,
            onSave = onSaveGuardianConfig,
            onSkip = onSkipGuardianSetup
        )
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = BgCanvas
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                TopHeaderBar(state = state, onOpenGuardianSetup = onOpenGuardianSetup)
            }

            if (!state.hasMicPermission || !state.hasOverlayPermission || !state.hasNotificationPermission) {
                item {
                    PermissionsCard(
                        state = state,
                        onRequestMic = onRequestMicPermission,
                        onRequestOverlay = onRequestOverlayPermission,
                        onRequestNotif = onRequestNotificationPermission
                    )
                }
            }

            item {
                RiskVerdictHeroCard(
                    state = state,
                    onSelectMicSource = onSelectMicSource
                )
            }

            item {
                ControlModeCard(
                    state = state,
                    onSelectMode = onSelectMode,
                    onSelectScenario = onSelectScenario,
                    onSelectMicSource = onSelectMicSource,
                    onSelectAsrLanguage = onSelectAsrLanguage,
                    onToggleWhisperDemo = onToggleWhisperDemo,
                    onTogglePlayAloud = onTogglePlayAloud,
                    onStartLive = onStartLive,
                    onStartDemo = onStartDemo,
                    onStopAndWipe = onStopAndWipe
                )
            }

            item {
                TranscriptConsoleCard(
                    state = state,
                    onWipe = onStopAndWipe
                )
            }

            item {
                ExpandableDiagnosticsCard(
                    state = state,
                    onClearBenchmarks = onClearBenchmarks
                )
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun TopHeaderBar(
    state: ShieldUiState,
    onOpenGuardianSetup: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = SafeEmerald.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SafeEmerald.copy(alpha = 0.45f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = SafeEmerald,
                        modifier = Modifier
                            .padding(7.dp)
                            .size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Live Scam-Call Shield",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "100% On-Device Hinglish Call Guard",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    modifier = Modifier.clickable(onClick = onOpenGuardianSetup),
                    shape = RoundedCornerShape(20.dp),
                    color = if (state.guardianConfig.isConfigured) Color(0xFF064E3B) else Color(0xFF1E293B),
                    border = BorderStroke(
                        1.dp,
                        if (state.guardianConfig.isConfigured) SafeEmerald else CardBorder
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = if (state.guardianConfig.isConfigured) SafeEmerald else AccentCyan,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (state.guardianConfig.isConfigured) "Guardian ON" else "Guardian",
                            color = TextPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (state.privacyAudit.zeroInternetPermission) Color(0xFF064E3B) else Color(0xFF7F1D1D),
                    border = BorderStroke(
                        1.dp,
                        if (state.privacyAudit.zeroInternetPermission) SafeEmerald else DangerCrimson
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = if (state.privacyAudit.zeroInternetPermission) SafeEmerald else DangerCrimson,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (state.privacyAudit.zeroInternetPermission) "OFFLINE" else "NET!",
                            color = TextPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionsCard(
    state: ShieldUiState,
    onRequestMic: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestNotif: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CautionAmber.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Permissions Needed for Live Call Shield",
                color = CautionAmber,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (!state.hasMicPermission) {
                    OutlinedButton(onClick = onRequestMic, modifier = Modifier.weight(1f)) {
                        Text("Grant Mic", fontSize = 11.sp, color = TextPrimary)
                    }
                }
                if (!state.hasOverlayPermission) {
                    OutlinedButton(onClick = onRequestOverlay, modifier = Modifier.weight(1f)) {
                        Text("Allow Overlay", fontSize = 11.sp, color = TextPrimary)
                    }
                }
                if (!state.hasNotificationPermission) {
                    OutlinedButton(onClick = onRequestNotif, modifier = Modifier.weight(1f)) {
                        Text("Allow Alerts", fontSize = 11.sp, color = TextPrimary)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RiskVerdictHeroCard(
    state: ShieldUiState,
    onSelectMicSource: (LiveMicSourcePreference) -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = when {
            state.riskLevel == RiskLevel.HIGH_RISK -> Color(0xFF450A0A)
            state.riskLevel == RiskLevel.CAUTION -> Color(0xFF451A03)
            state.deadMicDetected -> Color(0xFF2D1E07)
            else -> Color(0xFF062E24)
        },
        label = "riskBg"
    )
    val accentColor by animateColorAsState(
        targetValue = when {
            state.riskLevel == RiskLevel.HIGH_RISK -> DangerCrimson
            state.riskLevel == RiskLevel.CAUTION -> CautionAmber
            state.deadMicDetected -> CautionAmber
            else -> SafeEmerald
        },
        label = "riskAccent"
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = BorderStroke(1.5.dp, accentColor),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (state.riskLevel == RiskLevel.SAFE && !state.deadMicDetected) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.Warning
                        },
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            state.riskLevel == RiskLevel.HIGH_RISK -> "SCAM RISK DETECTED"
                            state.riskLevel == RiskLevel.CAUTION -> "CAUTION — SUSPICIOUS"
                            state.deadMicDetected -> "NO CALL AUDIO DETECTED"
                            state.isShieldActive -> "SHIELD ACTIVE — SAFE"
                            else -> "SHIELD READY"
                        },
                        color = accentColor,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                }

                val badgeText = state.latestMeasurement?.let {
                    "${it.latencyMs}ms ${if (it.withinSla) "SLA" else "SLOW"}"
                } ?: "${(state.riskScore * 100).toInt()}% risk"

                Surface(
                    color = accentColor.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Live Voice Line / Low-Mid-High Pitch Visualizer
            VoiceWaveformVisualizer(
                isActive = state.isShieldActive,
                deadMicDetected = state.deadMicDetected,
                voiceEnergy = state.voiceEnergy,
                lowBandEnergy = state.lowBandEnergy,
                midBandEnergy = state.midBandEnergy,
                highBandEnergy = state.highBandEnergy,
                riskLevel = state.riskLevel
            )

            // Dead-Mic instant remediation bar
            if (state.deadMicDetected && state.isShieldActive) {
                Surface(
                    color = Color(0x66451A03),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CautionAmber.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = state.audioHealthDetail,
                            color = Color(0xFFFDE68A),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Try switching capture source:",
                            color = TextMuted,
                            fontSize = 10.sp
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                LiveMicSourcePreference.VOICE_COMMUNICATION,
                                LiveMicSourcePreference.CAMCORDER,
                                LiveMicSourcePreference.MIC,
                                LiveMicSourcePreference.VOICE_RECOGNITION
                            ).forEach { pref ->
                                val picked = state.selectedMicSource == pref
                                Surface(
                                    modifier = Modifier.clickable { onSelectMicSource(pref) },
                                    color = if (picked) CautionAmber.copy(alpha = 0.28f) else Color(0xFF0F172A),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, if (picked) CautionAmber else CardBorder)
                                ) {
                                    Text(
                                        text = pref.displayName,
                                        color = TextPrimary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Actionable 1-line explanation
            Text(
                text = state.oneLineReason,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            state.guardianStatusMessage?.let { msg ->
                Text(
                    text = msg,
                    color = AccentCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // 3-Stage Tactic Escalation Stepper
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TacticStagePill("Authority", state.activeStage.ordinal >= TacticStage.S1_IMPERSONATION.ordinal, accentColor, Modifier.weight(1f))
                TacticStagePill("Panic / Threat", state.activeStage.ordinal >= TacticStage.S2_PANIC_COERCION.ordinal, accentColor, Modifier.weight(1f))
                TacticStagePill("OTP / App", state.activeStage.ordinal >= TacticStage.S3_EXPLOIT_HOOK.ordinal, accentColor, Modifier.weight(1f))
            }

            if (state.matchedTriggers.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.matchedTriggers.forEach { trigger ->
                        Surface(
                            color = Color.Black.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = trigger.uppercase(),
                                color = TextPrimary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TacticStagePill(label: String, active: Boolean, activeColor: Color, modifier: Modifier) {
    Surface(
        modifier = modifier,
        color = if (active) activeColor.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.25f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (active) activeColor else CardBorder)
    ) {
        Text(
            text = label,
            color = if (active) TextPrimary else TextMuted,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun ControlModeCard(
    state: ShieldUiState,
    onSelectMode: (ShieldOperatingMode) -> Unit,
    onSelectScenario: (String) -> Unit,
    onSelectMicSource: (LiveMicSourcePreference) -> Unit,
    onSelectAsrLanguage: (String) -> Unit,
    onToggleWhisperDemo: (Boolean) -> Unit,
    onTogglePlayAloud: (Boolean) -> Unit,
    onStartLive: () -> Unit,
    onStartDemo: () -> Unit,
    onStopAndWipe: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModeChip(
                    title = "Live Call Shield",
                    selected = state.mode == ShieldOperatingMode.LIVE_SPEAKERPHONE,
                    onClick = { onSelectMode(ShieldOperatingMode.LIVE_SPEAKERPHONE) },
                    modifier = Modifier.weight(1f)
                )
                ModeChip(
                    title = "Demo Calls (Test)",
                    selected = state.mode == ShieldOperatingMode.DETERMINISTIC_DEMO,
                    onClick = { onSelectMode(ShieldOperatingMode.DETERMINISTIC_DEMO) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.mode == ShieldOperatingMode.LIVE_SPEAKERPHONE) {
                if (state.isTelephonyCallActive) {
                    Surface(
                        color = Color(0xFF172554),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFF3B82F6))
                    ) {
                        Text(
                            text = "Phone call active — keep Speakerphone ON so the mic captures the caller cleanly (hardware AEC is disabled).",
                            color = Color(0xFFBFDBFE),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                } else {
                    Text(
                        text = "Turn on Speakerphone during a phone or VoIP call and tap below. Works 100% offline.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }

                // Compact Hinglish ASR Language + Mic Source Quick-Tuner
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ASR Language:", color = TextMuted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("" to "Auto", "en" to "EN", "hi" to "HI").forEach { (code, label) ->
                            val selected = state.asrLanguageCode == code
                            Surface(
                                modifier = Modifier.clickable { onSelectAsrLanguage(code) },
                                color = if (selected) AccentCyan.copy(alpha = 0.2f) else Color(0xFF0F172A),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) AccentCyan else CardBorder)
                            ) {
                                Text(
                                    text = label,
                                    color = TextPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = if (state.isShieldActive) onStopAndWipe else onStartLive,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isShieldActive) DangerCrimson else SafeEmerald
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = if (state.isShieldActive) Icons.Default.Stop else Icons.Default.Call,
                        contentDescription = null,
                        tint = if (state.isShieldActive) Color.White else Color(0xFF04120E),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.isShieldActive) "Stop & Wipe Live Shield" else "Activate Live Call Shield",
                        color = if (state.isShieldActive) Color.White else Color(0xFF04120E),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }

                // Mic fallback strip always reachable if needed
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mic:", color = TextMuted, fontSize = 10.sp)
                    LiveMicSourcePreference.entries.forEach { pref ->
                        val picked = state.selectedMicSource == pref
                        Surface(
                            modifier = Modifier.clickable { onSelectMicSource(pref) },
                            color = if (picked) Color(0xFF1D4ED8).copy(alpha = 0.35f) else Color(0xFF0F172A),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (picked) Color(0xFF60A5FA) else CardBorder)
                        ) {
                            Text(
                                text = pref.displayName,
                                color = TextPrimary,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Pick any offline recorded call scenario to test detection:",
                    color = TextMuted,
                    fontSize = 12.sp
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.scenarios.forEach { sc ->
                        val selected = sc.id == state.selectedScenarioId
                        val badgeColor = if (sc.expectAlert) DangerCrimson else SafeEmerald
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectScenario(sc.id) },
                            color = if (selected) Color(0xFF1E293B) else Color(0xFF0F172A),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (selected) Color(0xFF38BDF8) else CardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sc.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(sc.description, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    color = badgeColor.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = if (sc.expectAlert) "SCAM" else "NORMAL",
                                        color = badgeColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Play Call Audio on Speaker", color = TextMuted, fontSize = 12.sp)
                    Switch(checked = state.playDemoAudioAloud, onCheckedChange = onTogglePlayAloud)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Use On-Device Whisper AI on Demo", color = TextMuted, fontSize = 12.sp)
                    Switch(checked = state.useWhisperOnDemoWav, onCheckedChange = onToggleWhisperDemo)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onStartDemo,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (state.isShieldActive) "Restart Selected Demo" else "Play & Test Selected Call",
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (state.isShieldActive) {
                        OutlinedButton(onClick = onStopAndWipe, modifier = Modifier.height(46.dp)) {
                            Icon(Icons.Default.Stop, contentDescription = null, tint = DangerCrimson)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeChip(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        color = if (selected) Color(0xFF1D4ED8) else Color(0xFF0F172A),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) Color(0xFF60A5FA) else CardBorder)
    ) {
        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TranscriptConsoleCard(state: ShieldUiState, onWipe: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Live Hinglish Transcript", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier
                        .clickable(onClick = onWipe)
                        .padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Wipe", color = TextMuted, fontSize = 11.sp)
                }
            }

            if (state.transcriptEntries.isEmpty()) {
                Text(
                    text = "Ephemeral RAM only — nothing is saved or uploaded. Start Live Shield or a Demo call to view live speech.",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            } else {
                state.transcriptEntries.forEach { entry ->
                    val flagged = entry.matchedTriggers.isNotEmpty()
                    Surface(
                        color = if (flagged) Color(0x33EF4444) else Color(0xFF0F172A),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (flagged) DangerCrimson.copy(alpha = 0.5f) else CardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (flagged) DangerCrimson else SafeEmerald)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${entry.timestampMs}ms",
                                        color = TextMuted,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                            Text(text = entry.text, color = TextPrimary, fontSize = 13.sp)
                            if (flagged) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    entry.matchedTriggers.forEach { trig ->
                                        Surface(
                                            color = DangerCrimson.copy(alpha = 0.25f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = trig.uppercase(),
                                                color = Color(0xFFFCA5A5),
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpandableDiagnosticsCard(
    state: ShieldUiState,
    onClearBenchmarks: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pipeline Diagnostics & Latency Proof",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${state.privacyAudit.modelsVerifiedCount}/${state.privacyAudit.totalModelsExpected} local models • ${state.audioSourceName} • ${if (state.allMeasurements.isNotEmpty()) "${state.allMeasurements.size} SLA logs" else "Tap to expand"}",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = TextMuted
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.thermalThrottled) {
                        Text("THERMAL THROTTLE ACTIVE", color = CautionAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("Audio: ${state.audioHealthDetail}", color = TextMuted, fontSize = 11.sp)
                    Text("ASR: ${state.asrHealthDetail}", color = TextMuted, fontSize = 11.sp)
                    Text(
                        text = "Privacy: 0 network permissions • Cellular-only Guardian SMS (${if (state.guardianConfig.isConfigured) "ON" else "OFF"})",
                        color = TextMuted,
                        fontSize = 11.sp
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("VAD", color = TextMuted, fontSize = 11.sp, modifier = Modifier.width(52.dp))
                        LinearProgressIndicator(
                            progress = { state.vadSpeechProb.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = SafeEmerald,
                            trackColor = Color(0xFF1E293B)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Stress", color = TextMuted, fontSize = 11.sp, modifier = Modifier.width(52.dp))
                        LinearProgressIndicator(
                            progress = { state.acousticStress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = CautionAmber,
                            trackColor = Color(0xFF1E293B)
                        )
                    }

                    if (state.allMeasurements.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Measured Alert Latency (< 3000ms SLA)", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Clear",
                                color = AccentCyan,
                                fontSize = 11.sp,
                                modifier = Modifier.clickable(onClick = onClearBenchmarks)
                            )
                        }
                        state.allMeasurements.forEach { m ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${m.scenarioId} (${m.triggerId})", color = TextMuted, fontSize = 11.sp)
                                Text(
                                    text = "${m.latencyMs} ms • ${if (m.withinSla) "PASS" else "FAIL"}",
                                    color = if (m.withinSla) SafeEmerald else DangerCrimson,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
