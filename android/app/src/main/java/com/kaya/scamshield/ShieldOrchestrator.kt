package com.kaya.scamshield

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicLong
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.kaya.scamshield.asr.AsrConfig
import com.kaya.scamshield.asr.AsrPipelineCoordinator
import com.kaya.scamshield.asr.HinglishNormalizer
import com.kaya.scamshield.asr.ScriptedDemoAsrEngine
import com.kaya.scamshield.asr.SherpaOnnxAsrEngine
import com.kaya.scamshield.asr.StreamingAsrEngine
import com.kaya.scamshield.audio.AudioFrameSource
import com.kaya.scamshield.audio.AudioRouter
import com.kaya.scamshield.audio.DeterministicWavAudioSource
import com.kaya.scamshield.audio.EnergyZcrVadProcessor
import com.kaya.scamshield.audio.LiveMicAudioSource
import com.kaya.scamshield.audio.LiveMicSourcePreference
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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Single on-device orchestrator binding Core-Audio, Core-ASR, Core-Scam,
 * Benchmark LatencyTracker, and ScamAlertOverlayManager.
 */
class ShieldOrchestrator(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val overlayManager = ScamAlertOverlayManager(appContext)
    private val guardianManager = GuardianAlertManager(appContext)
    private val audioRouter = AudioRouter(appContext)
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
    private val sessionMutex = Mutex()
    private var telephonyListenerRegistered = false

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
        val guardianCfg = guardianManager.loadConfig()
        _uiState.update {
            it.copy(
                scenarios = scenarios,
                selectedScenarioId = scenarios.firstOrNull()?.id ?: "scam_bank_otp",
                privacyAudit = audit,
                guardianConfig = guardianCfg,
                showGuardianSetup = !guardianCfg.onboardingCompleted
            )
        }
        refreshPermissions()
    }

    @SuppressLint("MissingPermission", "DEPRECATION")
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
        val hasPhone = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (hasPhone && !telephonyListenerRegistered) {
            registerTelephonyCallListener()
        }

        val callActive = audioRouter.isInCallMode()

        _uiState.update {
            it.copy(
                hasMicPermission = hasMic,
                hasOverlayPermission = hasOverlay,
                hasNotificationPermission = hasNotif,
                hasPhonePermission = hasPhone,
                hasSmsPermission = true,
                isTelephonyCallActive = callActive,
                audioModeLabel = audioRouter.audioModeLabel(),
                isSpeakerphoneOn = audioRouter.isSpeakerphoneActive(),
                headsetConnected = audioRouter.isExternalHeadsetConnected()
            )
        }
    }

    @SuppressLint("MissingPermission", "DEPRECATION")
    private fun registerTelephonyCallListener() {
        val tm = appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleTelephonyCallState(state)
                    }
                }
                tm.registerTelephonyCallback(appContext.mainExecutor, cb)
            } else {
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleTelephonyCallState(state)
                    }
                }
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
            telephonyListenerRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun handleTelephonyCallState(callState: Int) {
        val inCall = callState == TelephonyManager.CALL_STATE_OFFHOOK || audioRouter.isInCallMode()
        _uiState.update {
            it.copy(
                isTelephonyCallActive = inCall,
                audioModeLabel = audioRouter.audioModeLabel(),
                isSpeakerphoneOn = audioRouter.isSpeakerphoneActive(),
                headsetConnected = audioRouter.isExternalHeadsetConnected()
            )
        }
        (activeSource as? LiveMicAudioSource)?.notifyCallTransition(inCall = inCall)
    }

    fun openGuardianSetup() {
        _uiState.update { it.copy(showGuardianSetup = true, guardianStatusMessage = null) }
    }

    fun dismissGuardianSetup(skipOnboarding: Boolean) {
        if (skipOnboarding) {
            guardianManager.skipOnboarding()
        }
        _uiState.update {
            it.copy(
                showGuardianSetup = false,
                guardianConfig = guardianManager.loadConfig()
            )
        }
    }

    fun saveGuardianConfig(config: GuardianConfig) {
        guardianManager.saveConfig(config)
        val saved = guardianManager.loadConfig()
        _uiState.update {
            it.copy(
                guardianConfig = saved,
                showGuardianSetup = false,
                guardianStatusMessage = if (saved.isConfigured) {
                    "Guardian active: offline SMS alerts enabled for ${saved.profileType.label}"
                } else {
                    "Guardian alert preferences saved"
                }
            )
        }
    }

    fun sendTestGuardianSms(draftConfig: GuardianConfig) {
        guardianManager.saveConfig(draftConfig)
        val saved = guardianManager.loadConfig()
        val outcome = guardianManager.sendTestAlert(saved)
        val msg = when (outcome) {
            is GuardianSmsOutcome.Sent -> "Test offline SMS sent to ${outcome.recipient}"
            is GuardianSmsOutcome.FallbackLaunched -> outcome.reason
            is GuardianSmsOutcome.Skipped -> outcome.reason
        }
        _uiState.update { it.copy(guardianConfig = saved, guardianStatusMessage = msg) }
    }

    fun selectLiveMicSource(pref: LiveMicSourcePreference) {
        scope.launch {
            sessionMutex.withLock {
                val wasLive = _uiState.value.isShieldActive && _uiState.value.mode == ShieldOperatingMode.LIVE_SPEAKERPHONE
                _uiState.update { it.copy(selectedMicSource = pref, audioSourceName = pref.displayName) }
                if (wasLive) {
                    startLiveMicShieldLocked(clearSession = false)
                }
            }
        }
    }

    fun setAsrLanguage(langCode: String) {
        val cleaned = langCode.trim().lowercase()
        val prev = _uiState.value.asrLanguageCode
        if (prev == cleaned) return
        _uiState.update {
            it.copy(
                asrLanguageCode = cleaned,
                asrHealthDetail = "Switching Speech Model (${cleaned.ifEmpty { "auto" }.uppercase()})..."
            )
        }
        scope.launch {
            sessionMutex.withLock {
                val wasLive = _uiState.value.isShieldActive && _uiState.value.mode == ShieldOperatingMode.LIVE_SPEAKERPHONE
                val wasWhisperDemo = _uiState.value.isShieldActive &&
                    _uiState.value.mode == ShieldOperatingMode.DETERMINISTIC_DEMO &&
                    _uiState.value.useWhisperOnDemoWav
                val activeScenario = _uiState.value.selectedScenarioId

                // Stop any active audio/VAD/ASR pipeline FIRST before releasing native Sherpa recognizer
                if (wasLive || wasWhisperDemo) {
                    stopInternal(clearTranscripts = false, resetDetector = false)
                } else {
                    activeAsrCoordinator?.unbindAndJoin()
                    activeAsrCoordinator = null
                }

                val oldWhisper = cachedWhisperAsr
                cachedWhisperAsr = null
                if (activeAsrEngine === oldWhisper) {
                    activeAsrEngine = null
                }
                oldWhisper?.release()

                when {
                    wasLive -> startLiveMicShieldLocked(clearSession = false)
                    wasWhisperDemo -> startDeterministicDemoLocked(activeScenario)
                    else -> _uiState.update {
                        it.copy(asrHealthDetail = "Speech Model set to ${cleaned.ifEmpty { "auto" }.uppercase()}")
                    }
                }
            }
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

    fun simulateCallerTurn(rawSpeechText: String, acousticStress: Float = 0.65f) {
        val trimmed = rawSpeechText.trim()
        if (trimmed.isEmpty()) return

        scope.launch {
            sessionMutex.withLock {
                if (_uiState.value.isShieldActive) {
                    stopInternal(clearTranscripts = false, resetDetector = false)
                }
                val detector = buildOrReuseDetector()
                val canonical = HinglishNormalizer.normalize(trimmed)
                val simId = "interactive_sim"
                val tSpoken = SystemClock.elapsedRealtimeNanos()
                val verdict = detector.evaluate(
                    canonicalText = canonical,
                    rawText = trimmed,
                    acousticStressScore = acousticStress,
                    timestampMs = (tSpoken / 1_000_000L)
                )

                var recorded = _uiState.value.latestMeasurement
                var newGuardianMsg = _uiState.value.guardianStatusMessage
                if (verdict.riskLevel == RiskLevel.HIGH_RISK) {
                    latencyTracker.resetScenario(simId)
                    latencyTracker.onTriggerSpoken(simId, "sim_turn", tSpoken)
                    recorded = latencyTracker.onAlertRendered(simId, SystemClock.elapsedRealtimeNanos()) ?: recorded
                    overlayManager.showScamWarning(
                        oneLineReason = verdict.oneLineReason,
                        latencyMs = recorded?.latencyMs ?: (verdict.tier1LatencyMs + verdict.tier2LatencyMs),
                        alertTitle = verdict.alertTitle
                    )
                    when (val smsResult = guardianManager.maybeSendHighRiskAlert(verdict.oneLineReason)) {
                        is GuardianSmsOutcome.Sent -> newGuardianMsg = "Guardian SMS sent to ${smsResult.recipient}"
                        is GuardianSmsOutcome.FallbackLaunched -> newGuardianMsg = smsResult.reason
                        is GuardianSmsOutcome.Skipped -> Unit
                    }
                }

                val uiItem = TranscriptUiItem(
                    id = "sim-${SystemClock.elapsedRealtimeNanos()}",
                    text = trimmed,
                    timestampMs = verdict.tier1LatencyMs + verdict.tier2LatencyMs,
                    isPartial = false,
                    matchedTriggers = verdict.currentTurnTriggers
                )

                _uiState.update { cur ->
                    cur.copy(
                        isShieldActive = false,
                        mode = ShieldOperatingMode.DETERMINISTIC_DEMO,
                        riskLevel = verdict.riskLevel,
                        riskScore = verdict.riskScore,
                        activeStage = verdict.activeStage,
                        alertTitle = verdict.alertTitle,
                        oneLineReason = verdict.oneLineReason,
                        matchedTriggers = verdict.matchedTriggers,
                        transcriptEntries = (cur.transcriptEntries + uiItem).takeLast(40),
                        latestMeasurement = recorded,
                        allMeasurements = latencyTracker.measurements.value,
                        guardianStatusMessage = newGuardianMsg,
                        audioHealthDetail = "Call Simulator (${verdict.tier1LatencyMs + verdict.tier2LatencyMs}ms AI inference)",
                        asrHealthDetail = "Direct Hinglish Simulator • On-Device ONNX"
                    )
                }
            }
        }
    }

    fun startLiveMicShield() {
        scope.launch {
            sessionMutex.withLock {
                startLiveMicShieldLocked(clearSession = true)
            }
        }
    }

    private suspend fun startLiveMicShieldLocked(clearSession: Boolean) {
        stopInternal(clearTranscripts = clearSession, resetDetector = clearSession)
        if (clearSession) {
            guardianManager.resetSessionCooldown()
        }

        val detector = buildOrReuseDetector()
        if (clearSession) {
            detector.resetSession()
        }

        val asr = try {
            getOrInitWhisperEngine().also { it.resetSession() }
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(
                    isShieldActive = false,
                    asrHealthDetail = "Speech model load failed: ${t.message ?: t.javaClass.simpleName}",
                    audioHealthDetail = "Idle"
                )
            }
            return
        }
        activeAsrEngine = asr

        val vadProcessor = createBestVadProcessor()
        val vadSegmenter = VadSegmenter(vadProcessor = vadProcessor)
        activeVadProcessor = vadProcessor
        activeVadSegmenter = vadSegmenter

        val micSource = LiveMicAudioSource(
            audioRouter = audioRouter,
            enableSpeakerphone = true,
            enableAec = false, // Never echo-cancel speakerphone caller downlink voice
            enableNs = false,
            sourcePreference = _uiState.value.selectedMicSource
        )
        activeSource = micSource

        _uiState.update { cur ->
            cur.copy(
                isShieldActive = true,
                mode = ShieldOperatingMode.LIVE_SPEAKERPHONE,
                riskLevel = if (clearSession) RiskLevel.SAFE else cur.riskLevel,
                riskScore = if (clearSession) 0f else cur.riskScore,
                activeStage = if (clearSession) TacticStage.S0_NEUTRAL else cur.activeStage,
                alertTitle = if (clearSession) "SHIELD ACTIVE — SAFE" else cur.alertTitle,
                oneLineReason = if (clearSession) "Listening on speakerphone — zero audio leaves device." else cur.oneLineReason,
                matchedTriggers = if (clearSession) emptyList() else cur.matchedTriggers,
                transcriptEntries = if (clearSession) emptyList() else cur.transcriptEntries,
                latestMeasurement = if (clearSession) null else cur.latestMeasurement,
                guardianStatusMessage = if (clearSession) null else cur.guardianStatusMessage,
                deadMicDetected = false,
                voiceEnergy = 0f,
                lowBandEnergy = 0f,
                midBandEnergy = 0f,
                highBandEnergy = 0f,
                audioHealthDetail = "Initializing Live Mic (${_uiState.value.selectedMicSource.displayName})...",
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

    fun startDeterministicDemo(scenarioId: String = _uiState.value.selectedScenarioId) {
        scope.launch {
            sessionMutex.withLock {
                startDeterministicDemoLocked(scenarioId)
            }
        }
    }

    private suspend fun startDeterministicDemoLocked(scenarioId: String) {
        val scenario = _uiState.value.scenarios.firstOrNull { it.id == scenarioId } ?: return
        stopInternal(clearTranscripts = true)
        guardianManager.resetSessionCooldown()
        latencyTracker.resetScenario(scenario.id)

        val detector = buildOrReuseDetector()
        detector.resetSession()

        val useWhisper = _uiState.value.useWhisperOnDemoWav
        val asr: StreamingAsrEngine = if (useWhisper) {
            try {
                getOrInitWhisperEngine().also { it.resetSession() }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isShieldActive = false,
                        asrHealthDetail = "Speech model load failed: ${t.message ?: t.javaClass.simpleName}"
                    )
                }
                return
            }
        } else {
            ScriptedDemoAsrEngine(
                utterances = scenario.scriptedUtterances,
                nanoClock = { SystemClock.elapsedRealtimeNanos() }
            ).also { it.initialize() }
        }
        activeAsrEngine = asr

        val vadProcessor = createBestVadProcessor()
        val vadSegmenter = VadSegmenter(vadProcessor = vadProcessor)
        activeVadProcessor = vadProcessor
        activeVadSegmenter = vadSegmenter

        val wavSource = DeterministicWavAudioSource(
            streamProvider = { appContext.assets.open(scenario.assetWavPath) },
            triggers = scenario.triggers.map { it.toAudioTriggerMarker() },
            realTimePacing = true,
            nanoClock = { SystemClock.elapsedRealtimeNanos() },
            onTriggerReached = { marker, nanos ->
                latencyTracker.onTriggerSpoken(scenario.id, marker.id, nanos)
            },
            onCompleted = {
                scope.launch {
                    try {
                        vadSegmenter.flushPending()
                    } catch (_: Exception) {
                    }
                    _uiState.update {
                        it.copy(
                            isShieldActive = false,
                            audioHealthDetail = "Completed: ${scenario.title}"
                        )
                    }
                }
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
                alertTitle = "SHIELD ACTIVE — SAFE",
                oneLineReason = "Running demo: ${scenario.title}",
                matchedTriggers = emptyList(),
                transcriptEntries = emptyList(),
                latestMeasurement = null,
                allMeasurements = latencyTracker.measurements.value,
                guardianStatusMessage = null,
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

    fun startUploadedAudio(uri: Uri) {
        scope.launch {
            _uiState.update {
                it.copy(
                    mode = ShieldOperatingMode.DETERMINISTIC_DEMO,
                    audioHealthDetail = "Decoding selected recording in RAM (zero disk save)...",
                    asrHealthDetail = "Preparing Whisper Tiny INT8 (${_uiState.value.asrLanguageCode.ifEmpty { "auto" }.uppercase()})"
                )
            }

            val decoded = try {
                withContext(Dispatchers.IO) {
                    UriAudioDecoder.decodeToWav16kMono(appContext, uri)
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isShieldActive = false,
                        audioHealthDetail = "Audio decode failed: ${t.message ?: t.javaClass.simpleName}"
                    )
                }
                return@launch
            }

            sessionMutex.withLock {
                stopInternal(clearTranscripts = true)
                guardianManager.resetSessionCooldown()
                val scenarioId = "uploaded_audio"
                latencyTracker.resetScenario(scenarioId)

                val detector = buildOrReuseDetector()
                detector.resetSession()

                val asr = try {
                    getOrInitWhisperEngine().also { it.resetSession() }
                } catch (t: Throwable) {
                    _uiState.update {
                        it.copy(
                            isShieldActive = false,
                            asrHealthDetail = "Speech model load failed: ${t.message ?: t.javaClass.simpleName}"
                        )
                    }
                    return@withLock
                }
                activeAsrEngine = asr

                val vadProcessor = createBestVadProcessor()
                val vadSegmenter = VadSegmenter(vadProcessor = vadProcessor)
                activeVadProcessor = vadProcessor
                activeVadSegmenter = vadSegmenter

                val wavBytes = decoded.wav16kMonoBytes
                val wavSource = DeterministicWavAudioSource(
                    streamProvider = { ByteArrayInputStream(wavBytes) },
                    triggers = emptyList(),
                    realTimePacing = true,
                    nanoClock = { SystemClock.elapsedRealtimeNanos() },
                    onCompleted = {
                        scope.launch {
                            try {
                                vadSegmenter.flushPending()
                            } catch (_: Exception) {
                            }
                            _uiState.update {
                                it.copy(
                                    isShieldActive = false,
                                    audioHealthDetail = "Completed uploaded audio: ${decoded.displayName}"
                                )
                            }
                        }
                    }
                )
                activeSource = wavSource

                _uiState.update {
                    it.copy(
                        isShieldActive = true,
                        mode = ShieldOperatingMode.DETERMINISTIC_DEMO,
                        uploadedAudioName = decoded.displayName,
                        riskLevel = RiskLevel.SAFE,
                        riskScore = 0f,
                        activeStage = TacticStage.S0_NEUTRAL,
                        alertTitle = "SHIELD ACTIVE — SAFE",
                        oneLineReason = "Analyzing uploaded audio (${decoded.durationMs / 1000}s) locally...",
                        matchedTriggers = emptyList(),
                        transcriptEntries = emptyList(),
                        latestMeasurement = null,
                        allMeasurements = latencyTracker.measurements.value,
                        guardianStatusMessage = null,
                        audioHealthDetail = "Ephemeral RAM stream: ${decoded.displayName}",
                        asrHealthDetail = asr.health.value.modelName
                    )
                }

                bindSessionPipelines(
                    scenarioId = scenarioId,
                    source = wavSource,
                    vadSegmenter = vadSegmenter,
                    asr = asr,
                    detector = detector
                )

                if (_uiState.value.playDemoAudioAloud) {
                    wavAudioPlayer.playAsync(scope) { ByteArrayInputStream(wavBytes) }
                }
                wavSource.start(scope)
            }
        }
    }

    fun stopAndWipeSession() {
        scope.launch {
            sessionMutex.withLock {
                stopInternal(clearTranscripts = true, resetDetector = true)
                guardianManager.resetSessionCooldown()
                _uiState.update {
                    it.copy(
                        isShieldActive = false,
                        uploadedAudioName = null,
                        riskLevel = RiskLevel.SAFE,
                        riskScore = 0f,
                        activeStage = TacticStage.S0_NEUTRAL,
                        alertTitle = "SHIELD READY",
                        oneLineReason = "Session memory wiped — ready for next call.",
                        matchedTriggers = emptyList(),
                        transcriptEntries = emptyList(),
                        latestMeasurement = null,
                        guardianStatusMessage = null,
                        vadSpeechProb = 0f,
                        acousticStress = 0f,
                        voiceEnergy = 0f,
                        lowBandEnergy = 0f,
                        midBandEnergy = 0f,
                        highBandEnergy = 0f,
                        deadMicDetected = false,
                        audioHealthDetail = "Wiped & Idle"
                    )
                }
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
                _uiState.update { cur ->
                    val safeDeadMicReason = if (health.deadMicDetected && cur.riskLevel == RiskLevel.SAFE) {
                        "No clear call voice reaching mic — verify Speakerphone ON or switch source."
                    } else {
                        cur.oneLineReason
                    }
                    cur.copy(
                        audioHealthDetail = health.detail,
                        deadMicDetected = health.deadMicDetected,
                        isClientSilenced = health.isClientSilenced,
                        audioSourceName = health.audioSourceName,
                        audioModeLabel = audioRouter.audioModeLabel(),
                        isSpeakerphoneOn = audioRouter.isSpeakerphoneActive(),
                        headsetConnected = audioRouter.isExternalHeadsetConnected(),
                        isTelephonyCallActive = audioRouter.isInCallMode() || cur.isTelephonyCallActive,
                        oneLineReason = safeDeadMicReason
                    )
                }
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
            var evCounter = 0
            vadSegmenter.vadEvents.collect { ev ->
                evCounter++
                latestAcousticStress = ev.features.stressScore
                val normalizedDb = ((ev.features.rmsDb + 55f) / 45f).coerceIn(0f, 1f)
                val refreshRoute = evCounter % 8 == 0
                _uiState.update { cur ->
                    cur.copy(
                        vadSpeechProb = ev.speechProbability,
                        acousticStress = ev.features.stressScore,
                        voiceEnergy = normalizedDb,
                        voiceRmsDb = ev.features.rmsDb,
                        lowBandEnergy = ev.features.lowBandEnergy,
                        midBandEnergy = ev.features.midBandEnergy,
                        highBandEnergy = ev.features.highBandEnergy,
                        audioModeLabel = if (refreshRoute) audioRouter.audioModeLabel() else cur.audioModeLabel,
                        isSpeakerphoneOn = if (refreshRoute) audioRouter.isSpeakerphoneActive() else cur.isSpeakerphoneOn
                    )
                }
            }
        }

        val lastChunkCapturedNanos = AtomicLong(0L)
        sessionJobs += scope.launch {
            vadSegmenter.speechChunks.collect { chunk ->
                lastChunkCapturedNanos.set(chunk.capturedAtNanos)
            }
        }

        sessionJobs += scope.launch {
            var latestScore = 0f
            var latestLevel = RiskLevel.SAFE
            var latestStage = TacticStage.S0_NEUTRAL
            var latestAlertTitle = _uiState.value.alertTitle
            var latestReason = _uiState.value.oneLineReason
            var latestTriggers: List<String> = emptyList()
            var latestTurnTriggers: List<String> = emptyList()

            asr.transcripts.collect { seg ->
                var newMeasurement = _uiState.value.latestMeasurement
                var newGuardianMsg = _uiState.value.guardianStatusMessage

                if (seg.canonicalRomanText.isNotBlank()) {
                    val verdict = detector.evaluate(
                        canonicalText = seg.canonicalRomanText,
                        rawText = seg.rawText,
                        acousticStressScore = latestAcousticStress,
                        timestampMs = seg.endMs
                    )
                    latestScore = verdict.riskScore
                    latestLevel = verdict.riskLevel
                    latestStage = verdict.activeStage
                    latestAlertTitle = verdict.alertTitle
                    latestReason = verdict.oneLineReason
                    latestTriggers = verdict.matchedTriggers
                    latestTurnTriggers = verdict.currentTurnTriggers

                    if (verdict.riskLevel == RiskLevel.HIGH_RISK) {
                        val renderNanos = SystemClock.elapsedRealtimeNanos()
                        var recorded = latencyTracker.onAlertRendered(scenarioId, renderNanos)
                        if (recorded == null && scenarioId == "uploaded_audio") {
                            val onset = lastChunkCapturedNanos.get()
                            if (onset > 0L) {
                                latencyTracker.onTriggerSpoken(scenarioId, "detected_scam_phrase", onset)
                                recorded = latencyTracker.onAlertRendered(scenarioId, SystemClock.elapsedRealtimeNanos())
                            }
                        }
                        if (recorded != null) {
                            newMeasurement = recorded
                        }
                        overlayManager.showScamWarning(
                            oneLineReason = verdict.oneLineReason,
                            latencyMs = recorded?.latencyMs ?: newMeasurement?.latencyMs,
                            alertTitle = verdict.alertTitle
                        )
                        when (val smsResult = guardianManager.maybeSendHighRiskAlert(verdict.oneLineReason)) {
                            is GuardianSmsOutcome.Sent -> {
                                newGuardianMsg = "Guardian SMS sent to ${smsResult.recipient}"
                            }
                            is GuardianSmsOutcome.FallbackLaunched -> {
                                newGuardianMsg = smsResult.reason
                            }
                            is GuardianSmsOutcome.Skipped -> Unit
                        }
                    }
                }

                _uiState.update { cur ->
                    val existingIdx = cur.transcriptEntries.indexOfFirst { it.id == seg.id }
                    val mergedText = if (existingIdx >= 0) {
                        mergeRollingUtteranceText(cur.transcriptEntries[existingIdx].text, seg.rawText)
                    } else {
                        seg.rawText
                    }
                    val mergedTriggers = if (existingIdx >= 0) {
                        (cur.transcriptEntries[existingIdx].matchedTriggers + latestTurnTriggers).distinct()
                    } else {
                        latestTurnTriggers
                    }
                    val uiItem = TranscriptUiItem(
                        id = seg.id,
                        text = mergedText,
                        timestampMs = seg.endMs,
                        isPartial = seg.isPartial,
                        matchedTriggers = mergedTriggers
                    )
                    val updatedList = if (existingIdx >= 0) {
                        cur.transcriptEntries.toMutableList().apply { set(existingIdx, uiItem) }
                    } else {
                        (cur.transcriptEntries + uiItem).takeLast(40)
                    }
                    cur.copy(
                        riskLevel = latestLevel,
                        riskScore = latestScore,
                        activeStage = latestStage,
                        alertTitle = latestAlertTitle,
                        oneLineReason = latestReason,
                        matchedTriggers = latestTriggers,
                        transcriptEntries = updatedList,
                        latestMeasurement = newMeasurement,
                        allMeasurements = latencyTracker.measurements.value,
                        guardianStatusMessage = newGuardianMsg
                    )
                }
            }
        }
    }

    private fun mergeRollingUtteranceText(existing: String, incomingWindow: String): String {
        val oldWords = existing.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val newWords = incomingWindow.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (oldWords.isEmpty()) return incomingWindow.trim()
        if (newWords.isEmpty()) return existing.trim()

        // If the rolling ASR window still starts with the first words of the current paragraph, update inline cleanly
        if (newWords.size >= 2 && oldWords.size >= 2 &&
            oldWords[0].equals(newWords[0], ignoreCase = true) &&
            oldWords[1].equals(newWords[1], ignoreCase = true)
        ) {
            return newWords.joinToString(" ")
        }

        // Otherwise splice suffix/prefix overlap so continuous >4s speech never drops earlier words
        val maxOverlap = minOf(oldWords.size, newWords.size)
        for (k in maxOverlap downTo 2) {
            var match = true
            for (i in 0 until k) {
                if (!oldWords[oldWords.size - k + i].equals(newWords[i], ignoreCase = true)) {
                    match = false
                    break
                }
            }
            if (match) {
                val head = oldWords.subList(0, oldWords.size - k)
                return (head + newWords).joinToString(" ")
            }
        }
        return if (newWords.size >= oldWords.size) newWords.joinToString(" ") else oldWords.joinToString(" ")
    }

    private suspend fun stopInternal(clearTranscripts: Boolean, resetDetector: Boolean = true) {
        wavAudioPlayer.stop()

        try {
            activeSource?.stop()
        } catch (_: Exception) {
        } finally {
            activeSource = null
        }

        activeAsrCoordinator?.unbindAndJoin()
        activeAsrCoordinator = null

        val jobsSnapshot = sessionJobs.toList()
        sessionJobs.clear()
        withTimeoutOrNull(1_500L) {
            jobsSnapshot.forEach { it.cancelAndJoin() }
        }

        activeVadSegmenter?.wipeSession()
        activeVadSegmenter = null

        activeVadProcessor?.release()
        activeVadProcessor = null

        activeAsrEngine?.resetSession()
        if (resetDetector) {
            activeDetector?.resetSession()
            overlayManager.dismiss()
        }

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
            config = AsrConfig(language = _uiState.value.asrLanguageCode),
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
