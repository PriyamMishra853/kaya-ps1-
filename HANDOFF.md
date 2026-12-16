# Session Handoff — Live Scam-Call Shield (PS1)

> **Purpose**: If AI usage limits or context resets occur at any point, read this file and `docs/PLAN.md` first to resume from the exact checkpoint without repeating work.

---

## Current State

- **Last Completed Phases**: **Phase 0**, **Phase 1**, **Phase 2**, and **Phase 3** — **COMPLETED & VERIFIED**
- **Next Phase to Execute**: **Phase 4 (Hour 9–11) — Intervention Overlay UI, Latency HUD & Zero-Internet Hardening**
- **Build & Test Status**:
  - `./gradlew --offline --no-daemon :core-audio:testDebugUnitTest :core-asr:testDebugUnitTest :core-scam:testDebugUnitTest :app:assembleDebug` → **BUILD SUCCESSFUL**
  - **Total Unit Tests Passing**: **24 / 24** (`:core-audio`: 7/7, `:core-asr`: 7/7, `:core-scam`: 10/10)
  - `aapt2 dump permissions android/app/build/outputs/apk/debug/app-debug.apk` → Confirmed **no `INTERNET` or `ACCESS_NETWORK_STATE` permission**.

---

## Completed Deliverables (Phase 3)

### Hybrid Scam Engine, State Machine & One-Line Explainer (`android/core-scam/` + `tools/scam-model-trainer/`)
- `android/app/src/main/assets/rules/scam_ontology_v1.json` — Weighted Indian fraud ontology covering `impersonation` (SBI/HDFC/ICICI/RBI/TRAI/CBI/NCB/FedEx/Customs), `panic_coercion` (account block, digital arrest, arrest warrant, drugs, secrecy), `exploit_hook` (OTP, UPI PIN, CVV, AnyDesk, TeamViewer, QuickSupport, safe account), and `benign_advisory` damping entries.
- `tools/scam-model-trainer/train_and_export_onnx.py` — Pure-Python trainer & ONNX IR v7/Opset 13 exporter (`47/47` exact multi-label match) producing:
  - `android/app/src/main/assets/models/scam_intent_v1.onnx` (`16 KiB` `Gemm + Sigmoid` ONNX graph)
  - `android/app/src/main/assets/rules/scam_intent_weights_v1.json` (`38 KiB` calibrated weights for JVM tests & fallback)
- `SimpleJsonParser.kt` & `ScamOntologyLoader.kt` — Zero-dependency JSON loader compatible with Android & pure JVM tests.
- `Tier1FuzzyMatcher.kt` — Exact + Jaro-Winkler fuzzy matcher (`< 10 ms`) with defensive OTP advisory guards (`"bank kabhi bhi OTP nahi maangta"`) and doorstep delivery guards.
- `HinglishFeatureVectorizer.kt` & `Tier2IntentScorer.kt` — Deterministic 1024-dim FNV-1a hashed word/bigram/char-4gram L2 vectorizer + `OnnxTier2Scorer` (`onnxruntime-android`) & `CalibratedWeightsTier2Scorer`.
- `TacticStateMachine.kt` — `45 s` / 8-turn rolling context window with exponential time decay tracking `S0_NEUTRAL` → `S1_IMPERSONATION` → `S2_PANIC_COERCION` → `S3_EXPLOIT_HOOK`.
- `OneLineExplainer.kt` — Grounded slot-filled 1-line reason synthesizer (`<= 115 chars`, zero hallucination).
- `HybridScamDetector.kt` — Fuses Tier 1 + Tier 2 + Escalation Convergence + bounded Acoustic Stress (`0.0..0.12`) + Benign Damping.
- Unit tests: `Tier1FuzzyMatcherTest.kt` (2 tests) & `HybridScamDetectorTest.kt` (8 tests covering TC1–TC7 + session reset & `< 150 ms` latency).

---

## Verified Build & Test Environment Notes

- **JAVA_HOME**: `/opt/homebrew/Cellar/openjdk@17/17.0.21.0.2/libexec/openjdk.jdk/Contents/Home`
- **GRADLE_USER_HOME**: `/tmp/gradle-home`
- **Offline Build & Test Command** (`BypassSandbox: true` required for Gradle single-use daemon localhost socket):
  ```bash
  export JAVA_HOME=/opt/homebrew/Cellar/openjdk@17/17.0.21.0.2/libexec/openjdk.jdk/Contents/Home
  export GRADLE_USER_HOME=/tmp/gradle-home
  cd android && ./gradlew --offline --no-daemon :core-audio:testDebugUnitTest :core-asr:testDebugUnitTest :core-scam:testDebugUnitTest :app:assembleDebug
  ```

---

## Exact Next Step (Phase 4 Resume Pointer)

Start **Phase 4 (Hour 9–11) — Intervention Overlay UI, Latency HUD & Zero-Internet Hardening** in `android/benchmark-harness/` and `android/app/`:
1. Implement `android/benchmark-harness/`:
   - `DemoScenarioRepository.kt` (parses `assets/demo_audio/demo_scenarios.json` into `DemoScenario` list)
   - `LatencyTracker.kt` (captures monotonic `triggerSpokenAtNanos` → `alertRenderedAtNanos` and computes `latencyMs` & `< 3000 ms` SLA status).
2. Implement `android/app/` Service & Engine Orchestration:
   - `ShieldOrchestrator.kt` — Wires `AudioFrameSource` (`LiveMicAudioSource` or `DeterministicWavAudioSource`) → `VadSegmenter` (`SileroVadProcessor` with `EnergyZcrVadProcessor` fallback) → `AsrPipelineCoordinator` (`SherpaOnnxAsrEngine` with `ScriptedDemoAsrEngine` demo option) → `HybridScamDetector` (`OnnxTier2Scorer` with `CalibratedWeightsTier2Scorer` fallback) → `StateFlow<ShieldUiState>`.
   - `CallShieldForegroundService.kt` — Sticky `FOREGROUND_SERVICE_TYPE_MICROPHONE` service + `PowerManager.OnThermalStatusChangedListener` (API 29+) + `TelephonyCallback`/`PhoneStateListener` auto-wipe on `CALL_STATE_IDLE`.
   - `ScamAlertOverlayManager.kt` — `SYSTEM_ALERT_WINDOW` Compose/View top warning banner + `NotificationCompat` High-Priority Heads-Up fallback + distinct `VibrationEffect` haptic alert.
3. Build Jetpack Compose UI (`MainActivity.kt` / `ShieldDashboardScreen.kt`):
   - Live Shield toggle + Mode switcher (**Live Speakerphone Mode** vs **Deterministic Stage Demo Mode** with all 6 scenarios).
   - Live Hinglish transcript feed with highlighted trigger chips, 3-stage Tactic Escalation indicator, acoustic stress bar, 1-line warning banner, and live `ms` Latency Stopwatch HUD.
   - Zero-Cloud Privacy Verification badge (runtime manifest/permission check proving `INTERNET` is absent).
4. Verify full multi-module unit tests + `:app:assembleDebug` + `aapt2 dump permissions`, update `docs/PLAN.md` + `HANDOFF.md`, and commit & push.
