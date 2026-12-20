package com.cairn.inference.service

import android.os.Bundle
import com.cairn.domain.error.AppError
import com.cairn.domain.model.KvCacheType
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GgufHeaderSummary
import com.cairn.inference.api.InferenceState

/**
 * Message codes and bundle keys for Binder [android.os.Messenger] IPC between the main app
 * process and the isolated `:inference` process.
 */
object InferenceIpcProtocol {
    const val MSG_LOAD = 1
    const val MSG_GENERATE = 2
    const val MSG_STOP = 3
    const val MSG_UNLOAD = 4
    const val MSG_SET_IDLE_TIMEOUT = 5
    const val MSG_QUERY_STATUS = 6

    const val EVENT_LOAD_PREPARING = 101
    const val EVENT_LOAD_PROGRESS = 102
    const val EVENT_LOAD_READY = 103
    const val EVENT_LOAD_FAILED = 104

    const val EVENT_TOKEN = 201
    const val EVENT_DONE = 202
    const val EVENT_GEN_ERROR = 203

    const val EVENT_STATUS_SNAPSHOT = 301

    const val KEY_MODEL_PATH = "model_path"
    const val KEY_CONTEXT_LEN = "context_len"
    const val KEY_THREADS = "threads"
    const val KEY_USE_MMAP = "use_mmap"
    const val KEY_GPU_LAYERS = "gpu_layers"
    const val KEY_KV_TYPE = "kv_type"
    const val KEY_SHARD_PATHS = "shard_paths"

    const val KEY_PROMPT = "prompt"
    const val KEY_MAX_TOKENS = "max_tokens"
    const val KEY_TEMPERATURE = "temperature"
    const val KEY_TOP_P = "top_p"
    const val KEY_TOP_K = "top_k"
    const val KEY_REPEAT_PENALTY = "repeat_penalty"
    const val KEY_STOP_SEQUENCES = "stop_sequences"
    const val KEY_REUSE_KV_PREFIX = "reuse_kv_prefix"

    const val KEY_IDLE_MINUTES = "idle_minutes"
    const val KEY_SESSION_ID = "session_id"

    const val KEY_PROGRESS_FRACTION = "progress_fraction"
    const val KEY_PROGRESS_STAGE = "progress_stage"

    const val KEY_HEADER_VERSION = "header_version"
    const val KEY_HEADER_TENSORS = "header_tensors"
    const val KEY_HEADER_KV = "header_kv"
    const val KEY_HEADER_SIZE = "header_size"
    const val KEY_HEADER_ARCH = "header_arch"
    const val KEY_HEADER_CTX = "header_ctx"
    const val KEY_HEADER_TEMPLATE = "header_template"

    const val KEY_TOKEN_TEXT = "token_text"
    const val KEY_TOKEN_ID = "token_id"

    const val KEY_STATE = "state"
    const val KEY_TOKENS_GENERATED = "tokens_generated"
    const val KEY_TOKENS_PER_SEC = "tokens_per_sec"
    const val KEY_TTFT_MS = "ttft_ms"
    const val KEY_ACTIVE_CTX_TOKENS = "active_ctx_tokens"
    const val KEY_SHARED_PREFIX_TOKENS = "shared_prefix_tokens"
    const val KEY_NATIVE_LOADED = "native_loaded"
    const val KEY_LLAMA_COMPILED = "llama_compiled"
    const val KEY_BACKEND_INFO = "backend_info"
    const val KEY_THERMAL_WARNING = "thermal_warning"

    const val KEY_ERROR_CODE = "error_code"
    const val KEY_ERROR_DETAIL = "error_detail"

    fun putHeader(bundle: Bundle, header: GgufHeaderSummary) {
        bundle.putInt(KEY_HEADER_VERSION, header.version)
        bundle.putLong(KEY_HEADER_TENSORS, header.tensorCount)
        bundle.putLong(KEY_HEADER_KV, header.metadataKvCount)
        bundle.putLong(KEY_HEADER_SIZE, header.fileSizeBytes)
        bundle.putString(KEY_HEADER_ARCH, header.architecture)
        bundle.putInt(KEY_HEADER_CTX, header.contextLength ?: -1)
        bundle.putString(KEY_HEADER_TEMPLATE, header.chatTemplate)
    }

