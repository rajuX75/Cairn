package com.cairn.inference.llamacpp

/**
 * Callback invoked from native C++ (`cairn_llama_jni.cpp`) for each sampled token piece.
 * JNI looks up `onTokenBytes([BI)Z` by name and signature, so callers must keep it unobfuscated.
 */
fun interface NativeTokenCallback {
    fun onTokenBytes(bytes: ByteArray, tokenId: Int): Boolean
}

data class NativeGgufHeader(
    val version: Int,
    val tensorCount: Long,
    val metadataKvCount: Long,
    val fileSizeBytes: Long,
)

data class NativeLoadedMetadata(
    val architecture: String? = null,
    val contextLength: Int? = null,
    val chatTemplate: String? = null,
    val description: String? = null,
)

/**
 * Contract wrapping the `libcairn_llama.so` JNI bridge so [LlamaCppEngine] stays unit-testable
 * on the JVM without requiring Android NDK binaries.
 */
interface NativeLlamaBridge {
    val isNativeLibraryLoaded: Boolean
    val isLlamaCppCompiled: Boolean
    val backendInfo: String

    fun inspectGgufHeader(modelPath: String): NativeGgufHeader?

    fun getLoadedMetadata(handle: Long): NativeLoadedMetadata?

    fun getLastLoadError(): String?

    fun loadModel(
        modelPath: String,
        contextLength: Int,
        threadCount: Int,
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
        callback: NativeTokenCallback,
    ): Int

    fun stop(handle: Long)

    fun unload(handle: Long)
}
