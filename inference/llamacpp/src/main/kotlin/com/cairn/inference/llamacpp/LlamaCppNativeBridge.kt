package com.cairn.inference.llamacpp

/**
 * JNI bridge to `libcairn_llama.so` (vendored llama.cpp b5120).
 *
 * Strictly offline: contains zero network APIs.
 */
object LlamaCppNativeBridge {
    interface TokenCallback {
        fun onTokenBytes(bytes: ByteArray, tokenId: Int): Boolean
    }

    val isLibraryLoaded: Boolean
    val loadFailureMessage: String?

    init {
        var loaded = false
        var failure: String? = null
        try {
            System.loadLibrary("cairn_llama")
            loaded = true
        } catch (err: UnsatisfiedLinkError) {
            failure = err.message ?: "Failed to load libcairn_llama.so"
        } catch (err: SecurityException) {
            failure = err.message ?: "Blocked from loading libcairn_llama.so"
        }
        isLibraryLoaded = loaded
        loadFailureMessage = failure
    }

    external fun nativeIsLlamaCppCompiled(): Boolean

    external fun nativeGetBackendInfo(): String

    external fun nativeInspectGgufHeader(path: String): LongArray?

    external fun nativeGetLoadedMetadata(handlePtr: Long): Array<String>?

    external fun nativeGetLastLoadError(): String?

    @Suppress("LongParameterList")
    external fun nativeLoadModel(
        path: String,
        nCtx: Int,
        nThreads: Int,
        useMmap: Boolean,
        nGpuLayers: Int,
        kvCacheOrdinal: Int,
        reusePrefix: Boolean,
    ): Long

    @Suppress("LongParameterList")
    external fun nativeGenerate(
        handlePtr: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        callback: TokenCallback,
    ): Int

    external fun nativeStop(handlePtr: Long)

    external fun nativeUnload(handlePtr: Long)
}
