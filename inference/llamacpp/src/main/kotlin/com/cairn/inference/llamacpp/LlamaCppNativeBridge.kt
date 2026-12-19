package com.cairn.inference.llamacpp

import javax.inject.Inject
import javax.inject.Singleton

data class LoadedModelMetadata(
    val architecture: String? = null,
    val trainContextLength: Int? = null,
    val chatTemplate: String? = null,
    val description: String? = null,
)

interface TokenStreamCallback {
    fun onTokenBytes(bytes: ByteArray, tokenId: Int): Boolean
}

interface NativeLlamaBridge {
    val isLibraryLoaded: Boolean
    val loadFailureReason: String?

    fun isLlamaCppCompiled(): Boolean
    fun getBackendInfo(): String
    fun getLastLoadError(): String? = null
    fun inspectGgufHeader(path: String): LongArray?
    fun getLoadedMetadata(handle: Long): LoadedModelMetadata? = null

    fun loadModel(
        path: String,
        contextLength: Int,
        threads: Int,
        useMmap: Boolean,
        gpuLayers: Int,
        kvCacheOrdinal: Int,
        reusePrefix: Boolean,
    ): Long

    fun generate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        callback: TokenStreamCallback,
    ): Int

    fun stop(handle: Long)
    fun unload(handle: Long)
}

@Singleton
class LlamaCppNativeBridge @Inject constructor() : NativeLlamaBridge {

    override val isLibraryLoaded: Boolean
    override val loadFailureReason: String?

    init {
        var loaded = false
        var reason: String? = null
        try {
            System.loadLibrary("cairn_llama")
            loaded = true
        } catch (err: LinkageError) {
            reason = err.message ?: "libcairn_llama.so not available for current ABI"
        } catch (err: SecurityException) {
            reason = err.message ?: "Native library loading denied by runtime security policy"
        }
        isLibraryLoaded = loaded
        loadFailureReason = reason
    }

    override fun isLlamaCppCompiled(): Boolean = if (isLibraryLoaded) nativeIsLlamaCppCompiled() else false

    override fun getBackendInfo(): String =
        if (isLibraryLoaded) nativeGetBackendInfo() else (loadFailureReason ?: "native library unavailable")

    override fun getLastLoadError(): String? =
        if (isLibraryLoaded) nativeGetLastLoadError()?.takeIf { it.isNotBlank() } else loadFailureReason

    override fun inspectGgufHeader(path: String): LongArray? =
        if (isLibraryLoaded) nativeInspectGgufHeader(path) else null

    override fun getLoadedMetadata(handle: Long): LoadedModelMetadata? {
        if (!isLibraryLoaded || handle == 0L) return null
        val fields = nativeGetLoadedMetadata(handle) ?: return null
        if (fields.size < 4) return null
        return LoadedModelMetadata(
            architecture = fields[0]?.takeIf { it.isNotBlank() },
            trainContextLength = fields[1]?.toIntOrNull()?.takeIf { it > 0 },
            chatTemplate = fields[2]?.takeIf { it.isNotBlank() },
            description = fields[3]?.takeIf { it.isNotBlank() },
        )
    }

    override fun loadModel(
        path: String,
        contextLength: Int,
        threads: Int,
        useMmap: Boolean,
        gpuLayers: Int,
        kvCacheOrdinal: Int,
        reusePrefix: Boolean,
    ): Long = if (isLibraryLoaded) {
        nativeLoadModel(path, contextLength, threads, useMmap, gpuLayers, kvCacheOrdinal, reusePrefix)
    } else {
        0L
    }

    override fun generate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        callback: TokenStreamCallback,
    ): Int = if (isLibraryLoaded) {
        nativeGenerate(handle, prompt, maxTokens, temperature, topP, topK, repeatPenalty, callback)
    } else {
        -1
    }

    override fun stop(handle: Long) {
        if (isLibraryLoaded && handle != 0L) {
            nativeStop(handle)
        }
    }

    override fun unload(handle: Long) {
        if (isLibraryLoaded && handle != 0L) {
            nativeUnload(handle)
        }
    }

    private external fun nativeIsLlamaCppCompiled(): Boolean
    private external fun nativeGetBackendInfo(): String
    private external fun nativeGetLastLoadError(): String?
    private external fun nativeInspectGgufHeader(path: String): LongArray?
    private external fun nativeGetLoadedMetadata(handle: Long): Array<String?>?

    private external fun nativeLoadModel(
        path: String,
        nCtx: Int,
        nThreads: Int,
        useMmap: Boolean,
        nGpuLayers: Int,
        kvCacheOrdinal: Int,
        reusePrefix: Boolean,
    ): Long

    private external fun nativeGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        callback: TokenStreamCallback,
    ): Int

    private external fun nativeStop(handle: Long)
    private external fun nativeUnload(handle: Long)
}
