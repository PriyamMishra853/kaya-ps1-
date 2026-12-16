package com.kaya.scamshield

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.kaya.scamshield.asr.AsrConfig
import com.kaya.scamshield.asr.AsrPipelineCoordinator
import com.kaya.scamshield.asr.ScriptedDemoAsrEngine
import com.kaya.scamshield.asr.SherpaOnnxAsrEngine
import com.kaya.scamshield.asr.StreamingAsrEngine
import com.kaya.scamshield.audio.AudioFrameSource
import com.kaya.scamshield.audio.AudioRouter
import com.kaya.scamshield.audio.DeterministicWavAudioSource
import com.kaya.scamshield.audio.EnergyZcrVadProcessor
import com.kaya.scamshield.audio.LiveMicAudioSource
import com.kaya.scamshield.audio.PcmRingBuffer
import com.kaya.scamshield.audio.SileroVadProcessor
import com.kaya.scamshield.audio.VadProcessor
import com.kaya.scamshield.audio.VadSegmenter
import com.kaya.scamshield.benchmark.DemoScenarioRepository
import com.kaya.scamshield.benchmark.LatencyTracker
import com.kaya.scamshield.scam.CalibratedWeightsTier2Scorer
import com.kaya.scamshield.scam.HybridScamDetector
import com.kaya.scamshield.scam.OnnxTier2Scorer
import com.kaya.scamshield.scam.RiskLevel
import com.kaya.scamshield.scam.ScamModelConfig
import com.kaya.scamshield.scam.ScamOntologyLoader
import com.kaya.scamshield.scam.TacticStage
import com.kaya.scamshield.scam.Tier2IntentScorer
import com.kaya.scamshield.scam.TransformerOnnxTier2Scorer
import com.kaya.scamshield.scam.WordPieceTokenizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Single on-device orchestrator binding Core-Audio, Core-ASR, Core-Scam,
 * Benchmark LatencyTracker, and ScamAlertOverlayManager.
 */
