# JARVIS — 100% Offline, Stateless Voice Phone-Agent for Android

JARVIS is a privacy-first, completely offline Android voice assistant and phone-automation agent built with Kotlin, Jetpack Compose, Android Accessibility Services, and on-device C++/JNI inference (`whisper.cpp`, `llama.cpp`, Piper TTS via `sherpa-onnx`, and `openWakeWord`).

## Core Principles

- **100% Offline**: Declares **no `INTERNET` permission** (enforced at build time by `verifyNoForbiddenApis`). All speech recognition, LLM planning, and speech synthesis run locally on-device.
- **Stateless & Private**: Never persists transcripts, screen text, contacts, messages, or file contents (`allowBackup="false"`, no Room/SQLite/DataStore, in-RAM-only session state wiped on exit).
- **Never Touches Payments**: `SecurePolicy v2` + `ScreenGuard` block payment, UPI, banking, wallet, password-manager, OTP/PIN, and `FLAG_SECURE` screens before any accessibility action or screen read.

## Architecture

- **Modules**:
  - `:app` — Compose UI (`JarvisTheme v2`, `BarWaveVisualizer`, `DashboardScreen`, `SessionScreen`, `OnboardingScreen`, `DiagnosticsScreen`), Accessibility agent, Safety Engine, Tool Catalogue, and `ModelStore`.
  - `:whisper-native` — JNI wrapper around `whisper.cpp` (compiled with `-O3 -DNDEBUG -march=armv8.2-a+fp16+dotprod` in both debug and release).
  - `:llama-native` — JNI wrapper around `llama.cpp` with `mmap`, prompt-prefix KV caching, token streaming, and GBNF grammar-constrained decoding.
- **Three-Layer Command Engine**:
  - **Layer A (`DeterministicFastPathRouter`)**: Instant, LLM-free NLU for common English and Hinglish commands (calls, SMS, WhatsApp, alarms, timers, torch, volume, brightness, DND, navigation, files, device info).
  - **Layer B (`LlamaCppEngine` + `GrammarRegistry`)**: Grammar-constrained JSON planner for multi-step or open-ended tasks.
  - **Layer C (`AgentLoop`)**: Bounded `observe → decide → act → verify` loop with `ScreenDigest`, `ScreenGuard`, loop detection, and 4 GB RAM scaling.
- **Safety Engine v2**:
  - `SecurePolicy` (verified Indian & global payment/banking/auth packages + runtime `upi://pay` query + keyword/label detection + user blocklist).
  - `ScreenGuard` (live node & `FLAG_SECURE` inspection before every accessibility action).
  - `ActionPolicy` (`SAFE` auto-run, `CONFIRM` unified overlay + voice countdown, `BLOCKED` refusal).
  - Global kill switch via notification action, in-app Stop button, volume-down long press, and spoken `"stop"` / `"cancel"` / `"never mind"`.

## Build & Install

```bash
git clone --recursive https://github.com/25071a0526-sketch/Jarvis.git
cd Jarvis
cp app/keystore.properties.example app/keystore.properties
# Edit app/keystore.properties with your signing keystore details

./gradlew clean test assembleDebug assembleRelease
```

### Install & Push Offline Models

Large GGUF and Whisper models are loaded externally from `getExternalFilesDir("models")` (or imported in-app via the Storage Access Framework picker) to keep the APK compact:

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell mkdir -p /sdcard/Android/data/com.jarvis.assistant/files/models
adb push models-external/ggml-tiny.en-q5_1.bin /sdcard/Android/data/com.jarvis.assistant/files/models/
adb push models-external/qwen2.5-0.5b-instruct-q4_k_m.gguf /sdcard/Android/data/com.jarvis.assistant/files/models/
```

*(Push `ggml-base-q5_1.bin` or `ggml-small-q5_1.bin` to enable multilingual Hindi/Hinglish Whisper transcription.)*

## Verification

- `./gradlew test` runs JVM unit tests across all safety, model-store, router, visualizer, and agent-loop suites.
- `./gradlew verifyNoForbiddenApis` enforces the exact permission allowlist, zero network APIs, statelessness, and `ActionPolicy`/`ScreenGuard` checks.
- See [JARVIS-PHONE-TEST-CHECKLIST.md](JARVIS-PHONE-TEST-CHECKLIST.md) for the manual device verification checklist.
