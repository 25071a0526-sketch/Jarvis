# JARVIS Codebase Audit (Phase 0)

Audit of `:app`, `:llama-native`, `:whisper-native`, manifests, Gradle scripts, and tests prior to production upgrade.

---

## 1. Offline, Privacy & Policy Violations

| # | Location | Issue | Planned Fix |
|---|----------|-------|-------------|
| 1.1 | `app/src/main/AndroidManifest.xml:8` | Declares `android.permission.INTERNET`, violating 100% offline requirement. | Remove `INTERNET` permission from manifest. |
| 1.2 | `app/src/main/java/com/jarvis/assistant/tools/WebSearchTool.kt:1-99` | Live DuckDuckGo HTTP client (`HttpURLConnection`, `URL`, `URLEncoder`). | Delete `WebSearchTool.kt` completely. |
| 1.3 | `app/src/main/java/com/jarvis/assistant/engine/ToolCall.kt:15,125-129` | `ToolCall.WebSearch` and `web_search` parser branch. | Remove `ToolCall.WebSearch` and `web_search` branch. |
| 1.4 | `app/src/main/java/com/jarvis/assistant/engine/LlmEngine.kt:29,41,51` | `LlmPrompts.SYSTEM_PROMPT` and `GRAMMAR_GBNF` expose `web_search`. | Remove `web_search` from prompt and grammar; instruct LLM to state offline status for live info. |
| 1.5 | `app/src/main/java/com/jarvis/assistant/accessibility/Dispatcher.kt:50,178-186`, `JarvisApp.kt:25,78,98`, `notify/TaskNotifier.kt:99` | Wiring and dispatch for `WebSearchTool`. | Remove `webSearchTool` dependency and `ToolCall.WebSearch` handling. |
| 1.6 | `app/build.gradle.kts:170,215` | `VerifyNoForbiddenApisTask` explicitly whitelists `INTERNET` and `WebSearchTool.kt`, and omits `OkHttp`/`Socket`/`WebView`/`URL.openConnection` checks. | Update `VerifyNoForbiddenApisTask` to forbid `INTERNET` and all network APIs, and enforce the final permission allowlist. |

---

## 2. Permission & State Refresh Bugs

| # | Location | Issue | Planned Fix |
|---|----------|-------|-------------|
| 2.1 | `app/src/main/java/com/jarvis/assistant/ui/MainActivity.kt:88-127` | Permission states are local `mutableStateOf` variables in `setContent`, refreshed only on `ON_RESUME` and partially in launcher callbacks. Dashboard does not refresh after granting overlay, battery, notification, or other permissions. | Create `PermissionStateRepository` exposing `StateFlow<PermissionState>` covering all 13 required states; re-evaluate on `ON_RESUME`, every permission callback, and service connect/disconnect; collect via `collectAsStateWithLifecycle()`. |
| 2.2 | `app/src/main/java/com/jarvis/assistant/ui/MainActivity.kt:135-141` | `notifLauncher` callback unconditionally sets `prefs.wakeServiceEnabled = true` and starts `WakeWordService` even if `POST_NOTIFICATIONS` was denied. | Check `RECORD_AUDIO` (and `POST_NOTIFICATIONS` on API 33+) before enabling/starting `WakeWordService`; continue wake-word startup cleanly after permission result. |
| 2.3 | `app/src/main/java/com/jarvis/assistant/ui/MainActivity.kt:224-227` | Dead branch: `if (!micGranted && shouldShowRequestPermissionRationale(...))` and `else if (!micGranted)` execute identical `micLauncher.launch(...)`. | Simplify and handle permanently-denied / restricted settings with App Info navigation. |
| 2.4 | `app/src/main/java/com/jarvis/assistant/accessibility/JarvisAccessibilityService.kt:37-60,340-343` | Relies on static `var instance` without publishing a reactive connected state; `onInterrupt()` is empty; `MainActivity.isAccessibilityEnabled` (`265-272`) only checks `ENABLED_ACCESSIBILITY_SERVICES`, failing to detect "enabled in Settings but not connected". | Publish `MutableStateFlow<Boolean>` (`isConnectedFlow`) from `onServiceConnected` and clear in `onUnbind`/`onInterrupt`/`onDestroy`. Detect `enabledInSettings && !connected` and show a precise fix hint. |
| 2.5 | `app/src/main/java/com/jarvis/assistant/ui/DashboardScreen.kt:218-224` | `TALK` button is active even when models are not ready/installing; no progress indicator. | Expose `ModelInstaller`/`ModelStore` progress flow; disable `TALK` with `"Preparing models… NN%"` until ready. |
| 2.6 | `app/src/main/java/com/jarvis/assistant/ui/DashboardScreen.kt:329-335` | Minimal single-line restricted settings text; no structured Android 13+ Restricted Settings step-by-step guide. | Add clear in-app Android 13+ Restricted Settings step guide when accessibility is not connected. |