class ShieldOrchestrator(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val overlayManager = ScamAlertOverlayManager(appContext)
    private val wavAudioPlayer = WavAudioPlayer()
    private val latencyTracker = LatencyTracker(nanoClock = { SystemClock.elapsedRealtimeNanos() })

    private val _uiState = MutableStateFlow(ShieldUiState())
    val uiState: StateFlow<ShieldUiState> = _uiState.asStateFlow()

    private var activeSource: AudioFrameSource? = null
    private var activeVadSegmenter: VadSegmenter? = null
    private var activeVadProcessor: VadProcessor? = null
    private var activeAsrCoordinator: AsrPipelineCoordinator? = null
    private var activeAsrEngine: StreamingAsrEngine? = null
    private var cachedWhisperAsr: SherpaOnnxAsrEngine? = null
    private var activeDetector: HybridScamDetector? = null
    private var sessionJobs = mutableListOf<Job>()

    @Volatile
    private var latestAcousticStress: Float = 0f

    init {
        loadCatalogAndAudit()
    }

    private fun loadCatalogAndAudit() {
        val scenarios = try {
            appContext.assets.open("demo_audio/demo_scenarios.json").use {
                DemoScenarioRepository.loadFromStream(it)
            }
        } catch (_: Exception) {
            emptyList()
        }

        val audit = ZeroCloudAuditor.audit(appContext)
        _uiState.update {
            it.copy(
                scenarios = scenarios,
                selectedScenarioId = scenarios.firstOrNull()?.id ?: "scam_bank_otp",
                privacyAudit = audit
            )
        }
        refreshPermissions()
    }

    fun refreshPermissions() {
        val hasMic = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val hasOverlay = Settings.canDrawOverlays(appContext)
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        _uiState.update {
            it.copy(
                hasMicPermission = hasMic,
                hasOverlayPermission = hasOverlay,
                hasNotificationPermission = hasNotif
            )
        }
    }

    fun setMode(mode: ShieldOperatingMode) {
        _uiState.update { it.copy(mode = mode) }
    }

    fun selectScenario(scenarioId: String) {
        _uiState.update { it.copy(selectedScenarioId = scenarioId) }
    }

    fun setUseWhisperOnDemoWav(enabled: Boolean) {
        _uiState.update { it.copy(useWhisperOnDemoWav = enabled) }
    }

    fun setPlayDemoAudioAloud(enabled: Boolean) {
        _uiState.update { it.copy(playDemoAudioAloud = enabled) }
    }

    fun setThermalThrottle(throttled: Boolean) {
        activeAsrCoordinator?.thermalThrottleActive = throttled
        _uiState.update { it.copy(thermalThrottled = throttled) }
    }

    fun clearLatencyBenchmarks() {
        latencyTracker.resetAll()
        _uiState.update { it.copy(latestMeasurement = null, allMeasurements = emptyList()) }
    }

    fun startLiveMicShield() {
        scope.launch {
            stopInternal(clearTranscripts = true)

            val detector = buildOrReuseDetector()
            detector.resetSession()

            val vadProcessor = createBestVadProcessor()
            val vadSegmenter = VadSegmenter(vadProcessor = vadProcessor)
            activeVadProcessor = vadProcessor
            activeVadSegmenter = vadSegmenter

            val asr = getOrInitWhisperEngine()
            asr.resetSession()
            activeAsrEngine = asr

            val micSource = LiveMicAudioSource(
                audioRouter = AudioRouter(appContext),
                enableSpeakerphone = true
            )
            activeSource = micSource

            _uiState.update {
                it.copy(
                    isShieldActive = true,
                    mode = ShieldOperatingMode.LIVE_SPEAKERPHONE,
                    riskLevel = RiskLevel.SAFE,
                    riskScore = 0f,
                    activeStage = TacticStage.S0_NEUTRAL,
                    oneLineReason = "Listening on speakerphone — zero audio leaves device.",
                    matchedTriggers = emptyList(),
                    transcriptEntries = emptyList(),
                    audioHealthDetail = "Initializing Live Mic...",
                    asrHealthDetail = asr.health.value.modelName
                )
            }

            bindSessionPipelines(
                scenarioId = "live_call",
                source = micSource,
                vadSegmenter = vadSegmenter,
                asr = asr,
                detector = detector
            )
            micSource.start(scope)
        }
    }

    fun startDeterministicDemo(scenarioId: String = _uiState.value.selectedScenarioId) {
        scope.launch {
            val scenario = _uiState.value.scenarios.firstOrNull { it.id == scenarioId } ?: return@launch
            stopInternal(clearTranscripts = true)
            latencyTracker.clearPendingForScenario(scenario.id)

            val detector = buildOrReuseDetector()
            detector.resetSession()

            val vadProcessor = createBestVadProcessor()
            val vadSegmenter = VadSegmenter(vadProcessor = vadProcessor)
            activeVadProcessor = vadProcessor
            activeVadSegmenter = vadSegmenter

            val useWhisper = _uiState.value.useWhisperOnDemoWav
            val asr: StreamingAsrEngine = if (useWhisper) {
                getOrInitWhisperEngine().also { it.resetSession() }
            } else {
                ScriptedDemoAsrEngine(
                    utterances = scenario.scriptedUtterances,
                    nanoClock = { SystemClock.elapsedRealtimeNanos() }
                ).also { it.initialize() }
            }
            activeAsrEngine = asr

            val wavSource = DeterministicWavAudioSource(
                streamProvider = { appContext.assets.open(scenario.assetWavPath) },
                triggers = scenario.triggers.map { it.toAudioTriggerMarker() },
                realTimePacing = true,
                nanoClock = { SystemClock.elapsedRealtimeNanos() },
                onTriggerReached = { marker, nanos ->
                    latencyTracker.onTriggerSpoken(scenario.id, marker.id, nanos)
                },
                onCompleted = {
                    _uiState.update {
                        it.copy(
                            isShieldActive = false,
                            audioHealthDetail = "Completed: ${scenario.title}"
                        )
                    }
                    wavAudioPlayer.stop()
                }
            )
            activeSource = wavSource

            _uiState.update {
                it.copy(
                    isShieldActive = true,
                    mode = ShieldOperatingMode.DETERMINISTIC_DEMO,
                    selectedScenarioId = scenario.id,
                    riskLevel = RiskLevel.SAFE,
                    riskScore = 0f,
                    activeStage = TacticStage.S0_NEUTRAL,
                    oneLineReason = "Running demo: ${scenario.title}",
                    matchedTriggers = emptyList(),
                    transcriptEntries = emptyList(),
                    audioHealthDetail = "Streaming ${scenario.assetWavPath}",
                    asrHealthDetail = asr.health.value.modelName
                )
            }

            bindSessionPipelines(
                scenarioId = scenario.id,
                source = wavSource,
                vadSegmenter = vadSegmenter,
                asr = asr,
                detector = detector
            )

            if (_uiState.value.playDemoAudioAloud) {
                wavAudioPlayer.playAsync(scope) { appContext.assets.open(scenario.assetWavPath) }
            }
            wavSource.start(scope)
        }
    }

    fun stopAndWipeSession() {
        scope.launch {
            stopInternal(clearTranscripts = true)
            _uiState.update {
                it.copy(
                    isShieldActive = false,
                    riskLevel = RiskLevel.SAFE,
                    riskScore = 0f,
                    activeStage = TacticStage.S0_NEUTRAL,
                    oneLineReason = "Session memory wiped — ready for next call.",
                    matchedTriggers = emptyList(),
                    transcriptEntries = emptyList(),
                    vadSpeechProb = 0f,
                    acousticStress = 0f,
                    audioHealthDetail = "Wiped & Idle"
                )
            }
        }
    }

    private fun bindSessionPipelines(
        scenarioId: String,
        source: AudioFrameSource,
        vadSegmenter: VadSegmenter,
        asr: StreamingAsrEngine,
        detector: HybridScamDetector
    ) {
        val coordinator = AsrPipelineCoordinator(asr).apply {
            thermalThrottleActive = _uiState.value.thermalThrottled
        }
        activeAsrCoordinator = coordinator
        coordinator.bind(scope, vadSegmenter.speechChunks)

        sessionJobs += scope.launch {
            source.health.collect { health ->
                _uiState.update { it.copy(audioHealthDetail = health.detail) }
            }
        }

        sessionJobs += scope.launch {
            asr.health.collect { health ->
                _uiState.update {
                    it.copy(asrHealthDetail = "${health.modelName} • ${health.detail}")
                }
            }
        }

        sessionJobs += scope.launch {
            source.frames.collect { frame ->
                vadSegmenter.processFrame(frame)
            }
        }

        sessionJobs += scope.launch {
            vadSegmenter.vadEvents.collect { ev ->
                latestAcousticStress = ev.features.stressScore
                _uiState.update {
                    it.copy(
                        vadSpeechProb = ev.speechProbability,
                        acousticStress = ev.features.stressScore
                    )
                }
            }
        }

        sessionJobs += scope.launch {
            asr.transcripts.collect { seg ->
                val verdict = detector.evaluate(
                    canonicalText = seg.canonicalRomanText,
                    rawText = seg.rawText,
                    acousticStressScore = latestAcousticStress,
                    timestampMs = seg.endMs
                )

                var newMeasurement = _uiState.value.latestMeasurement
                if (verdict.riskLevel == RiskLevel.HIGH_RISK) {
                    val renderNanos = SystemClock.elapsedRealtimeNanos()
                    val recorded = latencyTracker.onAlertRendered(scenarioId, renderNanos)
                    if (recorded != null) {
                        newMeasurement = recorded
                    }
                    overlayManager.showScamWarning(
                        oneLineReason = verdict.oneLineReason,
                        latencyMs = recorded?.latencyMs ?: newMeasurement?.latencyMs
                    )
                }

                val uiItem = TranscriptUiItem(
                    id = seg.id,
                    text = seg.rawText,
                    timestampMs = seg.endMs,
                    isPartial = seg.isPartial,
                    matchedTriggers = verdict.matchedTriggers
                )

                _uiState.update { cur ->
                    val updatedList = (cur.transcriptEntries + uiItem).takeLast(40)
                    cur.copy(
                        riskLevel = verdict.riskLevel,
                        riskScore = verdict.riskScore,
                        activeStage = verdict.activeStage,
                        oneLineReason = verdict.oneLineReason,
                        matchedTriggers = verdict.matchedTriggers,
                        transcriptEntries = updatedList,
                        latestMeasurement = newMeasurement,
                        allMeasurements = latencyTracker.measurements.value
                    )
                }
            }
        }
    }

    private suspend fun stopInternal(clearTranscripts: Boolean) {
        sessionJobs.forEach { it.cancel() }
        sessionJobs.clear()

        activeAsrCoordinator?.unbind()
        activeAsrCoordinator = null

        wavAudioPlayer.stop()

        try {
            activeSource?.stop()
        } catch (_: Exception) {
        } finally {
            activeSource = null
        }

        activeVadSegmenter?.wipeSession()
        activeVadSegmenter = null

        activeVadProcessor?.release()
        activeVadProcessor = null

        activeAsrEngine?.resetSession()
        activeDetector?.resetSession()
        overlayManager.dismiss()

        if (clearTranscripts) {
            latestAcousticStress = 0f
        }
    }

    private fun createBestVadProcessor(): VadProcessor {
        return try {
            val bytes = appContext.assets.open("models/silero_vad.onnx").use { it.readBytes() }
            SileroVadProcessor(bytes)
        } catch (_: Throwable) {
            EnergyZcrVadProcessor()
        }
    }

    private suspend fun getOrInitWhisperEngine(): SherpaOnnxAsrEngine {
        val existing = cachedWhisperAsr
        if (existing != null) return existing

        val created = SherpaOnnxAsrEngine(
            assetManager = appContext.assets,
            config = AsrConfig(),
            nanoClock = { SystemClock.elapsedRealtimeNanos() }
        )
        _uiState.update { it.copy(asrHealthDetail = "Loading Whisper Tiny INT8...") }
        created.initialize()
        cachedWhisperAsr = created
        return created
    }

    private fun buildOrReuseDetector(): HybridScamDetector {
        val existing = activeDetector
        if (existing != null) return existing

        val ontology = appContext.assets.open("rules/scam_ontology_v1.json").use {
            ScamOntologyLoader.load(it)
        }
        val modelConfig = try {
            appContext.assets.open("models/scam_model_config.json").use {
                ScamModelConfig.fromJsonStream(it)
            }
        } catch (_: Throwable) {
            ScamModelConfig()
        }
        val scorer: Tier2IntentScorer = try {
            val onnxBytes = appContext.assets.open("models/scam_classifier_int8.onnx").use { it.readBytes() }
            val tokenizer = appContext.assets.open("models/scam_vocab.json").use {
                WordPieceTokenizer.fromJsonStream(it)
            }
            TransformerOnnxTier2Scorer(
                modelBytes = onnxBytes,
                tokenizer = tokenizer,
                archetypes = modelConfig.archetypes
            ) { SystemClock.elapsedRealtimeNanos() }
        } catch (_: Throwable) {
            try {
                val legacyBytes = appContext.assets.open("models/scam_intent_v1.onnx").use { it.readBytes() }
                OnnxTier2Scorer(legacyBytes) { SystemClock.elapsedRealtimeNanos() }
            } catch (_: Throwable) {
                appContext.assets.open("rules/scam_intent_weights_v1.json").use {
                    CalibratedWeightsTier2Scorer.fromJsonStream(it)
                }
            }
        }
        return HybridScamDetector(
            ontology = ontology,
            tier2Scorer = scorer,
            modelConfig = modelConfig,
            nanoClock = { SystemClock.elapsedRealtimeNanos() }
        ).also { activeDetector = it }
    }
}

object ShieldRuntime {
    @Volatile
    private var instance: ShieldOrchestrator? = null

    fun get(context: Context): ShieldOrchestrator {
        return instance ?: synchronized(this) {
            instance ?: ShieldOrchestrator(context.applicationContext).also { instance = it }
        }
    }
}
