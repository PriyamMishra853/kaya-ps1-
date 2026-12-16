# Live Scam-Call Shield (PS1)

**100% On-Device, Zero-Cloud Android Fraud Shield** that listens to live calls (or deterministic stage demo tracks), transcribes mixed Hindi–English (**Hinglish**) speech locally, detects social-engineering scam escalation in **< 3 seconds**, and surfaces a floating warning with a **one-line explanation**.

> Problem Statement: [`ps1_live_scam_call_shield.txt`](ps1_live_scam_call_shield.txt)  
> Architecture & 12-Hour Build Plan: [`docs/PLAN.md`](docs/PLAN.md)  
> Stage Demo Script: [`docs/DEMO_SCRIPT.md`](docs/DEMO_SCRIPT.md)

---

## Core Guarantees

- **Zero-Internet OS-Level Privacy**: `android.permission.INTERNET` and `ACCESS_NETWORK_STATE` are completely omitted from [`AndroidManifest.xml`](android/app/src/main/AndroidManifest.xml) (`allowBackup="false"`). Audio and transcripts stay in ephemeral circular RAM buffers wiped on stop/call-end.
- **Live On-Device Hinglish ASR**: Dual-mode audio ingestion (`LiveMicAudioSource` speakerphone + `DeterministicWavAudioSource`) → **Silero VAD v5** (ONNX) → **Whisper Tiny INT8** via `sherpa-onnx` (`static-link-onnxruntime`) → Devanagari-to-Roman `HinglishNormalizer` + `TranscriptOverlapDeduper`.
- **Multi-Tier Hybrid Scam Engine**:
  - **Tier 1 (`< 10 ms`)**: Canonical & Jaro-Winkler fuzzy Hinglish ontology matcher (`scam_ontology_v1.json`) with defensive bank-advisory OTP guards (`"bank kabhi bhi OTP nahi maangta"`) and doorstep-delivery guards.
  - **Tier 2 (`< 15 ms`)**: Calibrated 4-head 1024-dim hashed n-gram ONNX classifier (`scam_intent_v1.onnx`) scoring `impersonation`, `panic_coercion`, `exploit_hook`, and `benign_advisory`.
  - **Tactic State Machine**: 45-second exponentially decayed context window tracking `S0_NEUTRAL` → `S1_IMPERSONATION` → `S2_PANIC_COERCION` → `S3_EXPLOIT_HOOK`, fused with bounded PCM acoustic stress (`0.0..0.12`).
- **One-Line Explainability & `< 3s` Alert Overlay**: Grounded slot-filled explanation (`<= 115` chars) rendered via `SYSTEM_ALERT_WINDOW` (or High-Priority Heads-Up fallback) alongside a live monotonic nanosecond SLA stopwatch (`LatencyTracker`).

---

## Architecture

```text
+-------------------------------------------------------------------------+
| UI Layer (Jetpack Compose HUD + SYSTEM_ALERT_WINDOW Overlay Banner)     |
+-----------------------------------+-------------------------------------+
                                    ^  StateFlow<ShieldUiState> (Ephemeral)
+-----------------------------------+-------------------------------------+
| CallShieldForegroundService (microphone | 0 INTERNET perms | Thermal)   |
+--------+--------------------------+---------------------------+---------+
         |                          |                           |
         v                          v                           v
+-----------------+      +--------------------+      +--------------------+
| :core-audio     | ---> | :core-asr          | ---> | :core-scam         |
| LiveMic / WAV   | PCM  | sherpa-onnx AAR    | Text | Tier1 Fuzzy +      |
| Silero VAD v5   |      | HinglishNormalizer |      | Tier2 ONNX Intent  |
| AcousticStress  |      | OverlapDeduper     |      | TacticStateMachine |
+-----------------+      +--------------------+      +--------------------+
                                    |                           |
                                    +-------------+-------------+
                                                  v
                                    +---------------------------+
                                    | :benchmark-harness        |
                                    | DemoScenarioRepository    |
                                    | LatencyTracker (<3s SLA)  |
                                    +---------------------------+
```

---

## Repository Structure

```text
kaya-ps1-/
├── ps1_live_scam_call_shield.txt       # Problem specification
├── HANDOFF.md                          # Phase handoff & exact resume state
├── docs/
│   ├── PLAN.md                         # Master architecture & 12-hour phased plan
│   └── DEMO_SCRIPT.md                  # Stage demo choreography & verification guide
├── android/                            # Native Android Kotlin + Jetpack Compose project
│   ├── app/                            # ForegroundService, OverlayManager, ZeroCloudAuditor, Compose HUD
│   ├── core-audio/                     # Dual-mode AudioFrameSource, PcmRingBuffer, Silero VAD, AcousticStress
│   ├── core-asr/                       # SherpaOnnxAsrEngine, HinglishNormalizer, TranscriptOverlapDeduper
│   ├── core-scam/                      # Tier1FuzzyMatcher, OnnxTier2Scorer, TacticStateMachine, OneLineExplainer
│   ├── benchmark-harness/              # DemoScenarioRepository & monotonic LatencyTracker
│   └── thirdparty-sherpa/              # Gradle wrapper for static-link sherpa-onnx AAR
├── models/                             # Staged Silero VAD ONNX model
└── tools/
    ├── fetch_models.sh                 # Downloads upstream sherpa-onnx AAR & Whisper Tiny INT8 weights
    ├── demo-audio-generator/           # Generates deterministic 16kHz PCM WAV tracks + demo_scenarios.json
    └── scam-model-trainer/             # Pure-Python trainer & ONNX IR v7 exporter for scam_intent_v1.onnx
```

---

## Build, Test & Verify

### 1. Stage Upstream Binary Assets (on fresh clone)
```bash
./tools/fetch_models.sh
```

### 2. Run All Unit & Integration Tests + Build APK
```bash
cd android
./gradlew testDebugUnitTest :app:assembleDebug
```

### 3. Verify Zero-Cloud Permission Guarantee
```bash
$ANDROID_HOME/build-tools/35.0.0/aapt2 dump permissions \
  android/app/build/outputs/apk/debug/app-debug.apk
```
Expected output: **no `android.permission.INTERNET` and no `android.permission.ACCESS_NETWORK_STATE`**.

### 4. Install on Android Device (Android 8.0+ / API 26+)
```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```