---

## 3. Model Architecture & Native Engine Issues

| # | Location | Issue | Planned Fix |
|---|----------|-------|-------------|
| 3.1 | `app/src/main/assets/models/` & `app/build.gradle.kts:259-261` | Large models (`qwen2.5-0.5b-instruct-q4_k_m.gguf`, `ggml-tiny.en-q5_1.bin`) are bundled in APK, plus unused `whisper_tiny_30s_i8.tflite` and `en_US-joe-medium.onnx` assets bloating APK size. | Remove large/unused models from `assets/models/`. Keep only tiny assets (wakeword `.onnx`, `espeak-ng-data`, Piper voice) in APK. Introduce `ModelStore` in `getExternalFilesDir("models")` with `manifest.json`, SHA-256 verification, and SAF import flow. |
| 3.2 | `app/src/main/java/com/jarvis/assistant/engine/ModelInstaller.kt:16-103` | No progress flow, no checksum verification, copies large models from assets. | Emit progress `StateFlow<ModelInstallProgress>`; keep `ModelInstaller` for tiny APK assets (`espeak-ng-data`, Piper, wakewords) and delegate LLM/STT models to `ModelStore`. |
| 3.3 | `app/src/main/java/com/jarvis/assistant/engine/LlmEngine.kt:77,152` | Hardcoded `N_CTX = 1024`, `nThreads = minOf(4, availableProcessors())`, single model path, no `DeviceProfile` RAM/big-core tiering, no streaming, no per-call timeout. | Add `DeviceProfile` (RAM + big-core count) for automatic tier selection (`Qwen2.5-3B` >=8GB, `1.5B` 4-8GB, `0.5B` fallback) with user override and RAM-fit guard. Raise `nCtx` to 4096 (configurable), use big-core count. |
| 3.4 | `llama-native/src/main/cpp/llama_jni.cpp:64-68,141,193-214` | `llama_memory_clear` wipes entire KV cache on every call, forcing full system-prompt re-evaluation; `use_mmap` not explicitly set; no token streaming callback; `llama_backend_init()` called repeatedly. | Implement prompt-prefix KV caching (track cached prefix tokens, only clear/eval suffix), explicit `use_mmap = true`, streaming token callback to Kotlin, and `std::once_flag` for `llama_backend_init()`. |
| 3.5 | `app/src/main/java/com/jarvis/assistant/engine/LlmEngine.kt:40-52` | `GRAMMAR_GBNF` is a static string; adding tools in Prompt 2 requires manual GBNF editing. | Introduce an extensible `GrammarRegistry` / `ToolRegistry` that composes the GBNF grammar from registered tool definitions. |
| 3.6 | `whisper-native/src/main/cpp/whisper_jni.cpp:85,88` | Hardcodes `wparams.language = "en"` and `single_segment = true`. | Accept language parameter (`"en"`, `"hi"`, `"auto"`), support `ggml-base` (`q5_1`), `small` (`q5_1`), and `tiny.en` fallback via `ModelStore`. |
| 3.7 | `app/src/main/java/com/jarvis/assistant/session/SessionOrchestrator.kt:339-355` | Releases Whisper, LLM, and TTS after every single session, causing multi-second cold reloads on every turn. | Implement `WarmModelManager` keeping Whisper+LLM+TTS loaded for 90s (configurable) of idle, parallel loading, immediate release on `onTrimMemory(RUNNING_CRITICAL)` / low-memory, and `ModelStatus` flow (`Unloaded/Loading/Ready/Error`). |
| 3.8 | `app/src/main/java/com/jarvis/assistant/session/SessionOrchestrator.kt` | No deterministic LLM-free fast-path hook before invoking LLM. | Add `FastPathRouter` interface and wire it into `SessionOrchestrator` before `llm.generate()`. |

---

## 4. Safety Engine Gaps

