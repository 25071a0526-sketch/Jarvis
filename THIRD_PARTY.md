# Third-Party Dependencies (Pinned)

| Component | Repository | Tag / Version | Commit | Location |
|---|---|---|---|---|
| whisper.cpp | https://github.com/ggml-org/whisper.cpp | `v1.9.6` | `96ec4d9823e9d0211944172da35f9f29134af990` | `third_party/whisper.cpp` |
| llama.cpp | https://github.com/ggml-org/llama.cpp | `v1.1.0` | `171527522610996f5f0acf12334e185156ca8f44` | `third_party/llama.cpp` |
| sherpa-onnx | https://github.com/k2-fsa/sherpa-onnx | `v2.0.3` | `38016c6e0622e90bf417c35e8b47e0eb805af417` | `app/libs/sherpa-onnx-2.0.3.jar`, `app/src/main/jniLibs/arm64-v8a/libsherpa-onnx-jni.so` (static-linked ORT 1.28.2) |
| openwakeword-android-kt | https://github.com/Re-MENTIA/openwakeword-android-kt | `0.1.5` (`xyz.rementia:openwakeword:0.1.5`) | Maven Central release | Gradle dependency (brings transitive `com.microsoft.onnxruntime:onnxruntime-android:1.18.0`) |
| JUnit 4 | https://junit.org/junit4/ | `4.13.2` (`junit:junit:4.13.2`) | Maven Central | Unit test dependency (`testImplementation`) |
| kotlinx-coroutines-test | https://github.com/Kotlin/kotlinx.coroutines | `1.9.0` (`org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0`) | Maven Central | Test dependency (`testImplementation`, `androidTestImplementation`) |
| AndroidX Test & Espresso | https://developer.android.com/jetpack/androidx/releases/test | `androidx.test.ext:junit:1.2.1`, `runner:1.6.2`, `rules:1.6.1`, `espresso-core:3.6.1`, `ui-test-junit4` (BOM) | Google Maven | Instrumentation test dependencies (`androidTestImplementation`) |

## Packaging & API Notes
- **Duplicate `libonnxruntime.so` / symbol version mismatch:** `sherpa-onnx` `v2.0.3` shared `libonnxruntime.so` exports `OrtGetApiBase@@VERS_1.28.2`, whereas `com.microsoft.onnxruntime:onnxruntime-android:1.18.0` (transitive from `xyz.rementia:openwakeword:0.1.5`) exports `OrtGetApiBase@@VERS_1.18.0` required by `libonnxruntime4j_jni.so`. Using `pickFirsts` on the shared `libonnxruntime.so` caused `UnsatisfiedLinkError: cannot locate symbol "OrtGetApiBase"` at runtime. Resolved by using `sherpa-onnx-static-link-onnxruntime-2.0.3.aar`'s `libsherpa-onnx-jni.so` (ORT 1.28.2 statically linked) in `app/src/main/jniLibs/arm64-v8a/` so `onnxruntime-android:1.18.0` provides `libonnxruntime.so` without symbol collision, while keeping `pickFirsts += "lib/arm64-v8a/libonnxruntime.so"` in `app/build.gradle.kts`. Both ONNX runtimes remain present.
- **`openwakeword:0.1.5` API vs prompt assumptions:**
  - `ParallelWakeWordEngine` takes `(context, models, detectionMode, detectionCooldownMs, maxConcurrentModels, scope)` and does **not** accept support-model path parameters. Its `MelSpectrogram` and `EmbeddingModel` load `"melspectrogram.onnx"` and `"embedding_model.onnx"` directly from `AssetManager` root, and `OnnxModelRunner` loads `WakeWordModel.modelPath` via `AssetManager.open(modelPath)` (asset-relative, e.g. `"wakewords/hey_jarvis.onnx"`).
  - `app/build.gradle.kts` includes `src/main/assets/wakewords` in `sourceSets.main.assets.srcDirs` alongside `src/main/assets` so `melspectrogram.onnx` and `embedding_model.onnx` are readable at `assets/` root without duplicating human-placed files, while `assets/wakewords/` remains discoverable via `AssetManager.list("wakewords")`.
  - `WakeWordDetection` exposes `model: WakeWordModel`, `score: Float`, `timestamp: Long`.
