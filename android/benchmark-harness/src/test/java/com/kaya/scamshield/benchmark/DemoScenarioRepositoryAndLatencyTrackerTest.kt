package com.kaya.scamshield.benchmark

import com.kaya.scamshield.asr.AsrPipelineCoordinator
import com.kaya.scamshield.asr.ScriptedDemoAsrEngine
import com.kaya.scamshield.audio.DeterministicWavAudioSource
import com.kaya.scamshield.audio.EnergyZcrVadProcessor
import com.kaya.scamshield.audio.VadSegmenter
import com.kaya.scamshield.scam.CalibratedWeightsTier2Scorer
import com.kaya.scamshield.scam.HybridScamDetector
import com.kaya.scamshield.scam.RiskLevel
import com.kaya.scamshield.scam.ScamOntologyLoader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoScenarioRepositoryAndLatencyTrackerTest {

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `all 6 demo wav scenarios run end-to-end across audio asr and scam modules within SLA`() = runTest {
        val cl = requireNotNull(javaClass.classLoader)
        val scenarios = DemoScenarioRepository.loadFromStream(
            requireNotNull(cl.getResourceAsStream("demo_audio/demo_scenarios.json"))
        )
        assertEquals(6, scenarios.size)

        val ontology = ScamOntologyLoader.load(
            requireNotNull(cl.getResourceAsStream("rules/scam_ontology_v1.json"))
        )
        val tier2 = CalibratedWeightsTier2Scorer.fromJsonStream(
            requireNotNull(cl.getResourceAsStream("rules/scam_intent_weights_v1.json"))
        )
        val detector = HybridScamDetector(ontology = ontology, tier2Scorer = tier2)
        val latencyTracker = LatencyTracker()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)

        for (scenario in scenarios) {
            detector.resetSession()
            val vadSegmenter = VadSegmenter(vadProcessor = EnergyZcrVadProcessor(speechMarginDb = 8f))
            val asr = ScriptedDemoAsrEngine(utterances = scenario.scriptedUtterances)
            val coordinator = AsrPipelineCoordinator(asr)

            var highestRisk = RiskLevel.SAFE
            val completed = CompletableDeferred<Unit>()
            var latestStress = 0.2f

            val vadJob = launch(dispatcher) {
                vadSegmenter.vadEvents.collect { ev ->
                    latestStress = ev.features.stressScore
                }
            }
            val asrJob = launch(dispatcher) {
                asr.transcripts.collect { seg ->
                    val verdict = detector.evaluate(
                        canonicalText = seg.canonicalRomanText,
                        rawText = seg.rawText,
                        acousticStressScore = latestStress,
                        timestampMs = seg.endMs
                    )
                    if (verdict.riskLevel.ordinal > highestRisk.ordinal) {
                        highestRisk = verdict.riskLevel
                    }
                    if (verdict.riskLevel == RiskLevel.HIGH_RISK) {
                        latencyTracker.onAlertRendered(scenario.id)
                    }
                }
            }

            coordinator.bind(this + dispatcher, vadSegmenter.speechChunks)

            val audioSource = DeterministicWavAudioSource(
                streamProvider = { requireNotNull(cl.getResourceAsStream(scenario.assetWavPath)) },
                triggers = scenario.triggers.map { it.toAudioTriggerMarker() },
                realTimePacing = false,
                dispatcher = dispatcher,
                onTriggerReached = { marker, nanos ->
                    latencyTracker.onTriggerSpoken(scenario.id, marker.id, nanos)
                },
                onCompleted = { completed.complete(Unit) }
            )

            val frameJob = launch(dispatcher) {
                audioSource.frames.collect { frame ->
                    vadSegmenter.processFrame(frame)
                }
            }

            audioSource.start(this)
            completed.await()
            runCurrent()

            frameJob.cancel()
            coordinator.unbind()
            asrJob.cancel()
            vadJob.cancel()
            audioSource.stop()
            vadSegmenter.wipeSession()

            if (scenario.expectAlert) {
                assertEquals("Expected HIGH_RISK for ${scenario.id}", RiskLevel.HIGH_RISK, highestRisk)
            } else {
                assertFalse("Expected SAFE (no HIGH_RISK) for ${scenario.id}", highestRisk == RiskLevel.HIGH_RISK)
            }
        }

        val measurements = latencyTracker.measurements.value
        assertEquals("Expected latency measurements for all 4 scam scenarios", 4, measurements.size)
        assertTrue("All scam alerts must complete < 3000 ms", measurements.all { it.withinSla })
    }
}
