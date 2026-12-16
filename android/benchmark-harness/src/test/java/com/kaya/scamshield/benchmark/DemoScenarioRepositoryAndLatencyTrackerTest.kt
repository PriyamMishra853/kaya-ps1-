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
        val alertTitlesByScenario = mutableMapOf<String, String>()
        val reasonsByScenario = mutableMapOf<String, String>()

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
                        alertTitlesByScenario[scenario.id] = verdict.alertTitle
                        reasonsByScenario[scenario.id] = verdict.oneLineReason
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
                assertEquals("Expected strictly SAFE (zero CAUTION/HIGH_RISK FPs) for ${scenario.id}", RiskLevel.SAFE, highestRisk)
            }
        }

        val measurements = latencyTracker.measurements.value
        assertEquals("Expected latency measurements for all 4 scam scenarios", 4, measurements.size)
        assertTrue("All scam alerts must complete < 3000 ms", measurements.all { it.withinSla })

        assertEquals(
            "Expected 4 distinct alert titles across the 4 scam demos: $alertTitlesByScenario",
            4,
            alertTitlesByScenario.values.toSet().size
        )
        assertEquals(
            "Expected 4 distinct 1-line reasons across the 4 scam demos: $reasonsByScenario",
            4,
            reasonsByScenario.values.toSet().size
        )

        // Verify clean latency re-measurement after resetScenario
        latencyTracker.resetScenario("scam_bank_otp")
        assertEquals(3, latencyTracker.measurements.value.size)
        latencyTracker.onTriggerSpoken("scam_bank_otp", "otp_ask", 1_000_000L)
        val rerun = latencyTracker.onAlertRendered("scam_bank_otp", 250_000_000L)
        assertTrue("Expected fresh measurement after resetScenario", rerun != null && rerun.latencyMs == 249L)
    }

    @Test
    fun `end-to-end false-positive gauntlet passes all casual money and greeting turns then catches late scam`() = runTest {
        val cl = requireNotNull(javaClass.classLoader)
        val ontology = ScamOntologyLoader.load(
            requireNotNull(cl.getResourceAsStream("rules/scam_ontology_v1.json"))
        )
        val tier2 = CalibratedWeightsTier2Scorer.fromJsonStream(
            requireNotNull(cl.getResourceAsStream("rules/scam_intent_weights_v1.json"))
        )
        val detector = HybridScamDetector(ontology = ontology, tier2Scorer = tier2)

        val safeTurns = listOf(
            500L to "hello",
            1_500L to "haan ji boliye",
            3_000L to "5000 cash",
            5_000L to "mujhe 5000 cash chahiye kal",
            7_000L to "bhai 2000 bhej de atm se paise nikalne hain",
            9_000L to "aapka hdfc home loan emi due hai",
            11_000L to "bank kabhi bhi aapse otp ya pin nahi maangta"
        )
        for ((ts, phrase) in safeTurns) {
            val v = detector.evaluate(
                canonicalText = com.kaya.scamshield.asr.HinglishNormalizer.normalize(phrase),
                rawText = phrase,
                acousticStressScore = 0.78f,
                timestampMs = ts
            )
            assertEquals("Expected SAFE for benign phrase '$phrase'", RiskLevel.SAFE, v.riskLevel)
        }

        // After >12s gap, genuine scam call turn immediately escalates cleanly
        val s1 = detector.evaluate(
            canonicalText = com.kaya.scamshield.asr.HinglishNormalizer.normalize("main mumbai police cbi officer bol raha hoon"),
            rawText = "Main Mumbai Police CBI officer bol raha hoon",
            acousticStressScore = 0.60f,
            timestampMs = 26_000L
        )
        assertEquals(RiskLevel.SAFE, s1.riskLevel)

        val s2 = detector.evaluate(
            canonicalText = com.kaya.scamshield.asr.HinglishNormalizer.normalize("aapke khilaf digital arrest warrant hai abhi security deposit transfer karo"),
            rawText = "Aapke khilaf digital arrest warrant hai abhi security deposit transfer karo",
            acousticStressScore = 0.85f,
            timestampMs = 28_000L
        )
        assertEquals(RiskLevel.HIGH_RISK, s2.riskLevel)
        assertTrue(s2.oneLineReason.length <= 115)
    }
}
