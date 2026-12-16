# Session Handoff — Live Scam-Call Shield (PS1)

> **Purpose**: If AI usage limits or context resets occur at any point, read this file and `docs/PLAN.md` first to resume from the exact checkpoint without repeating work.

---

## Current State

- **Last Completed Phases**: **Phase 0 (Hour 0–1)**, **Phase 1 (Hour 1–3)**, and **Phase 2 (Hour 3–6)** — **COMPLETED & VERIFIED**
- **Next Phase to Execute**: **Phase 3 (Hour 6–9) — Hybrid Scam Engine, Tactic State Machine & 1-Line Explainer**
- **Build & Test Status**:
  - `./gradlew --offline --no-daemon :core-audio:testDebugUnitTest :core-asr:testDebugUnitTest :app:assembleDebug` → **BUILD SUCCESSFUL**
  - `:core-audio:testDebugUnitTest` → **7 / 7 tests passed**
  - `:core-asr:testDebugUnitTest` → **7 / 7 tests passed** (`HinglishNormalizerTest`: 4, `TranscriptOverlapDeduperTest`: 2, `ScriptedDemoAsrAndCoordinatorTest`: 1)
  - `android/app/build/outputs/apk/debug/app-debug.apk` → **190M** (bundles `libsherpa-onnx-jni.so`, `libonnxruntime.so`, `silero_vad.onnx`, `whisper/tiny-*.int8.onnx`, and 6 demo WAV tracks)
  - `aapt2 dump permissions` → Confirmed **no `INTERNET` or `ACCESS_NETWORK_STATE` permission**.

---

## Completed Deliverables (Phase 2)

### On-Device Hinglish ASR & Normalization (`android/core-asr/` + `android/thirdparty-sherpa/`)
- `android/thirdparty-sherpa/build.gradle.kts` — Gradle AAR wrapper for `sherpa-onnx-static-link-onnxruntime-2.0.4.aar` (40.1 MiB; statically links ONNX Runtime on ARM so `arm64-v8a`/`armeabi-v7a` have zero `libonnxruntime.so` conflict; `app/build.gradle.kts` adds `pickFirsts += setOf("**/libonnxruntime.so")` for `x86` and `noCompress += setOf("onnx")`).
- `android/app/src/main/assets/models/whisper/` — Whisper Tiny INT8 multilingual ONNX (`tiny-encoder.int8.onnx` 12.3 MiB, `tiny-decoder.int8.onnx` 85.7 MiB, `tiny-tokens.txt` 798 KiB). Both the AAR and Whisper weights are present locally on disk and gitignored for fast pushes; any fresh clone restores them via `tools/fetch_models.sh`.
- `AsrModels.kt` — `AsrConfig`, `AsrHealth`, `TranscriptSegment`, `StreamingAsrEngine`.
- `HinglishNormalizer.kt` — Devanagari Unicode (`U+0900–U+097F`) → Romanized Hinglish transliterator, Whisper artifact stripper (`[BLANK_AUDIO]`, `(music)`), and phonetic drift canonicalizer (`"o t p"`/`"oh tee pee"` → `"otp"`, `"any desk"` → `"anydesk"`, `"see bee eye"` → `"cbi"`, `"a/c"` → `"account"`, etc.).
- `TranscriptOverlapDeduper.kt` — Token-overlap + single-char fuzzy boundary merger preventing double-counting across `416 ms`-strided rolling `SpeechChunk` windows.
- `SherpaOnnxAsrEngine.kt` — Offline `OfflineRecognizer` (`OfflineWhisperModelConfig`, `language="hi"`, bounded 2-thread executor, per-chunk latency telemetry).
- `ScriptedDemoAsrEngine.kt` — Deterministic timestamp-aligned fallback engine for headless JVM pipeline verification.
- `AsrPipelineCoordinator.kt` — Connects `:core-audio` `Flow<SpeechChunk>` to `StreamingAsrEngine` with thermal partial-stride shedding (`thermalThrottleActive`).
- Unit tests: `HinglishNormalizerTest.kt`, `TranscriptOverlapDeduperTest.kt`, `ScriptedDemoAsrAndCoordinatorTest.kt`.

---

## Verified Build & Test Environment Notes

- **JAVA_HOME**: `/opt/homebrew/Cellar/openjdk@17/17.0.21.0.2/libexec/openjdk.jdk/Contents/Home`
- **GRADLE_USER_HOME**: `/tmp/gradle-home`
- **Offline Build & Test Command** (`BypassSandbox: true` required for Gradle single-use daemon localhost socket):
  ```bash
  export JAVA_HOME=/opt/homebrew/Cellar/openjdk@17/17.0.21.0.2/libexec/openjdk.jdk/Contents/Home
  export GRADLE_USER_HOME=/tmp/gradle-home
  cd android && ./gradlew --offline --no-daemon :core-audio:testDebugUnitTest :core-asr:testDebugUnitTest :app:assembleDebug
  ```

---

## Exact Next Step (Phase 3 Resume Pointer)

Start **Phase 3 (Hour 6–9) — Hybrid Scam Engine, Tactic State Machine & 1-Line Explainer** in `android/core-scam/` and `tools/`:
1. Author `android/app/src/main/assets/rules/scam_ontology_v1.json` (weighted canonical Indian scam phrases across `IMPERSONATION`, `PANIC_COERCION`, `EXPLOIT_HOOK`, and `BENIGN_ADVISORY` damping rules).
2. Train/export a compact, quantized INT8 ONNX text intent classifier (`tools/scam-model-trainer/train_and_export_onnx.py` using Hinglish scam + benign call utterances) OR deterministic calibrated n-gram/logistic ONNX model loaded via `onnxruntime-android` (`Tier2OnnxClassifier.kt`), plus a clean `Tier1FuzzyMatcher.kt` (`< 10 ms`, Jaro-Winkler / phonetic matching).
3. Implement `TacticStateMachine.kt` (`S0_NEUTRAL` → `S1_IMPERSONATION` → `S2_PANIC_COERCION` → `S3_EXPLOIT_HOOK`) over a `45 s` rolling context window with exponential time decay, benign-context damping (e.g., `"bank kabhi bhi otp nahi maangta"` / `"emi reminder"`), and bounded acoustic stress fusion (`0.0..0.12`).
4. Implement `OneLineExplainer.kt` (slot-filled grounded templates `< 120 chars`, zero hallucination) and `HybridScamDetector.kt` implementing `ScamDetector`.
5. Add comprehensive `:core-scam` unit tests covering all 6+ scenarios (OTP, Courier Drugs, Digital Arrest, AnyDesk/UPI, Normal Bank Reminder, Normal Friend Call) + latency checks (`< 150 ms`), verify build & tests, update `docs/PLAN.md` + `HANDOFF.md`, and commit & push.
