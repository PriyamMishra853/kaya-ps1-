# Session Handoff — Live Scam-Call Shield (PS1)

> **Current Release**: **`v4.2.0`** (`versionCode = 42`, signed Release APK — Final Release) · **Repo Branch**: `main`
> **Direct APK Download**: https://github.com/PriyamMishra853/kaya-ps1-/releases/download/v4.2.0/LiveScamCallShield-v4.2.0.apk (`156.0 MB` / `163,611,322` bytes, SHA-256 `70584ce6ad2d5f6540619367afa373476c6cf3c5aa43256495d2dc81946f170d`)

---

## 1. Current Verified Status (`v4.2.0`)

- **Gradle Build & Verification**:
  - Command:
    ```bash
    JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
      android/gradlew -p android testDebugUnitTest --rerun-tasks --offline
    ```
  - Result: **BUILD SUCCESSFUL** (`clean` + `assembleRelease` + `lintVitalRelease`, APK v2 + v3 signed with `enableV1Signing = false`, `extractNativeLibs = true`, `zipalign` verified, zero `apksigner` warnings).
  - **Unit & End-to-End Tests**: **`45 / 45` passing across `13` test files (`0` failures, `0` skipped)**:
    - `:core-audio`: `9 / 9` (`PcmResamplerTest` 1, `PcmRingBufferTest` 3, `VadSegmenterAndStressTest` 3, `WavParserAndDeterministicSourceTest` 2)
    - `:core-asr`: `12 / 12` (`HinglishNormalizerTest` 8, `TranscriptOverlapDeduperTest` 2, `ScriptedDemoAsrAndCoordinatorTest` 2)
    - `:core-scam`: `20 / 20` (`HybridScamDetectorTest` 16, `Tier1FuzzyMatcherTest` 2, `WordPieceTokenizerTest` 2)
    - `:benchmark-harness`: `2 / 2` (`DemoScenarioRepositoryAndLatencyTrackerTest` 2)
    - `:app`: `2 / 2` (`PrivacyManifestGuardTest` 1, `GuardianAlertManagerTest` 1)
- **What Changed in `v4.2.0` (Core Scam Engine Rebuild — Zero Out-of-Distribution False Positives)**:
  - **Domain-Grounded Core Engine (`FraudDomainGrounding.kt`, `HybridScamDetector.kt`)**: Stopped out-of-distribution ONNX hallucinations on general everyday conversation (`"what are you doing actually"`, `"how are you I am fine"`, `"I am your friend"`, `"everyone this is..."`, `"core priority..."`) from raising false `HIGH_RISK` alerts OR poisoning `TacticStateMachine` for later turns. Normal non-domain speech is clamped to `<= 0.08f` (`SAFE`), single-axis casual speech stays `SAFE`, while real multi-axis scams and paraphrased story scams trigger `HIGH_RISK` in `< 3s`.
  - **Grounded One-Line Explanations (`OneLineExplainer.kt`, `FraudDomainGrounding.validateArchetype`)**: Stopped ungrounded archetype fabrication (`Tax_Challan_Threat` / `Digital_Arrest_Police`) when no domain words exist in the transcript, and separated `Utility / Power-Cut` headlines from `Tax / E-Challan` headlines.
  - **ASR `*sad music*` Hallucination Fix (`HinglishNormalizer.kt`)**: Expanded `ARTIFACT_REGEX` to strip `*...*` and `♪...♪` Whisper non-speech tags.
- **What Changed in `v4.1.0` (Installer & Simulator Fix)**:
  - **APK Install & Xiaomi PackageInstaller Fix**: Disabled legacy `enableV1Signing` (which produced 37 unsigned `META-INF/*.version` warnings), excluded `META-INF/*.version`, enabled `jniLibs.useLegacyPackaging = true` + `android:extractNativeLibs="true"` (shrinking download size from `208 MB` to `156.0 MB` and avoiding uncompressed mmap issues), and replaced `@android:drawable/ic_lock_lock` with local vector drawable `res/drawable/ic_shield_launcher.xml`.
  - **Android 14/15 Call Simulator Crash Fix**: Guarded `CallShieldForegroundService.startForegroundCompat` and `MainActivity.onStartDemo` so **Call Simulator** runs cleanly even before the user grants `RECORD_AUDIO` permission (preventing `SecurityException` on `FOREGROUND_SERVICE_TYPE_MICROPHONE`).
  - **All README Buttons Fixed**: Replaced special-character shields.io badge URLs with clean URL-safe badges pointing directly to `https://github.com/PriyamMishra853/kaya-ps1-/releases/download/v4.1.0/LiveScamCallShield-v4.1.0.apk` and `https://github.com/PriyamMishra853/kaya-ps1-/releases/tag/v4.1.0`.
