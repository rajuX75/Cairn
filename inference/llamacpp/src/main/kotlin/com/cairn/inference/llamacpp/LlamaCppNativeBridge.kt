package com.cairn.inference.llamacpp

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Production JNI implementation backed by `libcairn_llama.so` (`cairn_llama_jni.cpp`).
 * Degrades cleanly without crashing when loaded on JVM or builds without native binaries.
 */
@Singleton
class LlamaCppNativeBridge @Inject constructor() : NativeLlamaBridge {

    override val isNativeLibraryLoaded: Boolean = tryLoadNativeLibrary()

    override val isLlamaCppCompiled: Boolean
        get() = isNativeLibraryLoaded && runCatching { nativeIsLlamaCppCompiled() }.getOrDefault(false)

    override val backendInfo: String
        get() = if (!isNativeLibraryLoaded) {
            "Native library libcairn_llama.so not loaded"
        } else {
            runCatching { nativeGetBackendInfo() }
                .getOrDefault("Native bridge error querying backend")
        }

    override fun inspectGgufHeader(modelPath: String): NativeGgufHeader? {
        if (!isNativeLibraryLoaded) return null
        val raw = runCatching { nativeInspectGgufHeader(modelPath) }.getOrNull() ?: return null
        if (raw.size < 4) return null
        return NativeGgufHeader(
            version = raw[0].toInt(),
            tensorCount = raw[1],
            metadataKvCount = raw[2],
            fileSizeBytes = raw[3],
        )
    }

    override fun getLoadedMetadata(handle: Long): NativeLoadedMetadata? {
        if (!isNativeLibraryLoaded || handle == 0L) return null
        val fields = runCatching { nativeGetLoadedMetadata(handle) }.getOrNull() ?: return null
        if (fields.size < 4) return null
        return NativeLoadedMetadata(
            architecture = fields[0].ifBlank { null },
            contextLength = fields[1].toIntOrNull()?.takeIf { it > 0 },
            chatTemplate = fields[2].ifBlank { null },
            description = fields[3].ifBlank { null },
        )
    }

    override fun getLastLoadError(): String? {
        if (!isNativeLibraryLoaded) return null
        return runCatching { nativeGetLastLoadError() }.getOrNull()?.ifBlank { null }
    }

    override fun loadModel(
        modelPath: String,
        contextLength: Int,
        threadCount: Int,
        useMmap: Boolean,
        gpuLayers: Int,
        kvCacheOrdinal: Int,
        reusePrefix: Boolean,
    ): Long {
        if (!isNativeLibraryLoaded) return 0L
        return runCatching {
            nativeLoadModel(
                path = modelPath,
                nCtx = contextLength,
                nThreads = threadCount,
                useMmap = useMmap,
                nGpuLayers = gpuLayers,
                kvCacheOrdinal = kvCacheOrdinal,
                reusePrefix = reusePrefix,
            )
        }.getOrDefault(0L)
    }

    override fun generate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        callback: NativeTokenCallback,
    ): Int {
        if (!isNativeLibraryLoaded) return ERR_LLAMA_NOT_COMPILED
        return runCatching {
            nativeGenerate(
                handlePtr = handle,
                prompt = prompt,
                maxTokens = maxTokens,
                temperature = temperature,
                topP = topP,
                topK = topK,
                repeatPenalty = repeatPenalty,
                callback = callback,
            )
        }.getOrDefault(ERR_DECODE_FAILED)
    }

    override fun stop(handle: Long) {
        if (!isNativeLibraryLoaded || handle == 0L) return
        runCatching { nativeStop(handle) }
    }

    override fun unload(handle: Long) {
        if (!isNativeLibraryLoaded || handle == 0L) return
        runCatching { nativeUnload(handle) }
    }

    private external fun nativeIsLlamaCppCompiled(): Boolean

    private external fun nativeGetBackendInfo(): String

    private external fun nativeInspectGgufHeader(path: String): LongArray?

    private external fun nativeGetLoadedMetadata(handlePtr: Long): Array<String>?

    private external fun nativeGetLastLoadError(): String?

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
        handlePtr: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        callback: NativeTokenCallback,
    ): Int

    private external fun nativeStop(handlePtr: Long)

    private external fun nativeUnload(handlePtr: Long)

    companion object {
        private const val LIB_NAME = "cairn_llama"
        const val ERR_INVALID_ARGS = -1
        const val ERR_UNLOADED = -2
        const val ERR_PROMPT_STRING = -3
        const val ERR_CALLBACK_MISSING = -4
        const val ERR_TOKENIZE_FAILED = -5
        const val ERR_DECODE_FAILED = -6
        const val ERR_BATCH_UNAVAILABLE = -7
        const val ERR_LLAMA_NOT_COMPILED = -100

        private fun tryLoadNativeLibrary(): Boolean = try {
            System.loadLibrary(LIB_NAME)
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }
}
