# Session Handoff — Live Scam-Call Shield (PS1)

> **Current Release**: **`v3.2.0`** (`versionCode = 32`, signed Release APK) · **Repo Branch**: `main`
> **Direct APK Download**: https://github.com/PriyamMishra853/kaya-ps1-/releases/latest/download/LiveScamCallShield-v3.2.0.apk (`198 MB` / `207,657,404` bytes, SHA-256 `ea261019f00600292141e57dd617d5130e79aa60568204a45d5b8f950ef56b53`)

---

## 1. Current Verified Status (`v3.2.0`)

- **Gradle Build & Verification**:
  - Command:
    ```bash
    JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
      android/gradlew -p android test :app:testDebugUnitTest :app:assembleRelease --offline
    ```
  - Result: **BUILD SUCCESSFUL** (`lintVitalRelease` clean, APK v2 + v3 signed via `~/.android/kaya_release.jks`).
  - **Unit & End-to-End Tests**: **`39 / 39` passing across `12` test files (`0` failures, `0` skipped)**:
    - `:core-audio`: `8 / 8` (`PcmRingBufferTest` 3, `VadSegmenterAndStressTest` 3, `WavParserAndDeterministicSourceTest` 2)
    - `:core-asr`: `10 / 10` (`HinglishNormalizerTest` 7, `TranscriptOverlapDeduperTest` 2, `ScriptedDemoAsrAndCoordinatorTest` 1)
    - `:core-scam`: `17 / 17` (`HybridScamDetectorTest` 13, `Tier1FuzzyMatcherTest` 2, `WordPieceTokenizerTest` 2)
    - `:benchmark-harness`: `2 / 2` (`DemoScenarioRepositoryAndLatencyTrackerTest` 2)
    - `:app`: `2 / 2` (`PrivacyManifestGuardTest` 1, `GuardianAlertManagerTest` 1)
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
