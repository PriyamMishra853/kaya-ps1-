# PS1: Live Scam-Call Shield — Master Architecture & 12-Hour Build Plan

> **Problem Statement**: [ps1_live_scam_call_shield.txt](../ps1_live_scam_call_shield.txt)  
> **Target Deliverable**: 100% Offline, On-Device Android APK (`Zero Cloud`, `< 3s` Alert SLA, Hinglish ASR + Explainable Fraud Shield)  
> **Status**: Planning Complete — Ready for Phase 0 / Phase 1 Execution

---

## Repository Structure (Target Architecture)

```text
kaya-ps1-/
├── ps1_live_scam_call_shield.txt       # Problem statement specification
├── HANDOFF.md                          # Live session handoff & resume pointer (updated every phase)
├── docs/
│   ├── PLAN.md                         # This master architecture & 12-hour execution plan
│   └── DEMO_SCRIPT.md                  # Stage demo choreography & latency benchmark proof
├── android/                            # Native Android Kotlin + Compose Gradle multi-module project
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   ├── gradle.properties
│   ├── app/                            # Jetpack Compose UI, ForegroundService, Overlay HUD, DI
│   ├── core-audio/                     # Dual-mode AudioSource (Live Mic + Deterministic PCM Harness), AEC/NS, Silero VAD, Acoustic Features
│   ├── core-asr/                       # sherpa-onnx streaming/chunked Hinglish ASR + Devanagari/Roman normalizer
│   ├── core-scam/                      # Tier 1 Fuzzy + Tier 2 ONNX Classifier + Tactic State Machine + 1-Line Explainer
│   └── benchmark-harness/              # Stage telemetry, latency stopwatch (t_spoken -> t_alert), automated audio test runner
├── tools/                              # Offline dataset prep, quantized ONNX export, & deterministic Hinglish test WAV generator
│   └── demo-audio-generator/           # Scripted/recorded Hinglish scam & benign call tracks + trigger timestamp manifests
└── models/                             # Local staging for quantized .onnx models & scam_ontology_v1.json (copied to APK assets)
```

---

## Phased 12-Hour Execution Tracker

| Phase | Timebox | Title | Status | Gate Criteria |
| :--- | :--- | :--- | :--- | :--- |
| **Phase 0** | Hour 0–1 | Environment Setup, Gradle Skeleton & Model Benchmarking | `[x] DONE` | JDK 17 + Android 35 build passes; `app-debug.apk` built; `aapt2` confirms zero `INTERNET` permission; `silero_vad.onnx` (2.1M) staged |
| **Phase 1** | Hour 1–3 | Dual-Mode Audio Ingestion & Silero VAD Pipeline | `[x] DONE` | Live speakerphone `AudioRecord` + Deterministic WAV Harness + `SileroVadProcessor` + `VadSegmenter` + `PcmRingBuffer` implemented; 7/7 `:core-audio` unit tests pass |
| **Phase 2** | Hour 3–6 | On-Device Hinglish ASR & Script Normalizer | `[x] DONE` | `sherpa-onnx` static-link AAR (`v2.0.4`) + Whisper Tiny INT8 + `HinglishNormalizer` + `TranscriptOverlapDeduper` + `AsrPipelineCoordinator`; 7/7 `:core-asr` tests pass; APK builds cleanly |
| **Phase 3** | Hour 6–9 | Hybrid Scam Engine, Tactic State Machine & 1-Line Explainer | `[x] DONE` | `scam_ontology_v1.json` + Tier 1 fuzzy + Tier 2 `scam_intent_v1.onnx` + `TacticStateMachine` + `OneLineExplainer`; 10/10 `:core-scam` tests pass (`0` false positives) |
| **Phase 4** | Hour 9–11 | Intervention Overlay UI, Latency HUD & Zero-Internet Hardening | `[x] DONE` | `DemoScenarioRepository` + `LatencyTracker` + `ShieldOrchestrator` + `CallShieldForegroundService` + `ScamAlertOverlayManager` + `ZeroCloudAuditor` + Compose Dashboard; 25/25 tests pass; APK builds cleanly |
| **Phase 5** | Hour 11–12 | Full Test Matrix, Latency Recording & Demo Rehearsal | `[x] DONE` | Zero-warning `--rerun-tasks` clean build; `26/26` unit & integration tests pass; `README.md` & `docs/DEMO_SCRIPT.md` added; APK (`190M`) & zero-`INTERNET` permissions verified |

---

## Local Environment Baseline (Verified)

- **OS**: macOS (`Darwin 25.6.0`, `arm64`)
- **JDK**: `openjdk@17` (`17.0.21.0.2`) installed at `/opt/homebrew/Cellar/openjdk@17` (needs `JAVA_HOME` exported in build commands)
- **Android SDK**: `~/Library/Android/sdk` (`platforms/android-35`, `build-tools/34.0.0`, `build-tools/35.0.0`, `adb 37.0.1` at `~/Library/Android/sdk/platform-tools/adb`)
- **Gradle**: `/opt/homebrew/bin/gradle` (plus Gradle wrapper to be generated in `android/`)
- **NDK / CMake**: Not installed locally — architecture intentionally uses **prebuilt AARs** (`sherpa-onnx` + `onnxruntime-android`) so zero C++ cross-compilation is required.
