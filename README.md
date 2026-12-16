# Live Scam-Call Shield (PS1)

> **100% On-Device, Zero-Cloud Real-Time Fraud Shield for Android**  
> Detects Indian social-engineering phone scams in mixed Hindi–English (**Hinglish**) in **< 3 seconds**, explains *why* in a **single plain line**, and physically guarantees **zero cloud upload** by omitting all Android internet permissions.

---

## Table of Contents

1. [Problem Statement (PS1)](#1-problem-statement-ps1)
2. [Our Solution](#2-our-solution)
3. [Uniqueness & Innovation](#3-uniqueness--innovation)
4. [System Architecture & Core Pipelines](#4-system-architecture--core-pipelines)
5. [Technologies Used](#5-technologies-used)
6. [Setup Guide for Non-Techies (Phone Users)](#6-setup-guide-for-non-techies-phone-users)
7. [Developer Setup, Build & Test Verification](#7-developer-setup-build--test-verification)
8. [Final `.apk` Deliverable & Privacy Proof](#8-final-apk-deliverable--privacy-proof)

---

## 1. Problem Statement (PS1)

Phone fraud is one of the fastest-growing threats in India. Callers impersonate banks (SBI/HDFC/ICICI), couriers (FedEx/DHL), telecom authorities (TRAI), or police/CBI, inducing panic (*"your account will be blocked"*, *"your parcel has drugs"*, *"digital arrest warrant"*) to coerce victims into sharing **OTPs / UPI PINs**, installing **screen-sharing apps** (`AnyDesk`, `TeamViewer`), or transferring money.

Blocking known spam numbers fails because scammers rotate numbers daily. The only moment to stop the fraud is **during the live call itself**, before the victim acts—under strict real-world constraints:
- **On-device Hinglish speech-to-text** handling background noise and mid-sentence Hindi–English switching.
- **Scam sign detection** (false urgency, OTP/PIN/screen-share requests, threats, authority impersonation).
- **< 3 second alert latency** from when the scam sign is spoken.
- **One-line explainability** telling the user *why* the warning appeared.
- **Absolute zero-cloud privacy**—all call audio and text stay strictly on the phone.

Full specification: [`ps1_live_scam_call_shield.txt`](ps1_live_scam_call_shield.txt)

---

## 2. Our Solution

**Live Scam-Call Shield** is a native Kotlin + Jetpack Compose Android application that continuously listens during a call (or runs deterministic stage demo tracks), converts Hinglish audio into canonical tokens on the phone, tracks fraud escalation across turns, and pops up an unmistakable floating red warning banner with a one-line explanation in under 3 seconds.

### How It Works in Practice
1. **Before or during a suspicious call**, the user taps **Activate Live Call Shield** (routes call audio cleanly to speakerphone with hardware echo cancellation & noise suppression) — or runs any of the **6 built-in spoken Demo Calls** (`Bank KYC/OTP`, `FedEx Drugs`, `Digital Arrest`, `AnyDesk Fraud`, `Normal Bank EMI`, `Normal Friend Call`).
2. **Silero VAD v5** filters silence and streams active speech micro-chunks every `~416 ms` so detection never waits for the scammer to pause.
3. **On-device Whisper Tiny INT8** (`sherpa-onnx`) transcribes Hinglish speech locally, and `HinglishNormalizer` unifies Devanagari (`ओटीपी`), Romanized Hindi, and phonetic drift (`"oh tee pee"`, `"any desk"`, `"see bee eye"`).
4. **Hybrid Scam Engine** fuses deterministic fraud rules, fuzzy matching, a calibrated 4-head ONNX intent classifier, acoustic urgency cues, and a 3-stage Tactic State Machine to raise a floating alert + haptic pulse + 1-line explanation—while keeping legitimate bank reminders and friend calls completely silent (`0` false positives).
5. **On call end or "Stop & Wipe"**, circular audio buffers and in-memory transcripts are immediately zeroed out.

---

## 3. Uniqueness & Innovation

1. **3-Stage Conversational Tactic State Machine (Near-Zero False Positives)**  
   Instead of panicking on isolated words like *"bank"* or *"OTP"*, the engine tracks the Indian fraud escalation arc across a 45-second decaying context window:
   - **`S1` Authority Claim** (*"SBI KYC desk"*, *"CBI officer"*, *"FedEx"*)
   - **`S2` Panic / Coercion** (*"account block in 2 hours"*, *"drugs in parcel"*, *"digital arrest"*)
   - **`S3` Exploit Hook** (*"tell me OTP"*, *"install AnyDesk"*, *"UPI PIN"*)  
   Combined with **defensive bank-advisory guards** (`"bank kabhi bhi OTP nahi maangta"`, `"never share OTP"`) and **doorstep delivery guards**, a real bank EMI reminder stays `SAFE` while real scams trigger immediately.
2. **OS-Enforced Zero-Cloud Guarantee (`0 NET PERMS`)**  
   `android.permission.INTERNET` and `ACCESS_NETWORK_STATE` are **completely absent** from the APK manifest—not just "unused", but physically blocked by the Android OS. A built-in `ZeroCloudAuditor` verifies this live in the app header.
3. **Streaming Rolling-Clause Window + Overlap Deduper**  
   Multi-word fraud triggers like `"digital arrest"` or `"arrest warrant"` are detected seamlessly even when streaming ASR emits one or two words per chunk.
4. **Dual-Mode Audio Ingestion (Hardware-Resilient Architecture)**  
   Because Android 10+ restricts raw `VOICE_CALL` tapping for third-party apps, the exact same 16 kHz PCM pipeline supports **Live Speakerphone Capture** (`AudioRecord` + AEC/NS) and **Deterministic Spoken WAV Injection** (Indian-English `Rishi` TTS tracks with monotonic nanosecond trigger markers).
5. **Bounded Acoustic Stress Fusion (`0.00 – 0.12`)**  
   Lightweight PCM RMS energy spikes and burst cadence boost risk *only* when semantic scam cues already exist—preventing loud normal conversations from causing false alarms.
6. **Live Stage SLA Stopwatch HUD**  
   Measures exact monotonic nanosecond latency (`t_trigger_spoken → t_alert_rendered`) live on screen and logs pass/fail against the `< 3000 ms` SLA.

---

## 4. System Architecture & Core Pipelines

```text
+-------------------------------------------------------------------------+
| UI Layer (Jetpack Compose HUD + SYSTEM_ALERT_WINDOW Overlay Banner)     |
+-----------------------------------+-------------------------------------+
                                    ^  StateFlow<ShieldUiState> (Ephemeral)
+-----------------------------------+-------------------------------------+
| CallShieldForegroundService (microphone | 0 INTERNET perms | Thermal)   |
|  - PowerManager Thermal Guard (API 29+)                                 |
|  - Zero-Retention Ephemeral RAM Store (wiped on Stop / Call Idle)       |
+--------+--------------------------+---------------------------+---------+
         |                          |                           |
         v                          v                           v
+-----------------+      +--------------------+      +--------------------+
| :core-audio     | ---> | :core-asr          | ---> | :core-scam         |
| LiveMic / WAV   | PCM  | sherpa-onnx AAR    | Text | Tier1 Fuzzy +      |
| Silero VAD v5   | Flow | Whisper Tiny INT8  | Flow | Tier2 ONNX Intent  |
| PcmRingBuffer   |      | HinglishNormalizer |      | TacticStateMachine |
| AcousticStress  |      | OverlapDeduper     |      | OneLineExplainer   |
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

### The 4 Core Pipelines
1. **Pipeline 1 — Audio Capture, Denoising & VAD (`:core-audio`)**: `16 kHz` 16-bit mono PCM (`512`-sample / `32 ms` frames), hardware `AcousticEchoCanceler` + `NoiseSuppressor`, `10 s` zero-retention `PcmRingBuffer`, **Silero VAD v5** (`192 ms` pre-roll, `416 ms` rolling chunk stride, `320 ms` hangover), and `AcousticStressExtractor`.
2. **Pipeline 2 — Streaming Hinglish ASR & Normalization (`:core-asr`)**: `SherpaOnnxAsrEngine` (bounded 2-thread inference) → `HinglishNormalizer` (Devanagari Unicode `U+0900–U+097F` transliteration + acronym canonicalization) → `TranscriptOverlapDeduper` (boundary token merge + thermal partial-stride shedding).
3. **Pipeline 3 — Hybrid Scam Detection & 1-Line Explainer (`:core-scam`)**: Rolling 14-token clause window → `Tier1FuzzyMatcher` (Jaro-Winkler + defensive guards) + `OnnxTier2Scorer` (`Gemm + Sigmoid` ONNX intent classifier) → `TacticStateMachine` → `OneLineExplainer` (`<= 115` chars).
4. **Pipeline 4 — Intervention UI & Telemetry (`:app` + `:benchmark-harness`)**: `CallShieldForegroundService` + `ScamAlertOverlayManager` (`SYSTEM_ALERT_WINDOW` + Heads-Up Notification fallback + haptic/tone) + `LatencyTracker` + Jetpack Compose HUD.

### Repository Layout
```text
kaya-ps1-/
├── ps1_live_scam_call_shield.txt       # Problem statement
├── README.md                           # This guide
├── HANDOFF.md                          # Live build/test/checkpoint status
├── docs/
│   ├── PLAN.md                         # Master architecture & 12-hour phased plan
│   └── DEMO_SCRIPT.md                  # 3-minute hackathon stage choreography
├── android/
│   ├── app/                            # Compose UI, Service, Overlay, Manifest, Assets
│   ├── core-audio/                     # LiveMic, WAV Harness, Silero VAD, RingBuffer
│   ├── core-asr/                       # sherpa-onnx Whisper ASR, HinglishNormalizer, Deduper
│   ├── core-scam/                      # Tier 1 Fuzzy, Tier 2 ONNX, State Machine, Explainer
│   ├── benchmark-harness/              # Scenario catalog & monotonic SLA LatencyTracker
│   └── thirdparty-sherpa/              # Gradle wrapper for static-link sherpa-onnx AAR
├── models/                             # Silero VAD v5 ONNX model
└── tools/
    ├── fetch_models.sh                 # Downloads sherpa-onnx AAR & Whisper Tiny INT8
    ├── demo-audio-generator/           # Renders spoken/synthetic 16kHz demo WAVs + manifest
    └── scam-model-trainer/             # Pure-Python trainer & ONNX IR v7 exporter
```

---

## 5. Technologies Used

| Layer | Technology | Purpose |
| :--- | :--- | :--- |
| **Language & UI** | Kotlin `2.0.21`, Jetpack Compose (`BOM 2024.10.01`), Material 3 | Reactive dark-mode Security HUD & 3-stage escalation UI |
| **Android Platform** | `compileSdk 35`, `minSdk 26`, `ForegroundService`, `SYSTEM_ALERT_WINDOW` | Persistent microphone shield & floating over-call warnings |
| **Voice Activity Detection** | **Silero VAD v5** (`silero_vad.onnx`, `2.1 MB`) via `onnxruntime-android 1.20.0` | Accurate speech onset/hangover gating on 32 ms PCM frames |
| **Hardware Audio Effects** | `AudioRecord` (`VOICE_RECOGNITION`), `AcousticEchoCanceler`, `NoiseSuppressor` | Clean acoustic capture during speakerphone calls |
| **On-Device Hinglish ASR** | **`sherpa-onnx` (`v2.0.4`, static-link ORT)** + **Whisper Tiny INT8** | Offline multilingual Hindi/English speech-to-text |
| **Intent Classification** | Custom **ONNX IR v7 / Opset 13** 4-head classifier (`scam_intent_v1.onnx`, `16 KB`) | Sub-5 ms scoring of impersonation, panic, exploit, and benign context |
| **Build & Tooling** | Gradle `8.11.1`, AGP `8.7.3`, JDK `17`, Python 3 (`train_and_export_onnx.py`) | Reproducible offline multi-module Android build & model export |

---

## 6. Setup Guide for Non-Techies (Phone Users)

You do **not** need an internet connection, an account, or any technical background to test the app on an Android phone (Android 8.0 or newer).

### Step 1: Copy & Install the App (`.apk`)
1. Copy the built `.apk` file from your computer to your Android phone (via USB cable, Nearby Share, or Google Drive):  
   `android/app/build/outputs/apk/debug/app-debug.apk`
2. On your Android phone, tap the `.apk` file in your **Files** app.
3. If Android asks *"Allow installing unknown apps from Files?"*, tap **Settings → Allow from this source**, go back, and tap **Install**.

*(If a developer is installing via USB cable, run: `adb install -r android/app/build/outputs/apk/debug/app-debug.apk`)*

### Step 2: Grant 3 Simple Permissions (Once)
Open **Live Scam-Call Shield**. At the top of the screen, tap each button shown in the yellow box:
1. **Grant Mic** → Choose **While using the app** (lets the phone hear speakerphone audio locally).
2. **Allow Overlay** → Turn ON **Live Scam-Call Shield** (lets the red warning banner pop up on top of a phone call).
3. **Allow Alerts** → Tap **Allow** (lets Android show backup warning alerts).

### Step 3: Prove It Works 100% Offline
1. Turn **Airplane Mode ON** (disconnects Wi-Fi & mobile data completely).
2. Notice the green **`0 NET PERMS`** lock badge at the top right — this app is physically blocked from using the internet.

### Step 4: Try a Demo Call (Takes 10 Seconds)
1. Stay on the **Demo Calls (Test)** tab.
2. Tap **Bank KYC / OTP Scam (Hinglish)** and tap **Play & Test Selected Call**.
3. You will hear the spoken call, see the live Hinglish text appear, and within **< 3 seconds** of the OTP demand, a **red warning card** will pop up explaining:  
   *"Impersonates Bank KYC Desk & pressures OTP / PIN request under account-block threat."*
4. Next, tap **Normal Bank EMI Reminder** and tap **Play & Test Selected Call** — **no warning appears** (`SHIELD ACTIVE — SAFE`).

### Step 5: Use During a Real Call
1. Switch to the **Live Call Shield** tab.
2. Put your phone call on **Speakerphone** and tap **Activate Live Call Shield**.
3. When the call finishes, tap **Stop & Wipe Live Shield** — everything in memory is erased instantly.

---

## 7. Developer Setup, Build & Test Verification

### Prerequisites
- JDK 17 (`openjdk@17`)
- Android SDK (`platforms/android-35`, `build-tools/35.0.0`)

### Fetch Upstream Models & Build
```bash
# 1. Stage sherpa-onnx static-link AAR & Whisper Tiny INT8 ONNX weights (if fresh clone)
./tools/fetch_models.sh

# 2. (Optional) Regenerate spoken Indian-English WAVs on macOS
USE_MACOS_SAY=1 python3 tools/demo-audio-generator/generate_demo_wavs.py

# 3. Run all unit & end-to-end integration tests + build APK
cd android
./gradlew testDebugUnitTest :app:assembleDebug
```

### Verified Test Suite (`27 / 27` Passing, `0` Warnings, `0` Failures)
| Module | Test Suite | Count | Verified Coverage |
| :--- | :--- | :---: | :--- |
| `:core-audio` | `PcmRingBufferTest`, `WavParserAndDeterministicSourceTest`, `VadSegmenterAndStressTest` | **7 / 7** | Circular buffer wrap & wipe, WAV parsing, trigger markers, rolling VAD chunks, acoustic stress |
| `:core-asr` | `HinglishNormalizerTest`, `TranscriptOverlapDeduperTest`, `ScriptedDemoAsrAndCoordinatorTest` | **7 / 7** | Devanagari→Roman, phonetic drift (`oh tee pee`→`otp`), overlap merging, thermal stride shedding |
| `:core-scam` | `HybridScamDetectorTest`, `Tier1FuzzyMatcherTest` | **11 / 11** | Bank OTP, Courier Drugs, Digital Arrest, AnyDesk, Normal Bank EMI (`SAFE`), Friend Call (`SAFE`), Doorstep Delivery (`SAFE`), streaming word-by-word clause, `< 150 ms` Tier1+2 latency |
| `:benchmark-harness` | `DemoScenarioRepositoryAndLatencyTrackerTest` | **1 / 1** | Full end-to-end 6-WAV pipeline (`core-audio → core-asr → core-scam → LatencyTracker`), all 4 scam tracks `< 3000 ms` SLA |
| `:app` | `PrivacyManifestGuardTest` | **1 / 1** | Automated guard asserting zero `INTERNET` / `ACCESS_NETWORK_STATE` and `allowBackup="false"` |

---

## 8. Final `.apk` Deliverable & Privacy Proof

- **Final Built APK Path**: `android/app/build/outputs/apk/debug/app-debug.apk`
- **APK Size**: `190 MB` (bundles `libsherpa-onnx-jni.so`, `libonnxruntime.so`, Silero VAD v5, Whisper Tiny INT8, `scam_intent_v1.onnx`, ontology rules, and 6 spoken demo WAV tracks — ready for offline sideloading with zero downloads at runtime)
- **APK SHA-256**: `44616362e39e431bebfa7c4179eef7c68bf0f8a3d53df92633aabacf63b9850e`
- **Verified `aapt2 dump permissions` Output**:
  - `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `SYSTEM_ALERT_WINDOW`, `VIBRATE`
  - **`android.permission.INTERNET`: NOT PRESENT**
  - **`android.permission.ACCESS_NETWORK_STATE`: NOT PRESENT**