- **What Changed in `v4.0.0`**:
  - **All 3 Speech Models Work Race-Free (`Hinglish (EN)`, `Hindi`, `Auto`)**: Added `AsrPipelineCoordinator.unbindAndJoin()`, synchronized `SherpaOnnxAsrEngine.recognizerLock` + `@Volatile released`, `SileroVadProcessor` release guard, `ShieldOrchestrator.sessionMutex`, and expanded Devanagari canonicalizations in `HinglishNormalizer.kt`.
  - **Continuous Transcript Box & `~2s` Read Cadence**: Tuned `VadSegmenter` (`strideFrames = 45` / `1440 ms`, `maxWindowFrames = 125` / `4.0 s`, `hangoverFrames = 18` / `576 ms` natural pause break), added rolling overlap splicing (`mergeRollingUtteranceText`), and replaced choppy per-line boxes in `ShieldDashboardScreen.kt` (`TranscriptConsoleCard`) with one unified scrolling transcript box breaking cleanly at pauses.
  - **Zero-Cloud Ephemeral Local Voice Audio Upload**: Added `PcmResampler.kt` (`core-audio`), `UriAudioDecoder.kt` (`MediaExtractor` + `MediaCodec` strictly in RAM), `startUploadedAudio(uri)` in `ShieldOrchestrator.kt` with measured `< 3s` alert latency, and `Upload Voice Audio (.wav / .mp3 / .m4a)` picker in `MainActivity.kt` / `ShieldDashboardScreen.kt`.
  - **Contextual Story Detection Calibration**: Tuned `HybridScamDetector.kt` (`stageEscalated` and `sustainedContext` thresholds) to minimize false negatives on contextual multi-turn scams while keeping `"hello"`, `"5000 cash"`, and normal friend/EMI calls strictly `SAFE`.
- **Permissions Audit (`aapt2 dump permissions` on `app-release.apk`)**:
  - Present: `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `READ_PHONE_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `SYSTEM_ALERT_WINDOW`, `VIBRATE`.
  - **Strictly Omitted (Zero-Cloud + Play-Protect Clean)**: `android.permission.INTERNET`, `ACCESS_NETWORK_STATE`, `SEND_SMS`, `READ_SMS`, `BIND_ACCESSIBILITY_SERVICE`.

---

## 2. What Was Implemented & Fixed Up to `v3.2.0`

1. **False-Positive Elimination & Local Transformer Retraining (`tools/scam-model-trainer`, `:core-scam`)**:
   - Retrained `android/app/src/main/assets/models/scam_classifier_int8.onnx` (`12.94 MB`, `20.7 ms` mean single-thread CPU latency, `vocab = 3,990`) with 1,050+ casual cash/ATM/EMI/rent Hinglish hard negatives (`dataset_builder.py`, `dataset3_generator.py`, `calibrate_and_eval.py`).
   - Added `benignPersonalMoneyGuard` in `Tier1FuzzyMatcher.kt`, plus 12s silence gap reset (`CLAUSE_GAP_RESET_MS`), `isCasualMoneyOrShortPhrase` gate, fixed uncorroborated single-turn clamp, and prevented ONNX `exploitHook` self-escalation without Tier-1 / `S1+S2` convergence in `HybridScamDetector.kt`.
   - Verified scores (`eval_report.md` & calibration checks): `"5000 cash"` = `0.0011`, `"aapka emi due hai"` = `0.0013`, `"hello"` = `0.0015`; `15/15` spoken scam calls caught (`100%`), `0/10` normal call false positives (`0%`).
2. **Live-Call Audio Pipeline, Telephony Transitions & Hallucination Gate (`:core-audio`, `:core-asr`, `:app`)**:
   - `LiveMicAudioSource.kt`: hardware AEC disabled (`enableAec = false`) so speakerphone downlink is not cancelled; registers `AudioRecordingCallback` (`isClientSilenced()`) to rotate sources on OS mute; re-binds `AudioRecord` after `450 ms` Telecom HAL settle on `TelephonyCallback.CallStateListener` / `AudioManager.mode` changes (`notifyCallTransition`); checks external/Bluetooth headsets (`AudioRouter.kt`).
   - `VadSegmenter.kt` & `SherpaOnnxAsrEngine.kt` & `HinglishNormalizer.kt`: gates low-energy/dead-mic noise (`peak < 0.012f`) before Whisper Tiny INT8 and strips Whisper silence hallucinations (`"Thank you."`, `"Thanks for watching"`, `"..."`).
   - Clean Light-Mode Material 3 Compose UI (`ShieldDashboardScreen.kt`), 12-bar pitch/energy waveform (`VoiceWaveformVisualizer.kt`), skippable offline Guardian Mode (`ACTION_SENDTO smsto:` in `GuardianAlertManager.kt`), and live `HAL:` diagnostic strip inside expandable *Pipeline Diagnostics*.

