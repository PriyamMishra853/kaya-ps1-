package com.kaya.scamshield.benchmark

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monotonic nanosecond latency stopwatch measuring end-to-end SLA:
 *   t_trigger_spoken -> t_ui_alert_rendered (< 3000 ms)
 */
class LatencyTracker(
    private val nanoClock: () -> Long = { System.nanoTime() }
) {
    private data class PendingTrigger(
        val scenarioId: String,
        val triggerId: String,
        val spokenAtNanos: Long
    )

    private val pendingTriggers = ArrayDeque<PendingTrigger>()
    private val recordedAlertTriggers = HashSet<String>()

    private val _measurements = MutableStateFlow<List<LatencyMeasurement>>(emptyList())
    val measurements: StateFlow<List<LatencyMeasurement>> = _measurements.asStateFlow()

    @Synchronized
    fun onTriggerSpoken(
        scenarioId: String,
        triggerId: String,
        spokenAtNanos: Long = nanoClock()
    ) {
        pendingTriggers.addLast(
            PendingTrigger(
                scenarioId = scenarioId,
                triggerId = triggerId,
                spokenAtNanos = spokenAtNanos
            )
        )
    }

    /**
     * Records an alert render timestamp against any unmeasured spoken triggers for the active scenario.
     * Returns the newly recorded [LatencyMeasurement], if any.
     */
    @Synchronized
    fun onAlertRendered(
        scenarioId: String,
        renderedAtNanos: Long = nanoClock()
    ): LatencyMeasurement? {
        val matching = pendingTriggers.filter {
            it.scenarioId == scenarioId && "$scenarioId:${it.triggerId}" !in recordedAlertTriggers
        }
        if (matching.isEmpty()) return null

        // Measure against the most recent spoken trigger that actually pushed the call over HIGH_RISK,
        // while marking earlier triggers in the same scenario as resolved.
        val primary = matching.last()
        matching.forEach { recordedAlertTriggers.add("$scenarioId:${it.triggerId}") }
        pendingTriggers.removeAll { it.scenarioId == scenarioId }

        val measurement = LatencyMeasurement(
            scenarioId = scenarioId,
            triggerId = primary.triggerId,
            triggerSpokenAtNanos = primary.spokenAtNanos,
            alertRenderedAtNanos = renderedAtNanos
        )
        _measurements.value = _measurements.value + measurement
        return measurement
    }

    @Synchronized
    fun clearPendingForScenario(scenarioId: String) {
        pendingTriggers.removeAll { it.scenarioId == scenarioId }
    }

    @Synchronized
    fun resetScenario(scenarioId: String) {
        pendingTriggers.removeAll { it.scenarioId == scenarioId }
        recordedAlertTriggers.removeAll { it.startsWith("$scenarioId:") }
        _measurements.value = _measurements.value.filterNot { it.scenarioId == scenarioId }
    }

    @Synchronized
    fun resetAll() {
        pendingTriggers.clear()
        recordedAlertTriggers.clear()
        _measurements.value = emptyList()
    }
}
