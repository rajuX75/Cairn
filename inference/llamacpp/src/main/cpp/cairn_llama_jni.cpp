#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <mutex>
#include <string>
#include <vector>

#if CAIRN_HAS_LLAMA_CPP
#include "llama.h"
#include "ggml-backend.h"
#endif

namespace {

constexpr const char* kLogTag = "CairnLlamaJni";
constexpr uint32_t kGgufMagic = 0x46554747U; // "GGUF" little-endian
constexpr uint32_t kMinGgufVersion = 2U;
constexpr uint32_t kMaxGgufVersion = 3U;
constexpr uint64_t kMaxSaneTensorCount = 1000000ULL;
constexpr uint64_t kMaxSaneKvCount = 1000000ULL;
constexpr uint32_t kMinCtx = 256U;
constexpr uint32_t kMaxCtx = 32768U;
constexpr uint32_t kDefaultBatchSize = 512U;
constexpr uint32_t kMaxUbatchSize = 256U;
constexpr int32_t kMinThreads = 1;
constexpr int32_t kMaxThreads = 16;

// Error codes returned by nativeGenerate (negative values).
constexpr jint kErrInvalidArgs = -1;
constexpr jint kErrUnloaded = -2;
constexpr jint kErrPromptString = -3;
constexpr jint kErrCallbackMissing = -4;
constexpr jint kErrTokenizeFailed = -5;
constexpr jint kErrDecodeFailed = -6;
constexpr jint kErrBatchUnavailable = -7;

struct GgufHeader {
    uint32_t version = 0;
    uint64_t tensor_count = 0;
    uint64_t kv_count = 0;
    uint64_t file_size = 0;
};

struct NativeHandle {
    std::mutex mutex;
    std::atomic<bool> stop_requested{false};
    std::atomic<bool> unloaded{false};
    bool reuse_prefix = true;
    uint32_t n_ctx = 2048;
    uint32_t n_batch = kDefaultBatchSize;
#if CAIRN_HAS_LLAMA_CPP
    std::vector<llama_token> cached_tokens;
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    llama_batch batch{};
    bool batch_initialized = false;
#endif
};

#if CAIRN_HAS_LLAMA_CPP
std::once_flag g_backend_init_once;
#endif

std::mutex g_last_error_mutex;
std::string g_last_load_error;

void setLastLoadError(const std::string& msg) {
    std::lock_guard<std::mutex> lock(g_last_error_mutex);
    g_last_load_error = msg;
}

std::string getLastLoadErrorCopy() {
    std::lock_guard<std::mutex> lock(g_last_error_mutex);
    return g_last_load_error;
}

#if CAIRN_HAS_LLAMA_CPP

void cairnLlamaLogCallback(enum ggml_log_level level, const char* text, void*) {
    if (text == nullptr) return;
    if (level == GGML_LOG_LEVEL_ERROR) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "%s", text);
    } else if (level == GGML_LOG_LEVEL_WARN) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "%s", text);
    }
    // Intentionally suppress DEBUG/INFO/CONT logs to avoid noisy logcat or leaking prompt details.
}

bool abortDecodeCallback(void* user_data) {
    auto* stop_flag = static_cast<std::atomic<bool>*>(user_data);
    return stop_flag != nullptr && stop_flag->load(std::memory_order_relaxed);
}

void ensureBackendInitialized() {
    std::call_once(g_backend_init_once, []() {
        llama_log_set(cairnLlamaLogCallback, nullptr);
        llama_backend_init();
    });
}

void setBatchToken(
    llama_batch& batch,
    int32_t idx,
    llama_token id,
    llama_pos pos,
    llama_seq_id seq_id,
    bool emit_logits
) {
    batch.token[idx] = id;
    batch.pos[idx] = pos;
    batch.n_seq_id[idx] = 1;
    batch.seq_id[idx][0] = seq_id;
    batch.logits[idx] = emit_logits ? 1 : 0;
}

