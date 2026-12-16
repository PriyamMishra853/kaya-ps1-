package com.kaya.scamshield

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kaya.scamshield.scam.RiskLevel
import com.kaya.scamshield.scam.TacticStage

private val BgCanvas = Color(0xFF0A101D)
private val CardSurface = Color(0xFF131C31)
private val CardBorder = Color(0xFF233252)
private val SafeEmerald = Color(0xFF10B981)
private val CautionAmber = Color(0xFFF59E0B)
private val DangerCrimson = Color(0xFFEF4444)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF94A3B8)

@Composable
fun ShieldDashboardScreen(
    state: ShieldUiState,
    onRequestMicPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSelectMode: (ShieldOperatingMode) -> Unit,
    onSelectScenario: (String) -> Unit,
    onToggleWhisperDemo: (Boolean) -> Unit,
    onTogglePlayAloud: (Boolean) -> Unit,
    onStartLive: () -> Unit,
    onStartDemo: () -> Unit,
    onStopAndWipe: () -> Unit,
    onClearBenchmarks: () -> Unit,
    modifier: Modifier = Modifier
) {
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
                HeaderAndPrivacyCard(state)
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
                RiskVerdictHeroCard(state)
            }

            item {
                ControlModeCard(
                    state = state,
                    onSelectMode = onSelectMode,
                    onSelectScenario = onSelectScenario,
                    onToggleWhisperDemo = onToggleWhisperDemo,
                    onTogglePlayAloud = onTogglePlayAloud,
                    onStartLive = onStartLive,
                    onStartDemo = onStartDemo,
                    onStopAndWipe = onStopAndWipe
                )
            }

            item {
                TelemetryCard(state)
            }

            item {
                TranscriptConsoleCard(
                    state = state,
                    onWipe = onStopAndWipe
                )
            }

            if (state.allMeasurements.isNotEmpty()) {
                item {
                    BenchmarkLogCard(
                        state = state,
                        onClear = onClearBenchmarks
                    )
                }
            }

            item {
                QuickGuideCard()
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun HeaderAndPrivacyCard(state: ShieldUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = SafeEmerald,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Live Scam-Call Shield",
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "On-Device Hinglish Fraud Defense",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (state.privacyAudit.zeroInternetPermission) Color(0xFF064E3B) else Color(0xFF7F1D1D),
                border = BorderStroke(1.dp, if (state.privacyAudit.zeroInternetPermission) SafeEmerald else DangerCrimson)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (state.privacyAudit.zeroInternetPermission) SafeEmerald else DangerCrimson,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (state.privacyAudit.zeroInternetPermission) "0 NET PERMS" else "NET FOUND",
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Text(
            text = "Offline Audit: ${state.privacyAudit.modelsVerifiedCount}/${state.privacyAudit.totalModelsExpected} local models verified • Zero cloud upload",
            color = TextMuted,
            fontSize = 11.sp
        )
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
        border = BorderStroke(1.dp, CautionAmber.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Permissions Needed for Full Live Protection",
                color = CautionAmber,
                fontSize = 13.sp,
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
private fun RiskVerdictHeroCard(state: ShieldUiState) {
    val bgColor by animateColorAsState(
        targetValue = when (state.riskLevel) {
            RiskLevel.HIGH_RISK -> Color(0xFF450A0A)
            RiskLevel.CAUTION -> Color(0xFF451A03)
            RiskLevel.SAFE -> Color(0xFF062E24)
        },
        label = "riskBg"
    )
    val accentColor by animateColorAsState(
        targetValue = when (state.riskLevel) {
            RiskLevel.HIGH_RISK -> DangerCrimson
            RiskLevel.CAUTION -> CautionAmber
            RiskLevel.SAFE -> SafeEmerald
        },
        label = "riskAccent"
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = BorderStroke(1.5.dp, accentColor),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (state.riskLevel == RiskLevel.SAFE) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when (state.riskLevel) {
                            RiskLevel.HIGH_RISK -> "SCAM RISK DETECTED"
                            RiskLevel.CAUTION -> "CAUTION — SUSPICIOUS"
                            RiskLevel.SAFE -> if (state.isShieldActive) "SHIELD ACTIVE — SAFE" else "SHIELD READY"
                        },
                        color = accentColor,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                }

                val latencyText = state.latestMeasurement?.let {
                    val badge = if (it.withinSla) "SLA OK" else "SLOW"
                    "${it.latencyMs}ms ($badge)"
                } ?: "${(state.riskScore * 100).toInt()}% risk"

                Surface(
                    color = accentColor.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = latencyText,
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Mandatory 1-line explanation
            Text(
                text = state.oneLineReason,
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )

            // 3-Stage Tactic Escalation Stepper
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TacticStagePill("S1 Authority", state.activeStage.ordinal >= TacticStage.S1_IMPERSONATION.ordinal, accentColor, Modifier.weight(1f))
                TacticStagePill("S2 Threat/Panic", state.activeStage.ordinal >= TacticStage.S2_PANIC_COERCION.ordinal, accentColor, Modifier.weight(1f))
                TacticStagePill("S3 OTP/App", state.activeStage.ordinal >= TacticStage.S3_EXPLOIT_HOOK.ordinal, accentColor, Modifier.weight(1f))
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
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f))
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
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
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
                    title = "Demo Calls (Test)",
                    selected = state.mode == ShieldOperatingMode.DETERMINISTIC_DEMO,
                    onClick = { onSelectMode(ShieldOperatingMode.DETERMINISTIC_DEMO) },
                    modifier = Modifier.weight(1f)
                )
                ModeChip(
                    title = "Live Call Shield",
                    selected = state.mode == ShieldOperatingMode.LIVE_SPEAKERPHONE,
                    onClick = { onSelectMode(ShieldOperatingMode.LIVE_SPEAKERPHONE) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.mode == ShieldOperatingMode.DETERMINISTIC_DEMO) {
                Text(
                    text = "Pick any call scenario below to hear and test scam detection:",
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
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.isShieldActive) "Restart Selected Demo" else "Play & Test Selected Call")
                    }
                    if (state.isShieldActive) {
                        OutlinedButton(onClick = onStopAndWipe) {
                            Icon(Icons.Default.Stop, contentDescription = null, tint = DangerCrimson)
                        }
                    }
                }
            } else {
                Text(
                    text = "Routes live call audio to speakerphone and runs on-device Silero VAD + Whisper Tiny INT8 Hinglish ASR.",
                    color = TextMuted,
                    fontSize = 12.sp
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = if (state.isShieldActive) onStopAndWipe else onStartLive,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isShieldActive) DangerCrimson else SafeEmerald
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (state.isShieldActive) Icons.Default.Stop else Icons.Default.Call,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (state.isShieldActive) "Stop & Wipe Live Shield" else "Activate Live Call Shield",
                            fontWeight = FontWeight.Bold
                        )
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

