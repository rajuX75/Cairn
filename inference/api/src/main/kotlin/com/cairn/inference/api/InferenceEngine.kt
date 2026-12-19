package com.cairn.inference.api

import com.cairn.domain.error.AppError
import com.cairn.domain.model.KvCacheType
import kotlinx.coroutines.flow.Flow

enum class ModelFormat {
    GGUF,
}

enum class InferenceState {
    IDLE,
    LOADING,
    READY,
    GENERATING,
    STOPPING,
    UNLOADING,
    ERROR,
}

data class LoadParams(
    val contextLength: Int = 2048,
    val threadCount: Int = 4,
    val useMmap: Boolean = true,
    val gpuLayers: Int = 0,
    val kvCacheType: KvCacheType = KvCacheType.F16,
    val shardPaths: List<String> = emptyList(),
)

data class GenerationRequest(
    val prompt: String,
    val maxTokens: Int = 256,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val repeatPenalty: Float = 1.1f,
    val stopSequences: List<String> = emptyList(),
    val reuseKvPrefix: Boolean = true,
)

data class EngineStats(
    val state: InferenceState = InferenceState.IDLE,
    val tokensGenerated: Int = 0,
    val tokensPerSecond: Double = 0.0,
    val timeToFirstTokenMs: Long = 0L,
    val activeContextTokens: Int = 0,
    val sharedPrefixTokens: Int = 0,
    val kvCacheType: KvCacheType = KvCacheType.F16,
    val nativeLibraryLoaded: Boolean = false,
    val llamaCppCompiledIn: Boolean = false,
    val backendInfo: String = "unavailable",
)

sealed interface LoadState {
    data object Preparing : LoadState
    data class Progress(val fraction: Float, val stage: String) : LoadState
    data class Ready(val header: GgufHeaderSummary) : LoadState
    data class Failed(val error: AppError) : LoadState
}

sealed interface TokenEvent {
    data class Token(val text: String, val tokenId: Int) : TokenEvent
    data class Done(val stats: EngineStats) : TokenEvent
    data class Error(val error: AppError) : TokenEvent
}

data class GgufHeaderSummary(
    val version: Int,
    val tensorCount: Long,
    val metadataKvCount: Long,
    val fileSizeBytes: Long,
    val architecture: String? = null,
    val contextLength: Int? = null,
    val chatTemplate: String? = null,
)

interface InferenceEngine {
    val engineId: String
    val supportedFormats: Set<ModelFormat>

    fun load(modelPath: String, params: LoadParams): Flow<LoadState>

    fun generate(request: GenerationRequest): Flow<TokenEvent>

    suspend fun stop()

    suspend fun unload()

    fun stats(): EngineStats
}

interface InferenceEngineRegistry {
    fun engineFor(format: ModelFormat): InferenceEngine?
    fun registeredEngines(): List<InferenceEngine>
}