bool decodeRange(
    NativeHandle* handle,
    const std::vector<llama_token>& tokens,
    size_t start_index,
    bool logits_on_last
) {
    if (start_index >= tokens.size()) return true;
    const size_t total = tokens.size();
    size_t cursor = start_index;

    while (cursor < total) {
        if (handle->stop_requested.load(std::memory_order_relaxed)) {
            return false;
        }
        const size_t chunk = std::min(static_cast<size_t>(handle->n_batch), total - cursor);
        handle->batch.n_tokens = static_cast<int32_t>(chunk);
        for (size_t i = 0; i < chunk; ++i) {
            const size_t pos = cursor + i;
            const bool need_logits = logits_on_last && (pos + 1 == total);
            setBatchToken(
                handle->batch,
                static_cast<int32_t>(i),
                tokens[pos],
                static_cast<llama_pos>(pos),
                0,
                need_logits
            );
        }
        const int32_t rc = llama_decode(handle->ctx, handle->batch);
        if (rc != 0) {
            if (!handle->stop_requested.load(std::memory_order_relaxed)) {
                __android_log_print(ANDROID_LOG_ERROR, kLogTag, "llama_decode failed with code %d", rc);
            }
            return false;
        }
        cursor += chunk;
    }
    return true;
}

std::string readModelMetaString(const llama_model* model, const char* key) {
    if (model == nullptr || key == nullptr) return {};
    char buf[512];
    const int32_t len = llama_model_meta_val_str(model, key, buf, sizeof(buf));
    if (len <= 0) return {};
    const size_t safe_len = std::min(static_cast<size_t>(len), sizeof(buf) - 1);
    return std::string(buf, safe_len);
}

std::string buildBackendInfoString() {
#if defined(__aarch64__)
    const char* arch = "arm64-v8a";
#elif defined(__x86_64__)
    const char* arch = "x86_64";
#else
    const char* arch = "unknown";
#endif
    std::string info = "llama.cpp b5120 (CPU/";
    info += arch;
#if defined(__ARM_NEON)
    info += " NEON";
#endif
#if defined(__ARM_FEATURE_DOTPROD)
    info += " DotProd";
#endif
#if defined(__ARM_FEATURE_FP16_VECTOR_ARITHMETIC)
    info += " FP16";
#endif
#if defined(__AVX2__)
    info += " AVX2";
#endif
    info += ")";
    return info;
}

llama_context* createContextWithKvFallback(
    llama_model* model,
    NativeHandle* handle,
    int32_t n_threads,
    jint kv_cache_ordinal
) {
    auto makeParams = [&](bool use_quantized_kv, bool use_flash_attn, uint32_t batch_size) -> llama_context_params {
        llama_context_params cparams = llama_context_default_params();
        cparams.n_ctx = handle->n_ctx;
        cparams.n_batch = batch_size;
        cparams.n_ubatch = std::min(batch_size, kMaxUbatchSize);
        cparams.n_seq_max = 1;
        cparams.n_threads = n_threads;
        cparams.n_threads_batch = n_threads;
        cparams.no_perf = true;
        cparams.abort_callback = abortDecodeCallback;
        cparams.abort_callback_data = &handle->stop_requested;

        if (use_quantized_kv && kv_cache_ordinal == 1) {
            cparams.type_k = GGML_TYPE_Q8_0;
            cparams.type_v = GGML_TYPE_Q8_0;
            cparams.flash_attn = use_flash_attn;
        } else if (use_quantized_kv && kv_cache_ordinal == 2) {
            cparams.type_k = GGML_TYPE_Q4_0;
            cparams.type_v = GGML_TYPE_Q4_0;
            cparams.flash_attn = use_flash_attn;
        } else {
            cparams.type_k = GGML_TYPE_F16;
            cparams.type_v = GGML_TYPE_F16;
            cparams.flash_attn = false;
        }
        return cparams;
    };

    const bool wants_quant_kv = (kv_cache_ordinal == 1 || kv_cache_ordinal == 2);
    llama_context* ctx = llama_init_from_model(model, makeParams(wants_quant_kv, wants_quant_kv, handle->n_batch));
    if (ctx == nullptr && wants_quant_kv) {
        __android_log_print(
            ANDROID_LOG_WARN,
            kLogTag,
            "Quantized KV cache init with flash_attn failed (ordinal=%d); retrying without flash_attn",
            kv_cache_ordinal
        );
        ctx = llama_init_from_model(model, makeParams(true, false, handle->n_batch));
    }
    if (ctx == nullptr && wants_quant_kv) {
        __android_log_print(
            ANDROID_LOG_WARN,
            kLogTag,
            "Quantized KV cache init failed (ordinal=%d); falling back to F16 KV cache",
            kv_cache_ordinal
        );
        ctx = llama_init_from_model(model, makeParams(false, false, handle->n_batch));
    }
    if (ctx == nullptr && handle->n_batch > 128U) {
        const uint32_t small_batch = 128U;
        __android_log_print(
            ANDROID_LOG_WARN,
            kLogTag,
            "F16 KV cache init failed at n_batch=%u; retrying with n_batch=%u",
            handle->n_batch,
            small_batch
        );
        ctx = llama_init_from_model(model, makeParams(false, false, small_batch));
        if (ctx != nullptr) {
            handle->n_batch = small_batch;
        }
    }
    return ctx;
}
#endif

