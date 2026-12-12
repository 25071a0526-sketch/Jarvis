#include <jni.h>
#include <algorithm>
#include <atomic>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"

namespace {

std::once_flag g_backendOnce;

struct LlamaHandle {
    struct llama_model * model = nullptr;
    struct llama_context * ctx = nullptr;
    std::vector<llama_token> cachedTokens;
    std::atomic<bool> abortFlag{false};
    std::mutex inferMutex;
};

void noop_log_callback(enum ggml_log_level, const char *, void *) {
    // Never log prompts or model outputs.
}

bool abort_callback(void * user_data) {
    auto * handle = static_cast<LlamaHandle *>(user_data);
    return handle->abortFlag.load(std::memory_order_relaxed);
}

std::vector<llama_token> tokenize_text(
        const struct llama_vocab * vocab,
        const std::string & text,
        bool add_special,
        bool parse_special) {
    int32_t n_tokens = -llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()), nullptr, 0, add_special, parse_special);
    if (n_tokens <= 0) {
        return {};
    }
    std::vector<llama_token> tokens(static_cast<size_t>(n_tokens));
    int32_t rc = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()), tokens.data(), n_tokens, add_special, parse_special);
    if (rc < 0) {
        return {};
    }
    return tokens;
}

jstring generate_internal(
        JNIEnv * env,
        jlong handlePtr,
        jstring prompt,
        jstring grammarStr,
        jint maxTokens,
        jobject tokenCallback) {
    if (handlePtr == 0 || prompt == nullptr || grammarStr == nullptr) {
        return env->NewStringUTF("");
    }
    auto * handle = reinterpret_cast<LlamaHandle *>(handlePtr);
    std::lock_guard<std::mutex> lock(handle->inferMutex);

    if (handle->ctx == nullptr || handle->model == nullptr) {
        return env->NewStringUTF("");
    }

    handle->abortFlag.store(false, std::memory_order_relaxed);

    const char * promptChars = env->GetStringUTFChars(prompt, nullptr);
    const char * grammarChars = env->GetStringUTFChars(grammarStr, nullptr);
    if (promptChars == nullptr || grammarChars == nullptr) {
        if (promptChars != nullptr) env->ReleaseStringUTFChars(prompt, promptChars);
        if (grammarChars != nullptr) env->ReleaseStringUTFChars(grammarStr, grammarChars);
        return env->NewStringUTF("");
    }
    std::string promptStr(promptChars);
    std::string grammar(grammarChars);
    env->ReleaseStringUTFChars(prompt, promptChars);
    env->ReleaseStringUTFChars(grammarStr, grammarChars);

    const struct llama_vocab * vocab = llama_model_get_vocab(handle->model);
    std::vector<llama_token> promptTokens = tokenize_text(vocab, promptStr, false, true);
    if (promptTokens.empty()) {
        return env->NewStringUTF("");
    }

    const int32_t nCtx = static_cast<int32_t>(llama_n_ctx(handle->ctx));
    const int32_t nBatch = static_cast<int32_t>(llama_n_batch(handle->ctx));
    if (static_cast<int32_t>(promptTokens.size()) >= nCtx) {
        return env->NewStringUTF("");
    }

    // Prompt-prefix KV caching: reuse the longest matching token prefix.
    size_t commonLen = 0;
    const size_t maxMatch = std::min(handle->cachedTokens.size(), promptTokens.size());
    while (commonLen < maxMatch && handle->cachedTokens[commonLen] == promptTokens[commonLen]) {
        commonLen++;
    }
    // Ensure at least 1 token is decoded so logits are valid at the end of the prompt.
    if (commonLen == promptTokens.size() && commonLen > 0) {
        commonLen--;
    }

    llama_memory_t mem = llama_get_memory(handle->ctx);
    if (commonLen == 0) {
        llama_memory_clear(mem, true);
        handle->cachedTokens.clear();
    } else if (commonLen < handle->cachedTokens.size()) {
        if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(commonLen), -1)) {
            llama_memory_clear(mem, true);
            handle->cachedTokens.clear();
            commonLen = 0;
        } else {
            handle->cachedTokens.resize(commonLen);
        }
    }

    // Decode only the uncached prompt suffix in n_batch chunks.
    for (size_t offset = commonLen; offset < promptTokens.size(); offset += static_cast<size_t>(nBatch)) {
        if (handle->abortFlag.load(std::memory_order_relaxed)) {
            return env->NewStringUTF("");
        }
        int32_t chunkLen = static_cast<int32_t>(
                std::min<size_t>(static_cast<size_t>(nBatch), promptTokens.size() - offset));
        struct llama_batch batch = llama_batch_get_one(promptTokens.data() + offset, chunkLen);
        if (llama_decode(handle->ctx, batch) != 0) {
            llama_memory_clear(mem, true);
            handle->cachedTokens.clear();
            return env->NewStringUTF("");
        }
    }
    handle->cachedTokens = promptTokens;

    struct llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    struct llama_sampler * smpl = llama_sampler_chain_init(sparams);
    struct llama_sampler * grammarSampler = llama_sampler_init_grammar(vocab, grammar.c_str(), "root");
    if (grammarSampler == nullptr) {
        llama_sampler_free(smpl);
        return env->NewStringUTF("");
    }
    llama_sampler_chain_add(smpl, grammarSampler);
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());

    jmethodID onTokenMethod = nullptr;
    if (tokenCallback != nullptr) {
        jclass cbClass = env->GetObjectClass(tokenCallback);
        if (cbClass != nullptr) {
            onTokenMethod = env->GetMethodID(cbClass, "onToken", "(Ljava/lang/String;)V");
            env->DeleteLocalRef(cbClass);
        }
    }

    std::string output;
    char pieceBuf[256];

    for (int i = 0; i < maxTokens; ++i) {
        if (handle->abortFlag.load(std::memory_order_relaxed)) {
            break;
        }
        llama_token newToken = llama_sampler_sample(smpl, handle->ctx, -1);
        if (llama_vocab_is_eog(vocab, newToken)) {
            break;
        }
        int32_t n = llama_token_to_piece(vocab, newToken, pieceBuf, sizeof(pieceBuf), 0, false);
        if (n > 0) {
            std::string piece(pieceBuf, static_cast<size_t>(n));
            output.append(piece);
            if (onTokenMethod != nullptr && tokenCallback != nullptr) {
                jstring jPiece = env->NewStringUTF(piece.c_str());
                if (jPiece != nullptr) {
                    env->CallVoidMethod(tokenCallback, onTokenMethod, jPiece);
                    env->DeleteLocalRef(jPiece);
                    if (env->ExceptionCheck()) {
                        env->ExceptionClear();
                    }
                }
            }
        }

        if (handle->abortFlag.load(std::memory_order_relaxed)) {
            break;
        }

        struct llama_batch nextBatch = llama_batch_get_one(&newToken, 1);
        if (llama_decode(handle->ctx, nextBatch) != 0) {
            break;
        }
        if (static_cast<int32_t>(handle->cachedTokens.size()) + 1 < nCtx) {
            handle->cachedTokens.push_back(newToken);
        }
    }

    llama_sampler_free(smpl);
    return env->NewStringUTF(output.c_str());
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_jarvis_llama_LlamaNative_nativeBuildInfo(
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
    std::string info = std::string("llama:") + ndebug + ":" + isa;
    return env->NewStringUTF(info.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_jarvis_llama_LlamaNative_nativeLoad(
        JNIEnv * env,
        jobject /* thiz */,
        jstring modelPath,
        jint nCtx,
        jint nBatch,
        jint nThreads) {
    if (modelPath == nullptr) {
        return 0;
    }
    const char * path = env->GetStringUTFChars(modelPath, nullptr);
    if (path == nullptr) {
        return 0;
    }

    std::call_once(g_backendOnce, []() {
        llama_log_set(noop_log_callback, nullptr);
        llama_backend_init();
    });

    struct llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    mparams.load_mode = LLAMA_LOAD_MODE_MMAP;

    struct llama_model * model = llama_model_load_from_file(path, mparams);
    env->ReleaseStringUTFChars(modelPath, path);

    if (model == nullptr) {
        return 0;
    }

    auto * handle = new LlamaHandle();
    handle->model = model;

    struct llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(nCtx);
    cparams.n_batch = static_cast<uint32_t>(nBatch);
    cparams.n_threads = nThreads;
    cparams.n_threads_batch = nThreads;
    cparams.abort_callback = abort_callback;
    cparams.abort_callback_data = handle;

    struct llama_context * ctx = llama_init_from_model(model, cparams);
    if (ctx == nullptr) {
        llama_model_free(model);
        delete handle;
        return 0;
    }

    handle->ctx = ctx;
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT jint JNICALL
Java_com_jarvis_llama_LlamaNative_nativeCountTokens(
        JNIEnv * env,
        jobject /* thiz */,
        jlong handlePtr,
        jstring text) {
    if (handlePtr == 0 || text == nullptr) {
        return 0;
    }
    auto * handle = reinterpret_cast<LlamaHandle *>(handlePtr);
    std::lock_guard<std::mutex> lock(handle->inferMutex);
    if (handle->model == nullptr) {
        return 0;
    }
    const char * str = env->GetStringUTFChars(text, nullptr);
    if (str == nullptr) {
        return 0;
    }
    const struct llama_vocab * vocab = llama_model_get_vocab(handle->model);
    std::vector<llama_token> tokens = tokenize_text(vocab, std::string(str), false, true);
    env->ReleaseStringUTFChars(text, str);
    return static_cast<jint>(tokens.size());
}

JNIEXPORT jstring JNICALL
Java_com_jarvis_llama_LlamaNative_nativeGenerate(
        JNIEnv * env,
        jobject /* thiz */,
        jlong handlePtr,
        jstring prompt,
        jstring grammarStr,
        jint maxTokens) {
    return generate_internal(env, handlePtr, prompt, grammarStr, maxTokens, nullptr);
}

JNIEXPORT jstring JNICALL
Java_com_jarvis_llama_LlamaNative_nativeGenerateStreaming(
        JNIEnv * env,
        jobject /* thiz */,
        jlong handlePtr,
        jstring prompt,
        jstring grammarStr,
        jint maxTokens,
        jobject tokenCallback) {
    return generate_internal(env, handlePtr, prompt, grammarStr, maxTokens, tokenCallback);
}

JNIEXPORT void JNICALL
Java_com_jarvis_llama_LlamaNative_nativeAbort(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jlong handlePtr) {
    if (handlePtr == 0) {
        return;
    }
    auto * handle = reinterpret_cast<LlamaHandle *>(handlePtr);
    handle->abortFlag.store(true, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_jarvis_llama_LlamaNative_nativeRelease(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jlong handlePtr) {
    if (handlePtr == 0) {
        return;
    }
    auto * handle = reinterpret_cast<LlamaHandle *>(handlePtr);
    handle->abortFlag.store(true, std::memory_order_relaxed);
    {
        std::lock_guard<std::mutex> lock(handle->inferMutex);
        handle->cachedTokens.clear();
        if (handle->ctx != nullptr) {
            llama_free(handle->ctx);
            handle->ctx = nullptr;
        }
        if (handle->model != nullptr) {
            llama_model_free(handle->model);
            handle->model = nullptr;
        }
    }
    delete handle;
}

} // extern "C"
