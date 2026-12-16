package com.kaya.scamshield.benchmark

data class TriggerMarker(
    val id: String,
    val spokenAtMs: Long,
    val expectedCategory: String,
    val phraseHint: String
)

data class DemoScenario(
    val id: String,
    val title: String,
    val description: String,
    val assetWavPath: String,
    val expectAlert: Boolean,
    val triggers: List<TriggerMarker>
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