bool readExactU32(std::ifstream& in, uint32_t& out) {
    uint8_t buf[4];
    if (!in.read(reinterpret_cast<char*>(buf), sizeof(buf))) {
        return false;
    }
    out = static_cast<uint32_t>(buf[0]) |
          (static_cast<uint32_t>(buf[1]) << 8U) |
          (static_cast<uint32_t>(buf[2]) << 16U) |
          (static_cast<uint32_t>(buf[3]) << 24U);
    return true;
}

bool readExactU64(std::ifstream& in, uint64_t& out) {
    uint8_t buf[8];
    if (!in.read(reinterpret_cast<char*>(buf), sizeof(buf))) {
        return false;
    }
    out = static_cast<uint64_t>(buf[0]) |
          (static_cast<uint64_t>(buf[1]) << 8U) |
          (static_cast<uint64_t>(buf[2]) << 16U) |
          (static_cast<uint64_t>(buf[3]) << 24U) |
          (static_cast<uint64_t>(buf[4]) << 32U) |
          (static_cast<uint64_t>(buf[5]) << 40U) |
          (static_cast<uint64_t>(buf[6]) << 48U) |
          (static_cast<uint64_t>(buf[7]) << 56U);
    return true;
}

bool isSafeModelPath(const std::string& path) {
    if (path.empty() || path.find("..") != std::string::npos) {
        return false;
    }
    for (unsigned char c : path) {
        if (c < 0x20U) return false;
    }
    return true;
}

bool parseGgufHeader(const std::string& path, GgufHeader& header, std::string& error_out) {
    if (!isSafeModelPath(path)) {
        error_out = "Rejected unsafe or empty model path";
        return false;
    }
    std::ifstream file(path, std::ios::binary | std::ios::ate);
    if (!file.is_open()) {
        error_out = "Unable to open GGUF file";
        return false;
    }
    const std::streampos end_pos = file.tellg();
    if (end_pos < 24) {
        error_out = "File smaller than 24-byte GGUF header";
        return false;
    }
    header.file_size = static_cast<uint64_t>(end_pos);
    file.seekg(0, std::ios::beg);

    uint32_t magic = 0;
    if (!readExactU32(file, magic) || magic != kGgufMagic) {
        error_out = "Invalid GGUF magic header";
        return false;
    }
    if (!readExactU32(file, header.version) ||
        header.version < kMinGgufVersion ||
        header.version > kMaxGgufVersion) {
        error_out = "Unsupported GGUF version";
        return false;
    }
    if (!readExactU64(file, header.tensor_count) || header.tensor_count > kMaxSaneTensorCount) {
        error_out = "Invalid GGUF tensor count";
        return false;
    }
    if (!readExactU64(file, header.kv_count) || header.kv_count > kMaxSaneKvCount) {
        error_out = "Invalid GGUF metadata KV count";
        return false;
    }
    return true;
}