| # | Location | Issue | Planned Fix |
|---|----------|-------|-------------|
| 4.1 | `app/src/main/java/com/jarvis/assistant/data/Prefs.kt:92-101` & `Dispatcher.kt:22-40` | `SEED_BLOCKLIST` has wrong Paytm package (`com.paytm` instead of `net.one97.paytm`) and misses GPay, BHIM, CRED, Amazon Pay, Indian bank apps, Samsung Pay/Wallet, Authy, Google Authenticator. No dynamic `upi://pay` intent check or app-label keyword check. | Implement `SecurePolicy` v2 with verified static package list, runtime `upi://pay` intent resolution + package/label keyword matching, and user-extendable list in settings. |
| 4.2 | `app/src/main/java/com/jarvis/assistant/accessibility/JarvisAccessibilityService.kt:70-85` | `hasProtectedRoot()` only checks if `rootInActiveWindow == null || childCount == 0`. Does not inspect for password fields, OTP/PIN entry, payment text, card fields, or `FLAG_SECURE`. | Implement `ScreenGuard` to inspect live window node tree + window flags (`FLAG_SECURE`) before ANY accessibility action; abort, speak short refusal, never log/read screen. |
| 4.3 | `app/src/main/java/com/jarvis/assistant/accessibility/Dispatcher.kt:87-107` | Confirms every `OpenApp` unconditionally; no tiered `SAFE` / `CONFIRM` / `BLOCKED` policy. | Implement `ActionPolicy` with `SAFE`, `CONFIRM`, and `BLOCKED` tiers. |
| 4.4 | `app/src/main/java/com/jarvis/assistant/session/SessionOrchestrator.kt` | No global kill switch across notification, UI, hardware key, and voice. | Add persistent notification action `"Stop JARVIS"`, in-app Stop button, volume-down long press in `JarvisAccessibilityService`, and spoken `"stop"` / `"cancel"` / `"never mind"` cancellation within 300 ms. |

---

## 5. Concurrency, Lifecycle & Reliability Bugs

| # | Location | Issue | Planned Fix |
|---|----------|-------|-------------|
| 5.1 | `app/src/main/java/com/jarvis/assistant/session/SessionOrchestrator.kt:100-143` | Race condition between `startSession()` and `endSession()` if `endSession()` is called before `sessionJob` is assigned. | Protect state transitions and `sessionJob` lifecycle with a single-owner state machine / lock (`Mutex` or synchronized `stateLock`), ensuring no overlapping sessions or leaked coroutines. |
| 5.2 | `app/src/main/java/com/jarvis/assistant/session/SessionOrchestrator.kt:122,138` | `withContext(NonCancellable) { cleanup() }` runs blocking native `release()` calls inside `NonCancellable`, risking >300ms kill-switch stalls. | Decouple fast cancellation (`abort()` + `tts.stop()` + state reset within <300ms) from warm-model retention; keep `NonCancellable` minimal and non-blocking. |
| 5.3 | `app/src/main/java/com/jarvis/assistant/audio/Earcon.kt:12` | `Thread.sleep(130)` blocks calling thread inside coroutine. | Use non-blocking coroutine `delay` or async tone playback. |
| 5.4 | `app/src/main/java/com/jarvis/assistant/audio/AudioRecorder.kt` & `SherpaPiperTtsEngine.kt` | No `AudioManager` audio focus management; media continues playing during listening/speaking. No Bluetooth/headset mic routing. | Add `AudioFocusHelper` (duck/pause on session start, restore on end) and preferred communication/Bluetooth mic device routing. |
| 5.5 | `app/src/main/java/com/jarvis/assistant/session/SessionOrchestrator.kt` | No mid-session permission revocation check if `RECORD_AUDIO` is revoked externally. | Check `RECORD_AUDIO` before recording and handle revocation cleanly with `SessionState.Error` / spoken notice. |
| 5.6 | `app/src/main/java/com/jarvis/assistant/accessibility/JarvisAccessibilityService.kt:212-319` | `showConsentOverlay` uses `CountDownLatch.await(1, TimeUnit.SECONDS)` which can block caller thread. | Keep timeout bounded and ensure main-thread dispatch does not deadlock. |
| 5.7 | `app/src/main/java/com/jarvis/assistant/JarvisApp.kt` & `error/ErrorReporter.kt` | No global uncaught-exception handler; no in-memory Diagnostics screen (error codes, latencies, RAM, wake status). | Add `CrashHandler` logging only error code + stack summary (never user content) and recovering UI; add debug-only in-memory `Diagnostics` store and screen. |