    fun readHeader(bundle: Bundle): GgufHeaderSummary = GgufHeaderSummary(
        version = bundle.getInt(KEY_HEADER_VERSION, 3),
        tensorCount = bundle.getLong(KEY_HEADER_TENSORS, 0L),
        metadataKvCount = bundle.getLong(KEY_HEADER_KV, 0L),
        fileSizeBytes = bundle.getLong(KEY_HEADER_SIZE, 0L),
        architecture = bundle.getString(KEY_HEADER_ARCH),
        contextLength = bundle.getInt(KEY_HEADER_CTX, -1).takeIf { it > 0 },
        chatTemplate = bundle.getString(KEY_HEADER_TEMPLATE),
    )

    fun putStats(bundle: Bundle, stats: EngineStats) {
        bundle.putString(KEY_STATE, stats.state.name)
        bundle.putInt(KEY_TOKENS_GENERATED, stats.tokensGenerated)
        bundle.putDouble(KEY_TOKENS_PER_SEC, stats.tokensPerSecond)
        bundle.putLong(KEY_TTFT_MS, stats.timeToFirstTokenMs)
        bundle.putInt(KEY_ACTIVE_CTX_TOKENS, stats.activeContextTokens)
        bundle.putInt(KEY_SHARED_PREFIX_TOKENS, stats.sharedPrefixTokens)
        bundle.putString(KEY_KV_TYPE, stats.kvCacheType.name)
        bundle.putBoolean(KEY_NATIVE_LOADED, stats.nativeLibraryLoaded)
        bundle.putBoolean(KEY_LLAMA_COMPILED, stats.llamaCppCompiledIn)
        bundle.putString(KEY_BACKEND_INFO, stats.backendInfo)
    }

    fun readStats(bundle: Bundle): EngineStats = EngineStats(
        state = bundle.getString(KEY_STATE)
            ?.let { raw -> runCatching { InferenceState.valueOf(raw) }.getOrNull() }
            ?: InferenceState.IDLE,
        tokensGenerated = bundle.getInt(KEY_TOKENS_GENERATED, 0),
        tokensPerSecond = bundle.getDouble(KEY_TOKENS_PER_SEC, 0.0),
        timeToFirstTokenMs = bundle.getLong(KEY_TTFT_MS, 0L),
        activeContextTokens = bundle.getInt(KEY_ACTIVE_CTX_TOKENS, 0),
        sharedPrefixTokens = bundle.getInt(KEY_SHARED_PREFIX_TOKENS, 0),
        kvCacheType = bundle.getString(KEY_KV_TYPE)
            ?.let { raw -> runCatching { KvCacheType.valueOf(raw) }.getOrNull() }
            ?: KvCacheType.F16,
        nativeLibraryLoaded = bundle.getBoolean(KEY_NATIVE_LOADED, false),
        llamaCppCompiledIn = bundle.getBoolean(KEY_LLAMA_COMPILED, false),
        backendInfo = bundle.getString(KEY_BACKEND_INFO) ?: "unavailable",
    )

    fun putError(bundle: Bundle, error: AppError) {
        bundle.putString(KEY_ERROR_CODE, error.code)
        bundle.putString(KEY_ERROR_DETAIL, error.technicalDetail)
    }

    fun readError(bundle: Bundle): AppError {
        val code = bundle.getString(KEY_ERROR_CODE).orEmpty()
        val detail = bundle.getString(KEY_ERROR_DETAIL)
        return when (code) {
            "UNSUPPORTED_ARCHITECTURE" -> AppError.UnsupportedArchitecture(
                architecture = detail ?: "unsupported",
                technicalDetail = detail,
            )
            "INVALID_MODEL_FILE" -> AppError.InvalidModelFile(
                reason = detail ?: "Invalid GGUF model file",
                technicalDetail = detail,
            )
            "OUT_OF_MEMORY" -> AppError.OutOfMemory(
                estimatedBytes = 0L,
                availableBytes = 0L,
                technicalDetail = detail,
            )
            "ENGINE_CRASH" -> AppError.EngineCrash(technicalDetail = detail)
            else -> AppError.Unknown(technicalDetail = detail ?: code.ifBlank { "Inference error" })
        }
    }
}