void releaseHandleResources(NativeHandle* handle) {
    if (handle == nullptr) return;
    handle->stop_requested.store(true, std::memory_order_release);
    std::lock_guard<std::mutex> lock(handle->mutex);
    if (handle->unloaded.exchange(true, std::memory_order_acq_rel)) return;
#if CAIRN_HAS_LLAMA_CPP
    handle->cached_tokens.clear();
    if (handle->batch_initialized) {
        llama_batch_free(handle->batch);
        handle->batch_initialized = false;
    }
    if (handle->ctx != nullptr) {
        llama_free(handle->ctx);
        handle->ctx = nullptr;
    }
    if (handle->model != nullptr) {
        llama_model_free(handle->model);
        handle->model = nullptr;
    }
#endif
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_cairn_inference_llamacpp_LlamaCppNativeBridge_nativeIsLlamaCppCompiled(
    JNIEnv*,
    jobject
) {
#if CAIRN_HAS_LLAMA_CPP
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jstring JNICALL
Java_com_cairn_inference_llamacpp_LlamaCppNativeBridge_nativeGetBackendInfo(
    JNIEnv* env,
    jobject
) {
#if CAIRN_HAS_LLAMA_CPP
    const std::string info = buildBackendInfoString();
    return env->NewStringUTF(info.c_str());
#else
    const char* info = "JNI bridge active; llama.cpp sources not vendored yet (see docs/NATIVE_VERSIONS.md)";
    return env->NewStringUTF(info);
#endif
}

JNIEXPORT jlongArray JNICALL
Java_com_cairn_inference_llamacpp_LlamaCppNativeBridge_nativeInspectGgufHeader(
    JNIEnv* env,
    jobject,
    jstring jpath
) {
    if (jpath == nullptr) return nullptr;
    const char* path_chars = env->GetStringUTFChars(jpath, nullptr);
    if (path_chars == nullptr) return nullptr;
    std::string path(path_chars);
    env->ReleaseStringUTFChars(jpath, path_chars);

    GgufHeader header;
    std::string err;
    if (!parseGgufHeader(path, header, err)) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "GGUF header inspect failed: %s", err.c_str());
        return nullptr;
    }

    jlongArray result = env->NewLongArray(4);
    if (result == nullptr) return nullptr;
    jlong values[4] = {
        static_cast<jlong>(header.version),
        static_cast<jlong>(header.tensor_count),
        static_cast<jlong>(header.kv_count),
        static_cast<jlong>(header.file_size)
    };
    env->SetLongArrayRegion(result, 0, 4, values);
    return result;
}

JNIEXPORT jobjectArray JNICALL
Java_com_cairn_inference_llamacpp_LlamaCppNativeBridge_nativeGetLoadedMetadata(
    JNIEnv* env,
    jobject,
    jlong handle_ptr
) {
    if (handle_ptr == 0L) return nullptr;
#if CAIRN_HAS_LLAMA_CPP
    auto* handle = reinterpret_cast<NativeHandle*>(handle_ptr);
    std::lock_guard<std::mutex> lock(handle->mutex);
    if (handle->unloaded.load(std::memory_order_acquire) || handle->model == nullptr) {
        return nullptr;
    }

    const std::string arch = readModelMetaString(handle->model, "general.architecture");
    const int32_t ctx_train = llama_model_n_ctx_train(handle->model);
    const char* raw_template = llama_model_chat_template(handle->model, nullptr);
    const std::string chat_template = raw_template != nullptr ? std::string(raw_template) : std::string();
    char desc_buf[256];
    const int32_t desc_len = llama_model_desc(handle->model, desc_buf, sizeof(desc_buf));
    const std::string desc = desc_len > 0
        ? std::string(desc_buf, std::min(static_cast<size_t>(desc_len), sizeof(desc_buf) - 1))
        : std::string();

    jclass string_class = env->FindClass("java/lang/String");
    if (string_class == nullptr) return nullptr;
    jobjectArray result = env->NewObjectArray(4, string_class, nullptr);
    if (result == nullptr) return nullptr;

    const std::string ctx_str = ctx_train > 0 ? std::to_string(ctx_train) : "";
    const std::string fields[4] = { arch, ctx_str, chat_template, desc };
    for (jsize i = 0; i < 4; ++i) {
        jstring value = env->NewStringUTF(fields[i].c_str());
        if (value != nullptr) {
            env->SetObjectArrayElement(result, i, value);
            env->DeleteLocalRef(value);
        }
    }
    return result;
#else
    (void)env;
    return nullptr;
#endif
}