---

## 3. Critical Platform Constraints (Do NOT Repeat These Dead Ends)

1. **Google Play Protect Enhanced Fraud Protection (Sideloaded APKs)**:
   - Adding `BIND_ACCESSIBILITY_SERVICE` (tested in `v3.1.0`, reverted in `v3.2.0`) or `SEND_SMS` / `READ_SMS` (removed after `v2.2.0`) causes Play Protect to **hard-block sideloaded APK installation**. Keep these omitted in `AndroidManifest.xml` (`PrivacyManifestGuardTest` enforces this).
2. **Android 10–15 Same-Phone Cellular Call Mic Isolation (`MODE_IN_CALL`)**:
   - Observed directly on Xiaomi HyperOS/MIUI physical handset during active SIM calls (`IN_CALL (SIM)`): Android's `AudioPolicyManager` gives the System Dialer exclusive mic ownership and returns `isClientSilenced() = true` (zero PCM) across `VOICE_COMMUNICATION`, `MIC`, `CAMCORDER`, `VOICE_RECOGNITION`, and `UNPROCESSED`.
   - `VOICE_CALL` / `CAPTURE_AUDIO_OUTPUT` require `signature|privileged` system ROM signing, and `AudioPlaybackCapture` excludes `USAGE_VOICE_COMMUNICATION`.
   - **Sanctioned Working Demo / Live Modes**:
     - **Two-Phone Live Speakerphone**: Run call on Phone A's speaker while **Live Call Shield** runs on Phone B (`AudioMode = NORMAL`) — captures live remote caller voice cleanly in `< 3s`.
     - **Built-In `Demo Calls (Test)` + `Use Whisper AI on Demo WAV`**: Streams 16 kHz spoken tracks locally through Silero VAD → Whisper Tiny INT8 → INT8 Transformer → `< 3s` overlay warning.

---

## 4. Key Files & Commands for Next AI Tool / Engineer

- **Android Modules** (`android/`):
  - `app/src/main/java/com/kaya/scamshield/`: `MainActivity.kt`, `ShieldOrchestrator.kt`, `ShieldDashboardScreen.kt`, `ShieldUiState.kt`, `CallShieldForegroundService.kt`, `ScamAlertOverlayManager.kt`, `GuardianAlertManager.kt`, `ZeroCloudAuditor.kt`, `VoiceWaveformVisualizer.kt`.
  - `core-audio/.../audio/`: `LiveMicAudioSource.kt`, `AudioRouter.kt`, `VadSegmenter.kt`, `SileroVadProcessor.kt`, `AcousticStressExtractor.kt`, `DeterministicWavAudioSource.kt`.
  - `core-asr/.../asr/`: `SherpaOnnxAsrEngine.kt`, `HinglishNormalizer.kt`, `TranscriptOverlapDeduper.kt`, `AsrPipelineCoordinator.kt`.
  - `core-scam/.../scam/`: `HybridScamDetector.kt`, `Tier1FuzzyMatcher.kt`, `Tier2IntentScorer.kt`, `TacticStateMachine.kt`, `OneLineExplainer.kt`, `WordPieceTokenizer.kt`.
  - `benchmark-harness/.../benchmark/`: `DemoScenarioRepository.kt`, `LatencyTracker.kt`.
- **ML Retraining Pipeline** (`tools/scam-model-trainer/`):
  - Run order: `dataset_builder.py` → `train_and_export.py` → `calibrate_and_eval.py` (automatically copies `scam_classifier_int8.onnx`, `scam_vocab.json`, `scam_model_config.json` into `android/app/src/main/assets/models/` and updates `eval_report.{json,md}`).
- **Signing Keystore**: `~/.android/kaya_release.jks` (auto-detected by `android/app/build.gradle.kts` `release` signingConfig).
- **Local APK Output**: `android/app/build/outputs/apk/release/app-release.apk` (`adb install -r android/app/build/outputs/apk/release/app-release.apk`).
