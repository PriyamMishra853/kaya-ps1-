# Session Handoff — Live Scam-Call Shield (PS1)

> **Purpose**: If AI usage limits or context resets occur at any point, read this file and `docs/PLAN.md` first to resume from the exact checkpoint without repeating work.

---

## Current State

- **Last Completed Phases**: **Phase 0 (Hour 0–1)** and **Phase 1 (Hour 1–3)** — **COMPLETED & VERIFIED**
- **Next Phase to Execute**: **Phase 2 (Hour 3–6) — On-Device Hinglish ASR & Script Normalizer**
- **Build & Test Status**:
  - `./gradlew --offline --no-daemon :core-audio:testDebugUnitTest :app:assembleDebug` → **BUILD SUCCESSFUL** (0 warnings, 0 errors)
  - `:core-audio:testDebugUnitTest` → **7 / 7 tests passed** (`PcmRingBufferTest`: 3, `VadSegmenterAndStressTest`: 2, `WavParserAndDeterministicSourceTest`: 2)
  - `aapt2 dump permissions android/app/build/outputs/apk/debug/app-debug.apk` → Confirmed **no `INTERNET` or `ACCESS_NETWORK_STATE` permission**.

---

## Completed Deliverables (Phase 0 + Phase 1)

### 1. Multi-Module Gradle Project (`android/`)
- `android/settings.gradle.kts`, `android/build.gradle.kts`, `android/gradle.properties`, `android/local.properties`, `android/gradle/libs.versions.toml`
- Gradle Wrapper `8.11.1` (`android/gradlew`, `android/gradle/wrapper/`)
- Modules: `:app`, `:core-audio`, `:core-asr`, `:core-scam`, `:benchmark-harness`
- `android/app/src/main/AndroidManifest.xml` (hardened: `allowBackup="false"`, zero `INTERNET` permission)
- `android/app/src/main/java/com/kaya/scamshield/MainActivity.kt` (Jetpack Compose bootstrap shell)

### 2. Core Audio Ingestion & Silero VAD (`android/core-audio/`)
- `AudioModels.kt` — `AudioConstants` (16 kHz, 512-sample / 32 ms frames), `AudioFrame`, `AcousticFeatures`, `VadEvent`, `SpeechChunk`, `AudioTriggerMarker`, `AudioSourceHealth`
- `PcmRingBuffer.kt` — Thread-safe 10-second circular PCM buffer with explicit `wipe()` zeroing
- `AcousticStressExtractor.kt` — Real-time RMS dB, ZCR, energy-spike delta, and bounded stress score
- `AudioFrameSource.kt` — Unified interface for both live and deterministic audio paths
- `AudioRouter.kt` — Speakerphone routing (`setCommunicationDevice` API 31+ / `setSpeakerphoneOn` fallback)
- `LiveMicAudioSource.kt` — `AudioRecord` (`VOICE_RECOGNITION` -> `MIC` fallback) + hardware `AcousticEchoCanceler` + `NoiseSuppressor`
- `WavParser.kt` & `DeterministicWavAudioSource.kt` — RIFF/WAVE 16 kHz mono parser + 1x/accelerated frame streamer firing monotonic nanosecond callbacks at `spokenAtMs` trigger markers
- `VadProcessor.kt`, `SileroVadProcessor.kt` (Silero VAD v5 ONNX via `onnxruntime-android`), `EnergyZcrVadProcessor.kt` (adaptive fallback)
- `VadSegmenter.kt` — `192 ms` pre-roll, `416 ms` rolling micro-chunk stride (`1.536 s` max window), `320 ms` hangover endpoint flush
- Unit tests: `PcmRingBufferTest.kt`, `WavParserAndDeterministicSourceTest.kt`, `VadSegmenterAndStressTest.kt`

### 3. Assets & Demo Tooling
- `models/silero_vad.onnx` & `android/app/src/main/assets/models/silero_vad.onnx` (2.1M, SHA-256: `f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31`)
- `tools/demo-audio-generator/generate_demo_wavs.py` — Generates 6 deterministic 16 kHz WAV tracks + `demo_scenarios.json` into `android/app/src/main/assets/demo_audio/` (`scam_bank_otp.wav`, `scam_courier_drugs.wav`, `scam_digital_arrest.wav`, `scam_anydesk_upi.wav`, `normal_bank_reminder.wav`, `normal_friend_call.wav`). Note: `USE_MACOS_SAY=1` can render TTS voices if desired.

---

## Verified Build & Test Environment Notes

- **JAVA_HOME**: `/opt/homebrew/Cellar/openjdk@17/17.0.21.0.2/libexec/openjdk.jdk/Contents/Home`
- **GRADLE_USER_HOME**: `/tmp/gradle-home` (already populated with Gradle 8.11.1 + AGP 8.7.3 + Kotlin 2.0.21 + Compose BOM + ONNX Runtime 1.20.0 + JUnit/Coroutines Test)
- **Offline Build Command** (requires `BypassSandbox: true` because Gradle single-use daemon binds `127.0.0.1`):
  ```bash
  export JAVA_HOME=/opt/homebrew/Cellar/openjdk@17/17.0.21.0.2/libexec/openjdk.jdk/Contents/Home
  export GRADLE_USER_HOME=/tmp/gradle-home
  cd android && ./gradlew --offline --no-daemon :core-audio:testDebugUnitTest :app:assembleDebug
  ```

---

## Exact Next Step (Phase 2 Resume Pointer)

Start **Phase 2 (Hour 3–6) — On-Device Hinglish ASR & Script Normalizer** in `android/core-asr/`:
1. Add `sherpa-onnx` AAR (`com.github.k2-fsa:sherpa-onnx` via JitPack or local `.aar` in `android/core-asr/libs/`) to `android/core-asr/build.gradle.kts` and stage quantized Hinglish/multilingual ONNX ASR model assets (e.g., `whisper-tiny` int8 or bilingual Zipformer) into `models/` & `android/app/src/main/assets/models/`.
2. Implement `HinglishNormalizer.kt` in `:core-asr` (Devanagari Unicode `U+0900–U+097F` → Romanized ITRANS lowercase tokens + phonetic collapse for `"o t p"`, `"any desk"`, `"u p i"`, `"k y c"`, `"c b i"`, `"t r a i"`).
3. Implement `TranscriptOverlapDeduper.kt` (longest-common-suffix/token-overlap merging across `416 ms`-strided rolling `SpeechChunk` windows so partial tokens aren't duplicated).
4. Implement `SherpaOnnxAsrEngine.kt` (real on-device ASR) + `ScriptedDemoFallbackAsrEngine.kt` (optional deterministic transcript verifier for headless JVM tests using `demo_scenarios.json`).
5. Add `:core-asr` unit tests (`HinglishNormalizerTest`, `TranscriptOverlapDeduperTest`), verify `./gradlew :core-asr:testDebugUnitTest :app:assembleDebug`, and update `docs/PLAN.md` + `HANDOFF.md` before starting Phase 3.

---

## Git & GitHub Workflow Rule
- **Repository**: `https://github.com/PriyamMishra853/kaya-ps1-.git` (`origin`, branch `main`)
- **Mandatory Post-Phase Rule**: After completing **every phase** (Phase 2, Phase 3, Phase 4, Phase 5), automatically ask the user to confirm committing and pushing that phase's changes to `origin/main`.
