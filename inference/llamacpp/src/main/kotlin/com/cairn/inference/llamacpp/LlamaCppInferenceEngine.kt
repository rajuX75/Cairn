package com.cairn.inference.llamacpp

import com.cairn.domain.catalog.GgufHeaderMetadataParser
import com.cairn.domain.error.AppError
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.GgufHeaderSummary
import com.cairn.inference.api.InferenceEngine
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.ModelFormat
import com.cairn.inference.api.TokenEvent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Fallback GGUF engine used when the native llama.cpp C++ library is not compiled in
 * (for example, in cloud preview builds where native third_party sources are absent).
 *
 * Validates GGUF headers on disk honestly without fabricating model completions.
 */
@Singleton
class LlamaCppInferenceEngine @Inject constructor(
    private val headerParser: GgufHeaderMetadataParser,
) : InferenceEngine {

    override val engineId: String = "llamacpp-cpu"
    override val supportedFormats: Set<ModelFormat> = setOf(ModelFormat.GGUF)

    @Volatile
    private var currentStats: EngineStats = EngineStats(
        state = InferenceState.IDLE,
        nativeLibraryLoaded = false,
        llamaCppCompiledIn = false,
        backendInfo = UNAVAILABLE_BACKEND_INFO,
    )

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = flow {
        emit(LoadState.Preparing)
        val file = File(modelPath)
        if (!file.exists() || !file.isFile || file.length() < MIN_GGUF_HEADER_BYTES) {
            currentStats = currentStats.copy(state = InferenceState.ERROR)
            emit(
                LoadState.Failed(
                    AppError.InvalidModelFile(
                        reason = "GGUF file is missing or too small to contain a valid header.",
                        technicalDetail = modelPath,
                    ),
                ),
            )
            return@flow
        }

        val prefix = readPrefix(file)
        val parsed = headerParser.parse(prefix)
        if (parsed == null) {
            currentStats = currentStats.copy(state = InferenceState.ERROR)
            emit(
                LoadState.Failed(
                    AppError.InvalidModelFile(
                        reason = "File does not start with a valid GGUF v2/v3 header.",
                        technicalDetail = modelPath,
                    ),
                ),
            )
            return@flow
        }

        emit(LoadState.Progress(fraction = 0.5f, stage = "Validated GGUF header"))
        val summary = GgufHeaderSummary(
            version = parsed.formatVersion,
            tensorCount = 0L,
            metadataKvCount = 0L,
            fileSizeBytes = file.length(),
            architecture = parsed.architecture,
            contextLength = parsed.contextLength,
            chatTemplate = parsed.chatTemplate,
        )
        currentStats = currentStats.copy(
            state = InferenceState.READY,
            kvCacheType = params.kvCacheType,
            nativeLibraryLoaded = false,
            llamaCppCompiledIn = false,
            backendInfo = UNAVAILABLE_BACKEND_INFO,
        )
        emit(LoadState.Ready(summary))
    }

    override fun generate(request: GenerationRequest): Flow<TokenEvent> = flow {
        currentStats = currentStats.copy(state = InferenceState.ERROR)
        emit(
            TokenEvent.Error(
                AppError.UnsupportedArchitecture(
                    architecture = "llama.cpp-native",
                    technicalDetail = "Native llama.cpp library is not included in this build.",
                ),
            ),
        )
    }

    override suspend fun stop() {
        if (currentStats.state == InferenceState.GENERATING || currentStats.state == InferenceState.STOPPING) {
            currentStats = currentStats.copy(state = InferenceState.READY)
        }
    }

    override suspend fun unload() {
        currentStats = currentStats.copy(
            state = InferenceState.IDLE,
            activeContextTokens = 0,
            sharedPrefixTokens = 0,
        )
    }

    override fun stats(): EngineStats = currentStats

    private fun readPrefix(file: File): ByteArray {
        val bytesToRead = file.length().coerceAtMost(HEADER_PREFIX_BYTES).toInt()
        val buffer = ByteArray(bytesToRead)
        file.inputStream().use { input ->
            var offset = 0
            while (offset < bytesToRead) {
                val read = input.read(buffer, offset, bytesToRead - offset)
                if (read <= 0) break
                offset += read
            }
            return if (offset == bytesToRead) buffer else buffer.copyOf(offset)
        }
    }

    companion object {
        private const val MIN_GGUF_HEADER_BYTES = 24L
        private const val HEADER_PREFIX_BYTES = 64L * 1024L
        const val UNAVAILABLE_BACKEND_INFO = "Unavailable (native llama.cpp not compiled in)"
    }
}