JNIEXPORT jstring JNICALL
Java_com_cairn_inference_llamacpp_LlamaCppNativeBridge_nativeGetLastLoadError(
    JNIEnv* env,
    jobject
) {
    const std::string err = getLastLoadErrorCopy();
    if (err.empty()) return nullptr;
    return env->NewStringUTF(err.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_cairn_inference_llamacpp_LlamaCppNativeBridge_nativeLoadModel(
    JNIEnv* env,
    jobject,
    jstring jpath,
    jint n_ctx,
    jint n_threads,
    jboolean use_mmap,
    jint n_gpu_layers,
    jint kv_cache_ordinal,
    jboolean reuse_prefix
) {
    setLastLoadError("");
    if (jpath == nullptr) {
        setLastLoadError("Model path argument was null.");
        return 0L;
    }
    const char* path_chars = env->GetStringUTFChars(jpath, nullptr);
    if (path_chars == nullptr) {
        setLastLoadError("Failed to read model path string across JNI.");
        return 0L;
    }
    std::string path(path_chars);
    env->ReleaseStringUTFChars(jpath, path_chars);

    GgufHeader header;
    std::string err;
    if (!parseGgufHeader(path, header, err)) {
        setLastLoadError("GGUF header validation failed: " + err);
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "GGUF validation failed: %s", err.c_str());
        return 0L;
    }

#if CAIRN_HAS_LLAMA_CPP
    ensureBackendInitialized();

    llama_model_params mparams = llama_model_default_params();
    mparams.use_mmap = (use_mmap == JNI_TRUE);
    mparams.use_mlock = false;
    mparams.n_gpu_layers = std::max(0, static_cast<int>(n_gpu_layers));

    llama_model* model = llama_model_load_from_file(path.c_str(), mparams);
    if (model == nullptr) {
        setLastLoadError(
            "llama_model_load_from_file failed. This GGUF architecture may be unsupported by llama.cpp b5120 "
            "or the file may be incomplete/corrupt."
        );
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "llama_model_load_from_file returned null");
        return 0L;
    }

    auto* handle = new NativeHandle();
    handle->reuse_prefix = (reuse_prefix == JNI_TRUE);
    const uint32_t requested_ctx = static_cast<uint32_t>(n_ctx > 0 ? n_ctx : 2048);
    const int32_t model_ctx_train = llama_model_n_ctx_train(model);
    uint32_t clamped_ctx = std::clamp(requested_ctx, kMinCtx, kMaxCtx);
    if (model_ctx_train > 0 && static_cast<uint32_t>(model_ctx_train) < clamped_ctx) {
        clamped_ctx = std::max(kMinCtx, static_cast<uint32_t>(model_ctx_train));
    }
    handle->n_ctx = clamped_ctx;
    handle->n_batch = std::min(kDefaultBatchSize, handle->n_ctx);
    handle->model = model;

    const int32_t threads = std::clamp(static_cast<int32_t>(n_threads), kMinThreads, kMaxThreads);
    llama_context* ctx = createContextWithKvFallback(model, handle, threads, kv_cache_ordinal);
    if (ctx == nullptr) {
        const std::string arch = readModelMetaString(model, "general.architecture");
        llama_model_free(model);
        delete handle;
        const std::string arch_label = arch.empty() ? "unknown" : arch;
        setLastLoadError(
            "llama_init_from_model failed for architecture '" + arch_label +
            "' at n_ctx=" + std::to_string(clamped_ctx) +
            " (mmap=" + (mparams.use_mmap ? "on" : "off") + "). "
            "Non-chat/ASR architectures or tight memory can cause context initialization to fail."
        );
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "llama_init_from_model returned null (arch=%s n_ctx=%u mmap=%d)",
            arch_label.c_str(),
            clamped_ctx,
            mparams.use_mmap ? 1 : 0
        );
        return 0L;
    }

    handle->ctx = ctx;
    handle->n_ctx = llama_n_ctx(ctx);
    handle->batch = llama_batch_init(static_cast<int32_t>(handle->n_batch), 0, 1);
    handle->batch_initialized = (handle->batch.token != nullptr);
    if (!handle->batch_initialized) {
        llama_free(ctx);
        llama_model_free(model);
        delete handle;
        setLastLoadError("llama_batch_init failed while allocating token buffer.");
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "llama_batch_init failed");
        return 0L;
    }

    __android_log_print(
        ANDROID_LOG_INFO,
        kLogTag,
        "Loaded GGUF v%u (%llu tensors) n_ctx=%u n_batch=%u threads=%d mmap=%d",
        header.version,
        static_cast<unsigned long long>(header.tensor_count),
        handle->n_ctx,
        handle->n_batch,
        threads,
        mparams.use_mmap ? 1 : 0
    );
    return reinterpret_cast<jlong>(handle);