@Composable
private fun TelemetryCard(state: ShieldUiState) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Pipeline Telemetry", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (state.thermalThrottled) {
                    Text("THERMAL THROTTLE", color = CautionAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }

            Text("Audio: ${state.audioHealthDetail}", color = TextMuted, fontSize = 11.sp)
            Text("ASR: ${state.asrHealthDetail}", color = TextMuted, fontSize = 11.sp)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Voice", color = TextMuted, fontSize = 11.sp, modifier = Modifier.width(52.dp))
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
                Text("Urgency", color = TextMuted, fontSize = 11.sp, modifier = Modifier.width(52.dp))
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
        }
    }
}

@Composable
private fun TranscriptConsoleCard(state: ShieldUiState, onWipe: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Ephemeral Hinglish Transcript", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
                    text = "No audio retained. Start Live Shield or a Demo track to inspect real-time Hinglish transcription.",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            } else {
                state.transcriptEntries.forEach { entry ->
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (entry.matchedTriggers.isNotEmpty()) DangerCrimson else SafeEmerald)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = entry.text,
                                color = TextPrimary,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "${entry.timestampMs}ms",
                                color = TextMuted,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BenchmarkLogCard(state: ShieldUiState, onClear: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Measured Alert Latency (< 3000ms SLA)", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "Clear",
                    color = TextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onClear)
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

@Composable
private fun QuickGuideCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("How To Use (3 Easy Steps)", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("1. Tap 'Allow' buttons above once so the shield can listen and show pop-up alerts.", color = TextMuted, fontSize = 11.5.sp)
            Text("2. On a suspicious call, switch to 'Live Call Shield' and tap 'Activate Live Call Shield' (uses speakerphone).", color = TextMuted, fontSize = 11.5.sp)
            Text("3. When the call ends, tap 'Stop & Wipe' — zero audio or text is saved anywhere.", color = TextMuted, fontSize = 11.5.sp)
        }
    }
}
