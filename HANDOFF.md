# Session Handoff — Live Scam-Call Shield (PS1)

> **Purpose**: Complete project checkpoint & handoff reference. All 6 planned phases (Phase 0 through Phase 5) are complete and verified.

---

## Current State

- **Status**: **ALL PHASES COMPLETE (Phase 0 – Phase 5)**
- **Final Clean Build & Test Verification (`--rerun-tasks`)**:
  - `./gradlew --offline --no-daemon :core-audio:testDebugUnitTest :core-asr:testDebugUnitTest :core-scam:testDebugUnitTest :benchmark-harness:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --rerun-tasks` → **BUILD SUCCESSFUL** (`137` tasks executed, `0` warnings, `0` errors)
  - **Total Tests Passing**: **26 / 26** (`0` skipped, `0` failures, `0` errors):
    - `:core-audio`: `7 / 7` (`PcmRingBufferTest`: 3, `VadSegmenterAndStressTest`: 2, `WavParserAndDeterministicSourceTest`: 2)
    - `:core-asr`: `7 / 7` (`HinglishNormalizerTest`: 4, `TranscriptOverlapDeduperTest`: 2, `ScriptedDemoAsrAndCoordinatorTest`: 1)
    - `:core-scam`: `10 / 10` (`HybridScamDetectorTest`: 8, `Tier1FuzzyMatcherTest`: 2)
    - `:benchmark-harness`: `1 / 1` (`DemoScenarioRepositoryAndLatencyTrackerTest`: 6-scenario end-to-end integration)
    - `:app`: `1 / 1` (`PrivacyManifestGuardTest`: verifies zero `INTERNET`/`ACCESS_NETWORK_STATE` & `allowBackup="false"`)
  - **APK Output**: `android/app/build/outputs/apk/debug/app-debug.apk` (`190M`)
  - **ADB Device Check**: No Android device/emulator attached during build session (`adb devices -l` empty). On-device installation ready via `adb install -r android/app/build/outputs/apk/debug/app-debug.apk`.
  - **APK Permission Audit (`aapt2 dump permissions`)**: Confirmed zero `INTERNET` and zero `ACCESS_NETWORK_STATE` permissions.

---

## Key Documentation & Entry Points

- `README.md` — Project overview, architecture diagram, repo map, model fetch & build/test instructions.
- `docs/PLAN.md` — Master architecture & 12-hour phased execution tracker (all phases `[x] DONE`).
- `docs/DEMO_SCRIPT.md` — 3-minute hackathon stage choreography & troubleshooting runbook.
- `tools/fetch_models.sh` — Restores `sherpa-onnx` AAR (`v2.0.4`) and Whisper Tiny INT8 ONNX assets on a fresh clone.
- `tools/demo-audio-generator/generate_demo_wavs.py` — Regenerates deterministic 16 kHz PCM demo WAVs (`USE_MACOS_SAY=1` for macOS TTS speech tracks).
- `tools/scam-model-trainer/train_and_export_onnx.py` — Retrains & exports `scam_intent_v1.onnx` and `scam_intent_weights_v1.json`.

---

## Verified Build & Install Commands

```bash
export JAVA_HOME=/opt/homebrew/Cellar/openjdk@17/17.0.21.0.2/libexec/openjdk.jdk/Contents/Home
export GRADLE_USER_HOME=/tmp/gradle-home
cd android
./gradlew --offline --no-daemon testDebugUnitTest :app:assembleDebug

# Install onto USB-connected Android phone (API 26+)
~/Library/Android/sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```
