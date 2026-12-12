#include <jni.h>
#include <atomic>
#include <mutex>
#include <string>
#include <cstring>
#include "whisper.h"

namespace {

struct WhisperHandle {
    struct whisper_context * ctx = nullptr;
    std::atomic<bool> abortFlag{false};
    std::mutex inferMutex;
};

void noop_log_callback(enum ggml_log_level, const char *, void *) {
    // Never log transcripts or model internals.
}

bool abort_callback(void * user_data) {
    auto * handle = static_cast<WhisperHandle *>(user_data);
    return handle->abortFlag.load(std::memory_order_relaxed);
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_jarvis_whisper_WhisperNative_nativeBuildInfo(
        JNIEnv * env,
        jobject /* thiz */) {
#ifdef NDEBUG
    const char * ndebug = "NDEBUG";
#else
    const char * ndebug = "DEBUG_ASSERT";
#endif
#if defined(__ARM_FEATURE_DOTPROD) && defined(__ARM_FEATURE_FP16_VECTOR_ARITHMETIC)
    const char * isa = "armv8.2a+fp16+dotprod";
#elif defined(__ARM_NEON)
    const char * isa = "neon";
#else
    const char * isa = "generic";
#endif
    std::string info = std::string("whisper:") + ndebug + ":" + isa;
    return env->NewStringUTF(info.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_jarvis_whisper_WhisperNative_nativeLoad(
        JNIEnv * env,
        jobject /* thiz */,
        jstring modelPath) {
    if (modelPath == nullptr) {
        return 0;
    }
    const char * path = env->GetStringUTFChars(modelPath, nullptr);
    if (path == nullptr) {
        return 0;
    }

    whisper_log_set(noop_log_callback, nullptr);

    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;

    struct whisper_context * ctx = whisper_init_from_file_with_params(path, cparams);
    env->ReleaseStringUTFChars(modelPath, path);

    if (ctx == nullptr) {
        return 0;
    }

    auto * handle = new WhisperHandle();
    handle->ctx = ctx;
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT jstring JNICALL
Java_com_jarvis_whisper_WhisperNative_nativeTranscribe(
        JNIEnv * env,
        jobject /* thiz */,
        jlong handlePtr,
        jfloatArray pcmFloat,
        jint numThreads,
        jstring language) {
    if (handlePtr == 0 || pcmFloat == nullptr) {
        return env->NewStringUTF("");
    }
    auto * handle = reinterpret_cast<WhisperHandle *>(handlePtr);
    std::lock_guard<std::mutex> lock(handle->inferMutex);

    if (handle->ctx == nullptr) {
        return env->NewStringUTF("");
    }

    handle->abortFlag.store(false, std::memory_order_relaxed);

    jsize len = env->GetArrayLength(pcmFloat);
    jfloat * samples = env->GetFloatArrayElements(pcmFloat, nullptr);
    if (samples == nullptr) {
        return env->NewStringUTF("");
    }

    std::string langStr = "en";
    if (language != nullptr) {
        const char * langChars = env->GetStringUTFChars(language, nullptr);
        if (langChars != nullptr) {
            if (std::strlen(langChars) > 0) {
                langStr = langChars;
            }
            env->ReleaseStringUTFChars(language, langChars);
        }
    }

    struct whisper_full_params wparams = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wparams.language = langStr.c_str();
    wparams.detect_language = (langStr == "auto");
    wparams.translate = false;
    wparams.no_context = true;
    wparams.single_segment = false;
    wparams.n_threads = numThreads > 0 ? numThreads : 4;
    wparams.print_special = false;
    wparams.print_progress = false;
    wparams.print_realtime = false;
    wparams.print_timestamps = false;
    wparams.temperature = 0.0f;
    wparams.no_speech_thold = 0.6f;
    wparams.abort_callback = abort_callback;
    wparams.abort_callback_user_data = handle;

    int rc = whisper_full(handle->ctx, wparams, samples, len);
    env->ReleaseFloatArrayElements(pcmFloat, samples, JNI_ABORT);

    if (rc != 0 || handle->abortFlag.load(std::memory_order_relaxed)) {
        return env->NewStringUTF("");
    }

    std::string result;
    int n_segments = whisper_full_n_segments(handle->ctx);
    for (int i = 0; i < n_segments; ++i) {
        const char * seg = whisper_full_get_segment_text(handle->ctx, i);
        if (seg != nullptr) {
            result += seg;
        }
    }

    return env->NewStringUTF(result.c_str());
}

JNIEXPORT void JNICALL
Java_com_jarvis_whisper_WhisperNative_nativeAbort(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jlong handlePtr) {
    if (handlePtr == 0) {
        return;
    }
    auto * handle = reinterpret_cast<WhisperHandle *>(handlePtr);
    handle->abortFlag.store(true, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_jarvis_whisper_WhisperNative_nativeRelease(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jlong handlePtr) {
    if (handlePtr == 0) {
        return;
    }
    auto * handle = reinterpret_cast<WhisperHandle *>(handlePtr);
    handle->abortFlag.store(true, std::memory_order_relaxed);
    {
        std::lock_guard<std::mutex> lock(handle->inferMutex);
        if (handle->ctx != nullptr) {
            whisper_free(handle->ctx);
            handle->ctx = nullptr;
        }
    }
    delete handle;
}

} // extern "C"
