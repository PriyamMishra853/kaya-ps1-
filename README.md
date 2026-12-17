<div align="center">

# Live Scam-Call Shield (PS1)

**100% On-Device, Zero-Cloud Real-Time Phone Scam Defense for Android**  
Detects Indian Hinglish fraud calls in **< 3 seconds**, explains *why* in **one clear line**, and physically blocks cloud uploads by requesting **zero internet permissions**.

<br/>

[![Download Android APK v4.2.0](https://img.shields.io/badge/Download_Android_APK-v4.2.0_Release_156MB-10B981?style=for-the-badge&logo=android&logoColor=white)](https://github.com/PriyamMishra853/kaya-ps1-/releases/download/v4.2.0/LiveScamCallShield-v4.2.0.apk) [![Open GitHub Releases](https://img.shields.io/badge/GitHub_Releases-v4.2.0-1D4ED8?style=for-the-badge&logo=github&logoColor=white)](https://github.com/PriyamMishra853/kaya-ps1-/releases/tag/v4.2.0)

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B_API_26%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#8-final-apk-deliverable--privacy-proof)
[![Zero Cloud](https://img.shields.io/badge/Privacy-0_Internet_Permissions-059669?style=flat-square&logo=lock&logoColor=white)](#8-final-apk-deliverable--privacy-proof)
[![Transformer ONNX](https://img.shields.io/badge/Transformer-6L_384d_INT8_12.94MB-6366F1?style=flat-square)](#on-device-transformer-architecture-pipeline-3)
[![Latency SLA](https://img.shields.io/badge/Alert_Latency-%3C_3000ms_SLA-2563EB?style=flat-square)](#4-system-architecture--core-pipelines)
[![Tests](https://img.shields.io/badge/Tests-45%2F45_Passing-10B981?style=flat-square)](#7-developer-setup-build--test-verification)

**[Direct `.apk` Download (`LiveScamCallShield-v4.2.0.apk` · 156 MB Release Build)](https://github.com/PriyamMishra853/kaya-ps1-/releases/download/v4.2.0/LiveScamCallShield-v4.2.0.apk)** · **[Release Page (`v4.2.0`)](https://github.com/PriyamMishra853/kaya-ps1-/releases/tag/v4.2.0)** · **[Latest Release Link](https://github.com/PriyamMishra853/kaya-ps1-/releases/latest/download/LiveScamCallShield-v4.2.0.apk)**

</div>

---

## Table of Contents

1. [Problem Statement (PS1)](#1-problem-statement-ps1)
2. [Why Existing Blockers Fail vs. Our Solution](#2-why-existing-blockers-fail-vs-our-solution)
3. [Uniqueness & Innovation](#3-uniqueness--innovation)
4. [System Architecture & Core Pipelines](#4-system-architecture--core-pipelines)
5. [Technologies Used](#5-technologies-used)
6. [Setup Guide for Non-Techies (Phone Users)](#6-setup-guide-for-non-techies-phone-users)
7. [Developer Setup, Build & Test Verification](#7-developer-setup-build--test-verification)
8. [Final `.apk` Deliverable & Privacy Proof](#8-final-apk-deliverable--privacy-proof)

---

## 1. Problem Statement (PS1)

Phone fraud is one of the fastest-growing threats in India. Scammers impersonate banks (SBI/HDFC/ICICI), couriers (FedEx/DHL), telecom regulators (TRAI), or law enforcement (CBI/Police), creating artificial panic (*"your account will be blocked"*, *"drugs found in your parcel"*, *"digital arrest warrant"*) to push victims into sharing **OTPs / UPI PINs**, installing **screen-sharing apps** (`AnyDesk`, `TeamViewer`), or transferring money.

Because scammers rotate SIMs and numbers daily, **post-facto spam number blocking arrives too late**. The only moment to stop the fraud is **during the live call itself**, under five strict constraints:
- **On-device Hinglish speech-to-text** handling noisy calls and mid-sentence Hindi–English switching.
- **Real-time scam sign detection** (false urgency, OTP/PIN/screen-share asks, threats, authority impersonation).
- **< 3 second warning latency** measured from when the scam cue is spoken.
- **One-line explanation** stating clearly *why* the warning appeared.
- **Zero cloud upload**—no call audio or transcript ever leaves the phone.

Full specification: [`ps1_live_scam_call_shield.txt`](ps1_live_scam_call_shield.txt) · Stage Demo Script: [`docs/DEMO_SCRIPT.md`](docs/DEMO_SCRIPT.md)

---

## 2. Why Existing Blockers Fail vs. Our Solution

| Capability | Caller ID / Spam Lists | Cloud Call Analyzers | **Live Scam-Call Shield (Ours)** |
| :--- | :--- | :--- | :--- |
| **Stops brand-new scam numbers** | No (waits for reports) | Yes | **Yes (analyzes live speech intent)** |
| **Handles mixed Hinglish speech** | N/A | Often English-only | **Yes (Whisper Tiny INT8 + Hinglish Normalizer)** |
| **100% private (no server upload)** | Metadata shared | Uploads audio/text | **Yes (`0` internet permissions in APK)** |
| **Explains *why* in one line** | Generic "Spam" label | Often opaque | **Yes (grounded tactic + trigger reason)** |
| **Avoids normal bank reminder false alarms** | Often blocks real banks | High false positives | **Yes (3-stage Tactic Graph + advisory guard)** |

### How It Works During a Call
1. **Capture & Voice Gating**: During a live mic/speakerphone session, built-in spoken Demo Calls, or an **uploaded voice recording** (`.wav`/`.mp3`/`.m4a` decoded strictly in RAM), **Silero VAD v5** isolates speech and evaluates rolling ~`1.44s`–`2.0s` context windows, breaking paragraphs cleanly at natural pauses (`576 ms` hangover).
2. **Local Hinglish / Hindi / Auto Transcription**: **Whisper Tiny INT8** (`sherpa-onnx`) transcribes **`Hinglish (EN)`**, **`Hindi`**, or **`Auto`** speech locally, while `HinglishNormalizer` unifies Devanagari (`पुलिस`, `ओटीपी`, `अकाउंट`), Romanized Hindi, and phonetic drift (`"oh tee pee"`, `"any desk"`, `"see bee eye"`).
3. **Hybrid Scoring & Story Escalation**: Tier 1 fuzzy matching + Tier 2 INT8 Transformer + a 3-stage Tactic State Machine evaluate multi-turn context across the conversation (not isolated words), keeping `"hello"` and `"5000 cash"` strictly `SAFE` while catching real scams with low false negatives.
4. **Instant On-Screen Warning**: Within `< 3 seconds`, a floating red `SYSTEM_ALERT_WINDOW` banner (plus vibration & alert tone) explains the threat in one distinct line per scam category while logging the exact millisecond SLA.

---

## 3. Uniqueness & Innovation

1. **3-Stage Conversational Tactic State Machine**  
   Tracks the real Indian fraud arc across a decaying 45-second window:  
   **`S1` Authority Claim** (*SBI KYC, CBI, TRAI, FedEx*) → **`S2` Panic / Coercion** (*account block, drugs, digital arrest*) → **`S3` Exploit Hook** (*OTP, UPI PIN, AnyDesk*).  
   Combined with **anti-fraud advisory guards** (*"bank kabhi bhi OTP nahi maangta"*) and **doorstep delivery guards**, legitimate bank EMI reminders stay **`SAFE`** with zero false warnings.
2. **OS-Level Zero-Cloud Lock (`0 NET PERMS`)**  
   `android.permission.INTERNET` and `ACCESS_NETWORK_STATE` are omitted from [`AndroidManifest.xml`](android/app/src/main/AndroidManifest.xml), verified both at test time (`PrivacyManifestGuardTest`) and live inside the app (`ZeroCloudAuditor`).
3. **Streaming Rolling-Clause Window + Overlap Deduper**  
   Detects multi-word threats like `"digital arrest"` or `"arrest warrant"` cleanly even when streaming ASR emits one or two tokens per chunk.
4. **Tri-Mode Offline Audio Ingestion (Live Mic · Call Simulator · Local Audio Upload)**  
   Runs the identical `16 kHz` PCM → Silero VAD → Whisper Tiny INT8 → Transformer pipeline over **Live Microphone / Two-Phone Speakerphone**, **8 Built-in Spoken Demo Scenarios + Interactive Caller Line Tester**, and **Local Voice File Upload** (`.wav`, `.mp3`, `.m4a`, `.aac`, `.ogg` decoded strictly in volatile RAM via `MediaExtractor`/`MediaCodec` + `PcmResampler` with zero disk writes).
5. **Bounded Acoustic Urgency Fusion (`0.00 – 0.12`)**  
   Extracts lightweight PCM RMS energy spikes and burst cadence to boost confidence on aggressive calls without ever triggering on loud friendly speech alone.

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
1. **Pipeline 1 — Audio Capture, Resampling & VAD (`:core-audio`)**: `16 kHz` 16-bit mono PCM (`512`-sample / `32 ms` frames), `LiveMicAudioSource` (`VOICE_COMM`/`CAMCORDER`/`MIC` auto-probe, `AEC = OFF`, `AudioRecordingCallback`), `UriAudioDecoder` + `PcmResampler` (RAM-only local recording decode), `10 s` zero-retention `PcmRingBuffer`, **Silero VAD v5** (`320 ms` pre-roll, `1440 ms` rolling stride for ~2s evaluation cycles, `576 ms` natural pause break, `4.0 s` max context window), and `AcousticStressExtractor`.
2. **Pipeline 2 — Multi-Language ASR & Normalization (`:core-asr`)**: Race-free `SherpaOnnxAsrEngine` (supporting `Hinglish (EN)`, `Hindi`, and `Auto` with synchronized JNI lifecycle) → `HinglishNormalizer` (Devanagari Unicode `U+0900–U+097F` transliteration + acronym canonicalization) → `TranscriptOverlapDeduper` (boundary merge + thermal partial-stride shedding).
3. **Pipeline 3 — Hybrid Scam Detection & Transformer Classifier (`:core-scam`)**: Rolling 28-token clause + 3-turn context window → `Tier1FuzzyMatcher` (Jaro-Winkler `0.93` + defensive/doorstep/casual-money guards) + `TransformerOnnxTier2Scorer` (distilled 6-layer INT8 Transformer + pure-Kotlin `WordPieceTokenizer`) → Greeting/Casual-Money/Story Convergence Gates → `TacticStateMachine` → `OneLineExplainer` (distinct 1-liners `<= 115` chars).
4. **Pipeline 4 — Continuous Transcript Box, Waveform & Offline Guardian (`:app` + `:benchmark-harness`)**: `CallShieldForegroundService` + `ScamAlertOverlayManager` (`SYSTEM_ALERT_WINDOW` + Heads-Up Notification + haptic/tone) + continuous pause-breaking **Live Transcript Box** + reactive 12-bar Low/Mid/High Pitch Waveform + skippable offline Guardian Mode + `LatencyTracker`.

### On-Device Transformer Architecture (Pipeline 3)

Instead of brittle keyword-only lists or cloud LLMs, scam intent detection runs a **custom distilled 6-layer Multi-Head Transformer Encoder** exported cleanly to Opset 17 `QInt8` ONNX (`12.94 MB`) and executed via `onnxruntime-android` in **`20.7 ms` mean CPU latency**:

```text
[CLS] latest_turn [SEP] rolling_2turn_context [SEP]   (max_len = 128)
        │
        ▼  Pure-Kotlin GreedyWordPieceTokenizer (< 1 ms, vocab = 3,990 Hinglish/English subwords)
  Token Embedding (3990 × 384) + Learned Positional Embedding (128 × 384) + LayerNorm
        │
        ▼  6× Pre-Norm Transformer Encoder Blocks (d_model = 384, n_heads = 6, d_ff = 1536, GELU)
  Dual Pooling: Concat([CLS] token vec, Masked Mean Pool vec) → Linear(768 → 384) + GELU + LN
        │
        ├──► Head 1: p_scam (float32[1, 1])               ── Calibrated scam score (T = 1.125)
        ├──► Head 2: stage_probs (float32[1, 3])          ── [S1 Authority, S2 Panic, S3 Exploit]
        └──► Head 3: scam_archetype_probs (float32[1, 8]) ── 8 Indian scam archetypes → 1-line reason
```

- **Why a Transformer + Hybrid Corroboration Works Better**:
  - **Dual `[CLS]` + Mean Pooling** over `[CLS] latest_turn [SEP] rolling_context [SEP]` captures cross-turn escalation (e.g., Turn 1 *"CBI officer"* + Turn 2 *"digital arrest"* + Turn 3 *"transfer deposit"*).
  - **Negation, Greeting & Casual-Money Immunity**: Attention weights understand protective advisories (*"bank kabhi bhi OTP nahi maangta"*), short greetings (`"hello"`, `"haan ji"` → `0.0007–0.0015` scam score), and casual cash/EMI talk (`"5000 cash"`, `"aapka emi due hai"` → `0.0010–0.0013` scam score), backed by deterministic Intent Convergence & Greeting/Casual-Money Gates in `HybridScamDetector`.
  - **Knowledge Distillation & Leakage-Free Splits**: Distilled from TF-IDF word (`1–3` gram) + character (`3–5` gram) logistic teachers over template-grouped deduplicated datasets (`StratifiedGroupKFold`), achieving **`97.73%` accuracy**, **`15/15` spoken scam recall**, and **`0/10` normal call false positives**.

### Repository Layout
```text
kaya-ps1-/
├── ps1_live_scam_call_shield.txt       # Problem statement
├── README.md                           # Project guide & one-click APK download
├── HANDOFF.md                          # Live build/test checkpoint status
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
    ├── demo-audio-generator/           # Renders spoken 16kHz demo WAVs + manifest
    └── scam-model-trainer/             # Leakage-free trainer, INT8 Transformer ONNX exporter & eval report
```

---

## 5. Technologies Used

| Layer | Technology | Purpose |
| :--- | :--- | :--- |
| **Language & UI** | Kotlin `2.0.21`, Jetpack Compose (`BOM 2024.10.01`), Material 3 | Clean light-mode UI, reactive Pitch Waveform & 3-stage escalation HUD |
| **Android Platform** | `compileSdk 35`, `minSdk 26`, `ForegroundService`, `SYSTEM_ALERT_WINDOW`, `TelephonyCallback` | Call-transition HAL re-bind, OS silence recovery & floating warnings |
| **Voice Activity Detection** | **Silero VAD v5** (`silero_vad.onnx`, `2.1 MB`) via `onnxruntime-android 1.20.0` | Accurate speech onset/hangover gating + anti-hallucination noise gate |
| **Hardware & Call Audio** | `AudioRecord` (`VOICE_COMM / CAMCORDER / MIC` auto-probe), `AEC = OFF`, `AudioRecordingCallback` | Captures speakerphone calls cleanly, detects OS mic lock & Bluetooth conflicts |
| **On-Device Hinglish ASR** | **`sherpa-onnx` (`v2.0.4`, static-link ORT)** + **Whisper Tiny INT8** | Offline multilingual Hindi/English speech-to-text |
| **Intent Classification** | Distilled **6-Layer Pre-Norm Transformer** (`d=384, H=6, d_ff=1536`, Dual CLS+Mean Pool, `QInt8` ONNX `12.94 MB`) + `WordPieceTokenizer` | `20.7 ms` mean CPU inference; **`97.73%` test accuracy**, `0` false alerts on normal/cash/EMI calls |
| **Build & Tooling** | Gradle `8.11.1`, AGP `8.7.3`, JDK `17`, Python 3 (`train_and_export.py`, `calibrate_and_eval.py`) | Reproducible offline multi-module Android build, distillation & INT8 quantization |

---

## 6. Setup Guide for Non-Techies (Phone Users)

No coding, account, or internet connection is needed to try the app on any **Android 8.0+ phone**.

### Step 1: Download & Install on Your Phone (Play Protect & Browser Guide)
1. Open this GitHub page on your Android phone and tap **[Download Android APK v4.2.0](https://github.com/PriyamMishra853/kaya-ps1-/releases/download/v4.2.0/LiveScamCallShield-v4.2.0.apk)** (or open [GitHub Releases](https://github.com/PriyamMishra853/kaya-ps1-/releases/tag/v4.2.0) and tap **`LiveScamCallShield-v4.2.0.apk`**).
2. **Important if updating**: If an older test/debug version of **Live Scam-Call Shield** is already installed on your phone, uninstall the old app first so Android does not show *"package appears to be invalid"* or a signature conflict.
3. If Chrome says *"File might be harmful"*, tap **Download anyway** (standard Chrome prompt for any `.apk` downloaded outside Google Play).
4. Open **Files** → **Downloads** → tap **`LiveScamCallShield-v4.2.0.apk`**.
   - If Android asks *"Allow installing unknown apps?"*, tap **Settings → Allow**, then go back.
   - If **Google Play Protect** shows *"Unrecognized app"* (standard for sideloaded APKs outside the Play Store), tap **More details → Install anyway**. *(v4.2.0 uses pure APK Signature Scheme v2+v3 with compressed native libraries and omits `BIND_ACCESSIBILITY_SERVICE`, `SEND_SMS`, `READ_SMS`, and `INTERNET` so Play Protect does not hard-block sideloading.)*

*(Developers with USB debugging can install directly via: `adb install -r android/app/build/outputs/apk/release/app-release.apk`)*

### Step 2: Allow 4 Permissions (One-Time)
Open **Live Scam-Call Shield**. In the top bar, tap:
1. **Grant Mic** → **While using the app** (lets the app hear speakerphone calls locally).
2. **Call State** → **Allow** (detects call transitions so speakerphone audio re-binds cleanly).
3. **Allow Overlay** → Switch ON **Live Scam-Call Shield** (lets the red warning banner pop up on top of a call).
4. **Allow Alerts** → **Allow** (backup warning notification).

### Step 3: Verify 100% Offline Privacy
Turn **Airplane Mode ON** on your phone. Look at the green **`0 NET PERMS`** lock badge at the top right — the app has zero internet permissions and keeps working completely offline.

### Step 4: Try the In-App Call Simulator & Upload Voice Audio
1. Switch to **Call Simulator** and pick your speech model (**`Hinglish (EN)`**, **`Hindi`**, or **`Auto`**).
2. Tap **Bank KYC / OTP Scam (Hinglish)** or **Electricity / BSES Disconnection Scam** → **Simulate Selected Call**.  
   Listen to the spoken call and watch the continuous **Live Transcript Box** update with pause breaks and trigger the red floating warning + one-line reason within **< 3 seconds** of the scam cue.
3. Next, tap **Normal Bank EMI Reminder** or **Normal Cash & Friend UPI Call (`5000 cash`)** → **Simulate Selected Call**.  
   Notice **no warning appears** (`SHIELD ACTIVE — SAFE`).
4. Or tap **Upload Voice Audio (.wav / .mp3 / .m4a)** to analyze any recorded phone call from your device strictly in RAM (nothing saved to disk), or type custom lines in the **Interactive Caller Line Tester**.

### Step 5: Test Live on Microphone
1. Switch to **Live Mic Shield** and tap **Activate Live Call Shield**.
2. Speak live as a normal caller (`"Hello"`, `"5000 cash chahiye"`) or scammer (`"SBI KYC account block OTP batao"`), or hold another phone on speakerphone nearby.
3. When done, tap **Stop & Wipe Live Shield** to clear all in-memory audio and text immediately.

---

## 7. Developer Setup, Build & Test Verification

### Prerequisites
- JDK 17 (`openjdk@17`)
- Android SDK (`platforms/android-35`, `build-tools/35.0.0`)

### Fetch Models, Build & Test
```bash
# 1. Stage sherpa-onnx AAR & Whisper Tiny INT8 ONNX weights (after cloning)
./tools/fetch_models.sh

# 2. (Optional) Regenerate spoken Indian-English WAVs on macOS
USE_MACOS_SAY=1 python3 tools/demo-audio-generator/generate_demo_wavs.py

# 3. Run all unit & integration tests + build signed Release APK
cd android
./gradlew testDebugUnitTest :app:assembleRelease
```

### Verified Test Matrix (`45 / 45` Passing, `0` Failures, `0` Skipped)
| Module | Test Suite | Result | Verified Coverage |
| :--- | :--- | :---: | :--- |
| `:core-audio` | `PcmRingBufferTest`, `WavParserAndDeterministicSourceTest`, `VadSegmenterAndStressTest`, `PcmResamplerTest` | **9 / 9** | Circular buffer wrap & wipe, WAV parsing, 48kHz stereo → 16kHz mono resampling, trigger markers, dead-mic/static noise gate, acoustic stress & pitch bands |
| `:core-asr` | `HinglishNormalizerTest`, `TranscriptOverlapDeduperTest`, `ScriptedDemoAsrAndCoordinatorTest` | **12 / 12** | Devanagari→Roman (`Hindi`/`Auto`), phonetic drift (`oh tee pee`→`otp`, contextual `omp`→`otp`), Whisper `*sad music*` & silence hallucination stripping, race-free `unbindAndJoin`, overlap merging |
| `:core-scam` | `HybridScamDetectorTest`, `Tier1FuzzyMatcherTest`, `WordPieceTokenizerTest` | **20 / 20** | Bank OTP, Courier Drugs, Digital Arrest, AnyDesk, contextual Utility/KYC story scams, Normal Bank EMI (`SAFE`), Friend Call (`SAFE`), Doorstep Delivery (`SAFE`), short greetings (`"hello"`), casual money (`"5000 cash"`, `"2000 bhej de"`), everyday English/Hinglish speech (`"how are you I am fine"`, `"actually I am your friend"`, zero `TacticStateMachine` poisoning), distinct titles & 1-liners |
| `:benchmark-harness` | `DemoScenarioRepositoryAndLatencyTrackerTest` | **2 / 2** | Full 8-WAV spoken-TTS pipeline (`core-audio → core-asr → core-scam → LatencyTracker`), all 5 scam tracks `< 3000 ms` SLA with distinct titles/reasons, 3 normal calls `SAFE`, multi-turn false-positive gauntlet + late scam transition |
| `:app` | `PrivacyManifestGuardTest`, `GuardianAlertManagerTest` | **2 / 2** | Zero `INTERNET` / `ACCESS_NETWORK_STATE` / `SEND_SMS` / `BIND_ACCESSIBILITY_SERVICE`, `READ_PHONE_STATE` & `FOREGROUND_SERVICE_MICROPHONE` present, Indian `+91` validation & Guardian cooldown |

### ML Evaluation Benchmark ([`eval_report.md`](tools/scam-model-trainer/eval_report.md) + End-to-End Audit)
- **Unseen Deduplicated Test (`N=528`, Zero Template Leakage)**: `97.73%` Accuracy · `97.72%` Macro-F1 · `97.11%` Scam Recall · `1.59%` FPR (`12.94 MB` INT8 ONNX, `20.7 ms` CPU)
- **Spoken Call Subset (`N=102`)**: `92.16%` Accuracy · `0.00%` FPR (`0 FP`)
- **All Held-Out & Simulator Call Trajectories (Real ONNX INT8 + Ontology)**: **`16 / 16` Scam Calls Caught (`100.0%`)** · **`0 / 11` Normal Call False Positives (`0.0%`)** · **`20 / 20` Adversarial Single-Turn Probes Passed** (`"5000 cash"` = `0.001`, `"aapka emi due hai"` = `0.000`, `"hello"` = `0.001`)

---

## 8. Final `.apk` Deliverable & Privacy Proof

- **Direct Download (Signed Release v4.2.0)**: [`LiveScamCallShield-v4.2.0.apk`](https://github.com/PriyamMishra853/kaya-ps1-/releases/download/v4.2.0/LiveScamCallShield-v4.2.0.apk) (`156.0 MB` / `163,611,322` bytes, `versionCode=42`, APK Signature v2 + v3, `extractNativeLibs=true`, `debuggable=false`)
- **Local Build Output Path**: `android/app/build/outputs/apk/release/app-release.apk`
- **APK SHA-256**: `70584ce6ad2d5f6540619367afa373476c6cf3c5aa43256495d2dc81946f170d`
- **Verified `aapt2 dump permissions` Output**:
  - `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `READ_PHONE_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `SYSTEM_ALERT_WINDOW`, `VIBRATE`
  - **`android.permission.INTERNET`: NOT PRESENT**
  - **`android.permission.ACCESS_NETWORK_STATE`: NOT PRESENT**
  - **`android.permission.SEND_SMS`: NOT PRESENT** *(Guardian Mode opens Android's offline Messages app pre-filled cleanly via `ACTION_SENDTO`)*
