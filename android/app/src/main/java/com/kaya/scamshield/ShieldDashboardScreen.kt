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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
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

// Clean Light Color Palette
private val BgCanvas = Color(0xFFF4F6FA)
private val CardSurface = Color(0xFFFFFFFF)
private val SubtleSurface = Color(0xFFF1F5F9)
private val CardBorder = Color(0xFFE2E8F0)
private val BrandBlue = Color(0xFF1D4ED8)
private val SafeEmerald = Color(0xFF059669)
private val SafeBg = Color(0xFFECFDF5)
private val SafeBorder = Color(0xFFA7F3D0)
private val CautionAmber = Color(0xFFD97706)
private val CautionBg = Color(0xFFFFFBEB)
private val CautionBorder = Color(0xFFFDE68A)
private val DangerCrimson = Color(0xFFDC2626)
private val DangerBg = Color(0xFFFEF2F2)
private val DangerBorder = Color(0xFFFECACA)
private val TextPrimary = Color(0xFF0F172A)
private val TextSecondary = Color(0xFF475569)
private val TextMuted = Color(0xFF64748B)

@Composable
fun ShieldDashboardScreen(
    state: ShieldUiState,
    pickedContactPhone: String?,
    onRequestMicPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestPhonePermission: () -> Unit,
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
    onUploadAudio: () -> Unit,
    onSimulateCallerTurn: (String) -> Unit,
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

            if (!state.hasMicPermission || !state.hasOverlayPermission || !state.hasNotificationPermission || !state.hasPhonePermission) {
                item {
                    PermissionsCard(
                        state = state,
                        onRequestMic = onRequestMicPermission,
                        onRequestOverlay = onRequestOverlayPermission,
                        onRequestNotif = onRequestNotificationPermission,
                        onRequestPhone = onRequestPhonePermission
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
                    onUploadAudio = onUploadAudio,
                    onSimulateCallerTurn = onSimulateCallerTurn,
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Surface(
                color = SafeBg,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, SafeBorder)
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
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "On-Device Hinglish Call Guard",
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                modifier = Modifier.clickable(onClick = onOpenGuardianSetup),
                shape = RoundedCornerShape(18.dp),
                color = if (state.guardianConfig.isConfigured) SafeBg else CardSurface,
                border = BorderStroke(1.dp, if (state.guardianConfig.isConfigured) SafeBorder else CardBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = if (state.guardianConfig.isConfigured) SafeEmerald else BrandBlue,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (state.guardianConfig.isConfigured) "Guardian ON" else "Guardian",
                        color = TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (state.privacyAudit.zeroInternetPermission) SafeBg else DangerBg,
                border = BorderStroke(1.dp, if (state.privacyAudit.zeroInternetPermission) SafeBorder else DangerBorder)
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
                        text = if (state.privacyAudit.zeroInternetPermission) "0 NET" else "NET!",
                        color = if (state.privacyAudit.zeroInternetPermission) SafeEmerald else DangerCrimson,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PermissionsCard(
    state: ShieldUiState,
    onRequestMic: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestNotif: () -> Unit,
    onRequestPhone: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CautionBg),
        border = BorderStroke(1.dp, CautionBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Permissions Needed for Live Call Protection",
                color = CautionAmber,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!state.hasMicPermission) {
                    OutlinedButton(onClick = onRequestMic) {
                        Text("Grant Mic", fontSize = 11.sp, color = TextPrimary, maxLines = 1)
                    }
                }
                if (!state.hasPhonePermission) {
                    OutlinedButton(onClick = onRequestPhone) {
                        Text("Call State", fontSize = 11.sp, color = TextPrimary, maxLines = 1)
                    }
                }
                if (!state.hasOverlayPermission) {
                    OutlinedButton(onClick = onRequestOverlay) {
                        Text("Allow Overlay", fontSize = 11.sp, color = TextPrimary, maxLines = 1)
                    }
                }
                if (!state.hasNotificationPermission) {
                    OutlinedButton(onClick = onRequestNotif) {
                        Text("Allow Alerts", fontSize = 11.sp, color = TextPrimary, maxLines = 1)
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
            state.riskLevel == RiskLevel.HIGH_RISK -> DangerBg
            state.riskLevel == RiskLevel.CAUTION -> CautionBg
            state.deadMicDetected -> CautionBg
            state.isShieldActive -> SafeBg
            else -> CardSurface
        },
        label = "riskBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            state.riskLevel == RiskLevel.HIGH_RISK -> DangerBorder
            state.riskLevel == RiskLevel.CAUTION -> CautionBorder
            state.deadMicDetected -> CautionBorder
            state.isShieldActive -> SafeBorder
            else -> CardBorder
        },
        label = "riskBorder"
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
        border = BorderStroke(1.2.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (state.riskLevel == RiskLevel.SAFE && !state.deadMicDetected) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.Warning
                        },
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            state.riskLevel == RiskLevel.HIGH_RISK -> state.alertTitle
                            state.riskLevel == RiskLevel.CAUTION -> state.alertTitle
                            state.deadMicDetected -> "NO CALL AUDIO DETECTED"
                            state.isShieldActive -> "SHIELD ACTIVE — SAFE"
                            else -> "SHIELD READY"
                        },
                        color = accentColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val badgeText = state.latestMeasurement?.let {
                    "${it.latencyMs}ms ${if (it.withinSla) "SLA" else "SLOW"}"
                } ?: "${(state.riskScore * 100).toInt()}% risk"

                Surface(
                    color = accentColor.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            VoiceWaveformVisualizer(
                isActive = state.isShieldActive,
                deadMicDetected = state.deadMicDetected,
                voiceEnergy = state.voiceEnergy,
                lowBandEnergy = state.lowBandEnergy,
                midBandEnergy = state.midBandEnergy,
                highBandEnergy = state.highBandEnergy,
                riskLevel = state.riskLevel
            )

            if (state.deadMicDetected && state.isShieldActive) {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CautionBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = state.audioHealthDetail,
                            color = Color(0xFF92400E),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                LiveMicSourcePreference.CAMCORDER,
                                LiveMicSourcePreference.MIC,
                                LiveMicSourcePreference.VOICE_RECOGNITION,
                                LiveMicSourcePreference.UNPROCESSED,
                                LiveMicSourcePreference.VOICE_COMMUNICATION
                            ).forEach { pref ->
                                val picked = state.selectedMicSource == pref
                                Surface(
                                    modifier = Modifier.clickable { onSelectMicSource(pref) },
                                    color = if (picked) CautionBg else SubtleSurface,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, if (picked) CautionAmber else CardBorder)
                                ) {
                                    Text(
                                        text = pref.displayName,
                                        color = TextPrimary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = state.oneLineReason,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )

            state.guardianStatusMessage?.let { msg ->
                Text(
                    text = msg,
                    color = BrandBlue,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }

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
                            color = Color.White,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, borderColor)
                        ) {
                            Text(
                                text = trigger.uppercase(),
                                color = accentColor,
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
        color = if (active) activeColor.copy(alpha = 0.14f) else SubtleSurface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (active) activeColor else CardBorder)
    ) {
        Text(
            text = label,
            color = if (active) activeColor else TextMuted,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 5.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    onUploadAudio: () -> Unit,
    onSimulateCallerTurn: (String) -> Unit,
    onStopAndWipe: () -> Unit
) {
    var customCallerLine by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ModeChip(
                        title = "Live Mic Shield",
                        selected = state.mode == ShieldOperatingMode.LIVE_SPEAKERPHONE,
                        onClick = { onSelectMode(ShieldOperatingMode.LIVE_SPEAKERPHONE) },
                        modifier = Modifier.weight(1f)
                    )
                    ModeChip(
                        title = "Call Simulator",
                        selected = state.mode == ShieldOperatingMode.DETERMINISTIC_DEMO,
                        onClick = { onSelectMode(ShieldOperatingMode.DETERMINISTIC_DEMO) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (state.mode == ShieldOperatingMode.LIVE_SPEAKERPHONE) {
                if (state.isTelephonyCallActive) {
                    Surface(
                        color = Color(0xFFEFF6FF),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFFBFDBFE))
                    ) {
                        Text(
                            text = "Active call detected — keep Speakerphone ON. App auto-probes available mic paths cleanly.",
                            color = Color(0xFF1E40AF),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                } else {
                    Text(
                        text = "Put your call on Speakerphone and tap below. All audio stays strictly on your phone.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Speech Model:", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("en" to "Hinglish (EN)", "hi" to "Hindi", "" to "Auto").forEach { (code, label) ->
                            val selected = state.asrLanguageCode == code
                            Surface(
                                modifier = Modifier.clickable { onSelectAsrLanguage(code) },
                                color = if (selected) Color(0xFFEFF6FF) else SubtleSurface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) BrandBlue else CardBorder)
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) BrandBlue else TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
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
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.isShieldActive) "Stop & Wipe Live Shield" else "Activate Live Call Shield",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }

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
                            color = if (picked) Color(0xFFEFF6FF) else SubtleSurface,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (picked) BrandBlue else CardBorder)
                        ) {
                            Text(
                                text = pref.displayName,
                                color = if (picked) BrandBlue else TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Select any offline call scenario to test live Hinglish scam detection:",
                    color = TextSecondary,
                    fontSize = 12.sp
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.scenarios.forEach { sc ->
                        val selected = sc.id == state.selectedScenarioId
                        val badgeColor = if (sc.expectAlert) DangerCrimson else SafeEmerald
                        val badgeBg = if (sc.expectAlert) DangerBg else SafeBg
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectScenario(sc.id) },
                            color = if (selected) Color(0xFFEFF6FF) else SubtleSurface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (selected) BrandBlue else CardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sc.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(sc.description, color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    color = badgeBg,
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
                    Text("Play Call Audio on Speaker", color = TextSecondary, fontSize = 12.sp)
                    Switch(checked = state.playDemoAudioAloud, onCheckedChange = onTogglePlayAloud)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Use Whisper AI on Demo WAV", color = TextSecondary, fontSize = 12.sp)
                    Switch(checked = state.useWhisperOnDemoWav, onCheckedChange = onToggleWhisperDemo)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Speech Model:", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("en" to "Hinglish (EN)", "hi" to "Hindi", "" to "Auto").forEach { (code, label) ->
                            val selected = state.asrLanguageCode == code
                            Surface(
                                modifier = Modifier.clickable { onSelectAsrLanguage(code) },
                                color = if (selected) Color(0xFFEFF6FF) else SubtleSurface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) BrandBlue else CardBorder)
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) BrandBlue else TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onStartDemo,
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (state.isShieldActive) "Restart Call Simulation" else "Simulate Selected Call",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (state.isShieldActive) {
                        OutlinedButton(onClick = onStopAndWipe, modifier = Modifier.height(46.dp)) {
                            Icon(Icons.Default.Stop, contentDescription = null, tint = DangerCrimson)
                        }
                    }
                }

                OutlinedButton(
                    onClick = onUploadAudio,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BrandBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Upload Voice Audio (.wav / .mp3 / .m4a)",
                        color = BrandBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (state.uploadedAudioName != null) {
                    Surface(
                        color = Color(0xFFEFF6FF),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Ephemeral RAM file: ${state.uploadedAudioName} (not saved to disk)",
                            color = Color(0xFF1E40AF),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Interactive Caller Line Tester",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "New Call (Reset)",
                                color = BrandBlue,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { onStopAndWipe() }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = customCallerLine,
                                onValueChange = { customCallerLine = it },
                                placeholder = {
                                    Text("Type caller speech (e.g. 5000 cash or OTP batao)", fontSize = 11.sp)
                                },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val line = customCallerLine.trim()
                                    if (line.isNotEmpty()) {
                                        onSimulateCallerTurn(line)
                                        customCallerLine = ""
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Test", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val quickLines = listOf(
                                Triple("Hello", "Hello, kaun baat kar raha hai?", false),
                                Triple("5000 cash", "Mujhe 5000 cash chahiye kal de dunga", false),
                                Triple("EMI due", "Aapka HDFC home loan EMI due hai, bank kabhi OTP nahi maangta", false),
                                Triple("SBI KYC", "Hello sir main SBI KYC department se bol raha hoon", true),
                                Triple("Account Block", "Aapka bank account do ghante mein block ho jayega", true),
                                Triple("Ask OTP", "Abhi verify karne ke liye apna OTP aur PIN bataiye", true),
                                Triple("Digital Arrest", "CBI police officer bol raha hoon aapke khilaf digital arrest warrant hai", true),
                                Triple("AnyDesk", "Play Store se AnyDesk install karke code share kijiye", true)
                            )
                            quickLines.forEach { (chipLabel, phrase, isScamPreset) ->
                                Surface(
                                    modifier = Modifier.clickable { onSimulateCallerTurn(phrase) },
                                    color = if (isScamPreset) DangerBg else SafeBg,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, if (isScamPreset) DangerBorder else SafeBorder)
                                ) {
                                    Text(
                                        text = chipLabel,
                                        color = if (isScamPreset) DangerCrimson else SafeEmerald,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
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

@Composable
private fun ModeChip(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        color = if (selected) CardSurface else Color.Transparent,
        shape = RoundedCornerShape(9.dp),
        border = if (selected) BorderStroke(1.dp, CardBorder) else null,
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(
                text = title,
                color = if (selected) BrandBlue else TextSecondary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TranscriptConsoleCard(state: ShieldUiState, onWipe: () -> Unit) {
    val boxScrollState = rememberScrollState()
    LaunchedEffect(state.transcriptEntries.size, state.transcriptEntries.lastOrNull()?.text) {
        if (state.transcriptEntries.isNotEmpty()) {
            boxScrollState.animateScrollTo(boxScrollState.maxValue)
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Live Transcript Box", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Surface(
                        color = Color(0xFFEFF6FF),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, Color(0xFFBFDBFE))
                    ) {
                        Text(
                            text = state.asrLanguageCode.ifEmpty { "auto" }.uppercase(),
                            color = BrandBlue,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    if (state.isShieldActive) {
                        Surface(
                            color = if (state.deadMicDetected) CautionBg else SafeBg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, if (state.deadMicDetected) CautionBorder else SafeBorder)
                        ) {
                            Text(
                                text = if (state.deadMicDetected) "NO MIC" else "LIVE ~2s",
                                color = if (state.deadMicDetected) CautionAmber else SafeEmerald,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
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
                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (state.isShieldActive) {
                            "Listening (${state.asrLanguageCode.ifEmpty { "auto" }.uppercase()}) — continuous speech appears here, breaking naturally at pauses and evaluating scam context every ~2s."
                        } else {
                            "Ephemeral RAM only — nothing saved or uploaded. Activate Live Mic, Demo Call, or Upload Voice Audio to view live transcription here."
                        },
                        color = TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                val allTurnTriggers = state.transcriptEntries
                    .flatMap { it.matchedTriggers }
                    .distinct()
                val isStillInterpreting = state.transcriptEntries.lastOrNull()?.isPartial == true

                val continuousTranscript = buildAnnotatedString {
                    state.transcriptEntries.forEachIndexed { idx, entry ->
                        val flagged = entry.matchedTriggers.isNotEmpty()
                        val textColor = when {
                            flagged -> DangerCrimson
                            entry.isPartial -> BrandBlue
                            else -> TextPrimary
                        }
                        withStyle(
                            SpanStyle(
                                color = textColor,
                                fontWeight = if (flagged) FontWeight.SemiBold else FontWeight.Normal
                            )
                        ) {
                            append(entry.text.trim())
                        }
                        if (idx < state.transcriptEntries.lastIndex) {
                            // Natural paragraph break after pauses (!isPartial) instead of fragmented per-word lines
                            append(if (!entry.isPartial) "\n\n" else " ")
                        }
                    }
                }

                Surface(
                    color = if (state.riskLevel == RiskLevel.HIGH_RISK) DangerBg.copy(alpha = 0.45f) else SubtleSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (state.riskLevel == RiskLevel.HIGH_RISK) DangerBorder else CardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 84.dp, max = 240.dp)
                                .verticalScroll(boxScrollState)
                        ) {
                            Text(
                                text = continuousTranscript,
                                fontSize = 13.sp,
                                lineHeight = 20.sp
                            )
                        }

                        if (isStillInterpreting) {
                            Text(
                                text = "• Listening & reading context (~2s cycle)...",
                                color = BrandBlue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (allTurnTriggers.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                allTurnTriggers.forEach { trig ->
                                    Surface(
                                        color = Color.White,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, DangerBorder)
                                    ) {
                                        Text(
                                            text = trig.uppercase(),
                                            color = DangerCrimson,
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
                        text = "${state.privacyAudit.modelsVerifiedCount}/${state.privacyAudit.totalModelsExpected} local models • ${state.audioModeLabel} • ${state.audioSourceName}",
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
                    Surface(
                        color = SubtleSurface,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "HAL: ${state.audioModeLabel} • Spk=${if (state.isSpeakerphoneOn) "ON" else "OFF"} • Src=${state.audioSourceName} • OS-Lock=${if (state.isClientSilenced) "YES" else "NO"} • ${state.voiceRmsDb.toInt()} dB",
                            color = if (state.isClientSilenced) DangerCrimson else TextPrimary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                    Text("Audio: ${state.audioHealthDetail}", color = TextSecondary, fontSize = 11.sp)
                    Text("ASR: ${state.asrHealthDetail}", color = TextSecondary, fontSize = 11.sp)
                    Text(
                        text = "Privacy: 0 INTERNET & 0 SEND_SMS perms • Guardian (${if (state.guardianConfig.isConfigured) "ON" else "OFF"})",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("VAD", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(52.dp))
                        LinearProgressIndicator(
                            progress = { state.vadSpeechProb.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = SafeEmerald,
                            trackColor = SubtleSurface
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Stress", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(52.dp))
                        LinearProgressIndicator(
                            progress = { state.acousticStress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = CautionAmber,
                            trackColor = SubtleSurface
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
                                color = BrandBlue,
                                fontSize = 11.sp,
                                modifier = Modifier.clickable(onClick = onClearBenchmarks)
                            )
                        }
                        state.allMeasurements.forEach { m ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${m.scenarioId} (${m.triggerId})", color = TextSecondary, fontSize = 11.sp)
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
