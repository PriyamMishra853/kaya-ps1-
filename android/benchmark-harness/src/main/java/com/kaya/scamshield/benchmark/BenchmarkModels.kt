package com.kaya.scamshield.benchmark

import com.kaya.scamshield.asr.ScriptedUtterance
import com.kaya.scamshield.audio.AudioTriggerMarker

data class TriggerMarker(
    val id: String,
    val spokenAtMs: Long,
    val expectedCategory: String,
    val phraseHint: String
) {
    fun toAudioTriggerMarker(): AudioTriggerMarker = AudioTriggerMarker(
        id = id,
        spokenAtMs = spokenAtMs,
        expectedCategory = expectedCategory,
        phraseHint = phraseHint
    )
}

data class DemoScenario(
    val id: String,
    val title: String,
    val description: String,
    val assetWavPath: String,
    val expectAlert: Boolean,
    val triggers: List<TriggerMarker>,
    val scriptedUtterances: List<ScriptedUtterance>
)

data class LatencyMeasurement(
    val scenarioId: String,
    val triggerId: String,
    val triggerSpokenAtNanos: Long,
    val alertRenderedAtNanos: Long
) {
    val latencyMs: Long
        get() = ((alertRenderedAtNanos - triggerSpokenAtNanos) / 1_000_000L).coerceAtLeast(0L)

    val withinSla: Boolean
        get() = latencyMs < 3_000L
}
