package com.kaya.scamshield

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kaya.scamshield.scam.RiskLevel

/**
 * Real-time voice line / low-mid-high pitch equalizer rendered inside the Hero Shield Card.
 * Gives instant visual proof of live call capture vs. silent/OEM-blocked microphone.
 */
@Composable
fun VoiceWaveformVisualizer(
    isActive: Boolean,
    deadMicDetected: Boolean,
    voiceEnergy: Float,
    lowBandEnergy: Float,
    midBandEnergy: Float,
    highBandEnergy: Float,
    riskLevel: RiskLevel,
    modifier: Modifier = Modifier
) {
    val barColor = when {
        !isActive -> Color(0xFF475569)
        deadMicDetected -> Color(0xFFF59E0B)
        riskLevel == RiskLevel.HIGH_RISK -> Color(0xFFEF4444)
        riskLevel == RiskLevel.CAUTION -> Color(0xFFF59E0B)
        voiceEnergy > 0.12f -> Color(0xFF22D3EE)
        else -> Color(0xFF10B981)
    }

    val targets = if (!isActive || deadMicDetected) {
        FloatArray(12) { 0.08f }
    } else {
        floatArrayOf(
            (lowBandEnergy * 0.72f + voiceEnergy * 0.25f).coerceIn(0.10f, 1f),
            (lowBandEnergy * 0.95f).coerceIn(0.12f, 1f),
            (lowBandEnergy * 0.80f + midBandEnergy * 0.25f).coerceIn(0.12f, 1f),
            (midBandEnergy * 0.85f).coerceIn(0.14f, 1f),
            (midBandEnergy * 1.05f).coerceIn(0.14f, 1f),
            (midBandEnergy * 0.75f + highBandEnergy * 0.35f).coerceIn(0.12f, 1f),
            (highBandEnergy * 0.95f).coerceIn(0.10f, 1f),
            (highBandEnergy * 0.78f + midBandEnergy * 0.30f).coerceIn(0.10f, 1f),
            (midBandEnergy * 0.90f).coerceIn(0.12f, 1f),
            (lowBandEnergy * 0.70f + highBandEnergy * 0.30f).coerceIn(0.10f, 1f),
            (lowBandEnergy * 0.85f).coerceIn(0.10f, 1f),
            (voiceEnergy * 0.65f).coerceIn(0.10f, 1f)
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x660A101D))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when {
                    !isActive -> "Voice Monitor Idle"
                    deadMicDetected -> "No Call Audio Reaching Mic"
                    riskLevel == RiskLevel.HIGH_RISK -> "High-Urgency Voice Detected"
                    voiceEnergy > 0.14f -> "Voice Active • Low / Mid / High Pitch"
                    else -> "Listening for Speech..."
                },
                color = if (deadMicDetected) Color(0xFFFBBF24) else Color(0xFFCBD5E1),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (isActive && !deadMicDetected) {
                val pitchLabel = when {
                    highBandEnergy > midBandEnergy && highBandEnergy > lowBandEnergy -> "HIGH PITCH"
                    midBandEnergy >= lowBandEnergy -> "MID VOICE"
                    else -> "LOW VOICE"
                }
                Text(
                    text = if (voiceEnergy > 0.10f) pitchLabel else "QUIET",
                    color = barColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            targets.forEachIndexed { idx, target ->
                val animated by animateFloatAsState(
                    targetValue = target,
                    animationSpec = tween(durationMillis = 85),
                    label = "bar_$idx"
                )
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height((4f + animated * 24f).dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(barColor)
                )
            }
        }
    }
}