#else
    (void)n_ctx;
    (void)n_threads;
    (void)use_mmap;
    (void)n_gpu_layers;
    (void)kv_cache_ordinal;
    (void)reuse_prefix;
    setLastLoadError("llama.cpp is not compiled into libcairn_llama.so (CAIRN_HAS_LLAMA_CPP=0).");
    __android_log_print(
        ANDROID_LOG_WARN,
        kLogTag,
        "nativeLoadModel rejected: llama.cpp is not vendored in third_party/llama.cpp"
    );
    return 0L;
#endif
}

JNIEXPORT jint JNICALL
Java_com_cairn_inference_llamacpp_LlamaCppNativeBridge_nativeGenerate(
    JNIEnv* env,
    jobject,
    jlong handle_ptr,
    jstring jprompt,
    jint max_tokens,
    jfloat temperature,
    jfloat top_p,
    jint top_k,
    jfloat repeat_penalty,
    jobject callback
) {
    if (handle_ptr == 0L || jprompt == nullptr || callback == nullptr) {
        return kErrInvalidArgs;
    }
    auto* handle = reinterpret_cast<NativeHandle*>(handle_ptr);
    handle->stop_requested.store(false, std::memory_order_release);

#if CAIRN_HAS_LLAMA_CPP
    std::lock_guard<std::mutex> lock(handle->mutex);
    if (handle->unloaded.load(std::memory_order_acquire) ||
        handle->model == nullptr ||
        handle->ctx == nullptr) {
        return kErrUnloaded;
    }
    if (!handle->batch_initialized) {
        return kErrBatchUnavailable;
    }

    const char* prompt_chars = env->GetStringUTFChars(jprompt, nullptr);
    if (prompt_chars == nullptr) return kErrPromptString;
    const jsize prompt_utf8_len = env->GetStringUTFLength(jprompt);
    std::string prompt(prompt_chars, static_cast<size_t>(std::max(0, prompt_utf8_len)));
    env->ReleaseStringUTFChars(jprompt, prompt_chars);

    jclass cb_class = env->GetObjectClass(callback);
    jmethodID on_token_bytes_method = env->GetMethodID(cb_class, "onTokenBytes", "([BI)Z");
    env->DeleteLocalRef(cb_class);
    if (on_token_bytes_method == nullptr) {
        env->ExceptionClear();
        return kErrCallbackMissing;
    }

    const llama_vocab* vocab = llama_model_get_vocab(handle->model);
    const bool add_bos = llama_vocab_get_add_bos(vocab);

    std::vector<llama_token> tokens(prompt.size() + 32);
    int32_t n_prompt = llama_tokenize(
        vocab,
        prompt.c_str(),
        static_cast<int32_t>(prompt.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        add_bos,
        true
    );
    if (n_prompt < 0) {
        tokens.resize(static_cast<size_t>(-n_prompt));
        n_prompt = llama_tokenize(
            vocab,
            prompt.c_str(),
            static_cast<int32_t>(prompt.size()),
            tokens.data(),
            static_cast<int32_t>(tokens.size()),
            add_bos,
            true
        );
    }
    if (n_prompt <= 0) return kErrTokenizeFailed;
    tokens.resize(static_cast<size_t>(n_prompt));

    const uint32_t ctx_limit = handle->n_ctx;
    const int32_t requested_max = max_tokens > 0 ? max_tokens : 256;
    const size_t min_generation_room = std::min<size_t>(static_cast<size_t>(requested_max), ctx_limit / 4U);
    const size_t max_prompt_tokens = ctx_limit > min_generation_room + 4U
        ? static_cast<size_t>(ctx_limit) - min_generation_room - 4U
        : static_cast<size_t>(ctx_limit) - 4U;

    // Defensive prompt truncation if tokenizer produced more tokens than estimated by Kotlin layer.
    if (tokens.size() > max_prompt_tokens && max_prompt_tokens >= 2) {
        const size_t keep_tail = max_prompt_tokens - (add_bos ? 1 : 0);
        std::vector<llama_token> trimmed;
        trimmed.reserve(max_prompt_tokens);
        if (add_bos) {
            trimmed.push_back(tokens.front());
        }
        trimmed.insert(trimmed.end(), tokens.end() - static_cast<std::ptrdiff_t>(keep_tail), tokens.end());
        tokens.swap(trimmed);
    }

    size_t common_prefix = 0;
    if (handle->reuse_prefix && !handle->cached_tokens.empty()) {
        const size_t limit = std::min(handle->cached_tokens.size(), tokens.size());
        while (common_prefix < limit && handle->cached_tokens[common_prefix] == tokens[common_prefix]) {
            common_prefix++;
        }
        // Always evaluate at least the final prompt token so logits are freshly computed.
        if (common_prefix == tokens.size() && !tokens.empty()) {
            common_prefix--;
        }
        if (common_prefix > 0) {
            const bool removed = llama_kv_self_seq_rm(
                handle->ctx,
                0,
                static_cast<llama_pos>(common_prefix),
                -1
            );
            if (!removed) {
                llama_kv_self_clear(handle->ctx);
                common_prefix = 0;
            }
        } else {
            llama_kv_self_clear(handle->ctx);
        }
    } else {
        llama_kv_self_clear(handle->ctx);
    }

    if (!decodeRange(handle, tokens, common_prefix, /*logits_on_last=*/true)) {
        handle->cached_tokens.clear();
        return handle->stop_requested.load(std::memory_order_relaxed) ? 0 : kErrDecodeFailed;
    }

    handle->cached_tokens = tokens;

    llama_sampler* sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (repeat_penalty > 1.001f) {
        llama_sampler_chain_add(sampler, llama_sampler_init_penalties(64, repeat_penalty, 0.0f, 0.0f));
    }
    if (temperature <= 0.0f || top_k == 1) {
        llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    } else {
        if (top_k > 0) {
            llama_sampler_chain_add(sampler, llama_sampler_init_top_k(top_k));
        }
        if (top_p > 0.0f && top_p < 1.0f) {
            llama_sampler_chain_add(sampler, llama_sampler_init_top_p(top_p, 1));
        }
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
        const uint32_t seed = static_cast<uint32_t>(
            std::chrono::steady_clock::now().time_since_epoch().count()
        );
        llama_sampler_chain_add(sampler, llama_sampler_init_dist(seed));
    }

    int32_t generated = 0;
    const size_t max_pos = static_cast<size_t>(ctx_limit);
    std::vector<char> piece_buf(256);

    while (generated < requested_max &&
           handle->cached_tokens.size() < max_pos &&
           !handle->stop_requested.load(std::memory_order_relaxed)) {
        llama_token next_token = llama_sampler_sample(sampler, handle->ctx, -1);
        llama_sampler_accept(sampler, next_token);

        if (llama_vocab_is_eog(vocab, next_token)) {
            break;
        }

        int32_t piece_len = llama_token_to_piece(
            vocab,
            next_token,
            piece_buf.data(),
            static_cast<int32_t>(piece_buf.size()),
            0,
            /*special=*/true
        );
        if (piece_len < 0) {
            piece_buf.resize(static_cast<size_t>(-piece_len) + 16U);
            piece_len = llama_token_to_piece(
                vocab,
                next_token,
                piece_buf.data(),
                static_cast<int32_t>(piece_buf.size()),
                0,
                /*special=*/true
            );
        }

        if (piece_len > 0) {
            jbyteArray jbytes = env->NewByteArray(piece_len);
            if (jbytes == nullptr) {
                env->ExceptionClear();
                break;
            }
            env->SetByteArrayRegion(
                jbytes,
                0,
                piece_len,
                reinterpret_cast<const jbyte*>(piece_buf.data())
            );
            jboolean keep_going = env->CallBooleanMethod(
                callback,
                on_token_bytes_method,
                jbytes,
                static_cast<jint>(next_token)
            );
            env->DeleteLocalRef(jbytes);
            if (env->ExceptionCheck() || keep_going == JNI_FALSE) {
                env->ExceptionClear();
                break;
            }
        }

        const llama_pos next_pos = static_cast<llama_pos>(handle->cached_tokens.size());
        handle->cached_tokens.push_back(next_token);
        generated++;

        if (generated >= requested_max ||
            handle->cached_tokens.size() >= max_pos ||
            handle->stop_requested.load(std::memory_order_relaxed)) {
            break;
        }

        handle->batch.n_tokens = 1;
        setBatchToken(handle->batch, 0, next_token, next_pos, 0, /*emit_logits=*/true);
        const int32_t rc = llama_decode(handle->ctx, handle->batch);
        if (rc != 0) {
            if (!handle->stop_requested.load(std::memory_order_relaxed)) {
                __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Step llama_decode failed with code %d", rc);
            }
            break;
        }
    }

    llama_sampler_free(sampler);
    return generated;
#else
    (void)env;
    (void)jprompt;
    (void)max_tokens;
    (void)temperature;
    (void)top_p;
    (void)top_k;
    (void)repeat_penalty;
    (void)callback;
    return -100;
#endif
}

JNIEXPORT void JNICALL
Java_com_cairn_inference_llamacpp_LlamaCppNativeBridge_nativeStop(
    JNIEnv*,
    jobject,
    jlong handle_ptr
) {
    if (handle_ptr == 0L) return;
    auto* handle = reinterpret_cast<NativeHandle*>(handle_ptr);
    handle->stop_requested.store(true, std::memory_order_release);
}

JNIEXPORT void JNICALL
Java_com_cairn_inference_llamacpp_LlamaCppNativeBridge_nativeUnload(
    JNIEnv*,
    jobject,
    jlong handle_ptr
) {
    if (handle_ptr == 0L) return;
    auto* handle = reinterpret_cast<NativeHandle*>(handle_ptr);
    releaseHandleResources(handle);
    delete handle;
}

} // extern "C"
