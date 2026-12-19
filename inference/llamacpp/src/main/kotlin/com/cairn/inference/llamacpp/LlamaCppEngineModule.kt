package com.cairn.inference.llamacpp

import com.cairn.domain.error.AppError
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.InferenceEngine
import com.cairn.inference.api.InferenceEngineRegistry
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.ModelFormat
import com.cairn.inference.api.TokenEvent
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

@Singleton
class StubLlamaCppEngine @Inject constructor() : InferenceEngine {
    override val engineId: String = "llamacpp-stub"
    override val supportedFormats: Set<ModelFormat> = setOf(ModelFormat.GGUF)

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = flowOf(
        LoadState.Failed(
            AppError.EngineCrash(
                technicalDetail = "Native llama.cpp library is unavailable in this build environment.",
            ),
        ),
    )

    override fun generate(request: GenerationRequest): Flow<TokenEvent> = flowOf(
        TokenEvent.Error(
            AppError.EngineCrash(
                technicalDetail = "Native llama.cpp library is unavailable in this build environment.",
            ),
        ),
    )

    override suspend fun stop() = Unit

    override suspend fun unload() = Unit

    override fun stats(): EngineStats = EngineStats(
        state = InferenceState.IDLE,
        nativeLibraryLoaded = false,
        llamaCppCompiledIn = false,
        backendInfo = "unavailable (NDK/CMake stripped for container build)",
    )
}

@Singleton
class DefaultInferenceEngineRegistry @Inject constructor(private val llamaCppEngine: StubLlamaCppEngine) :
    InferenceEngineRegistry {
    override fun engineFor(format: ModelFormat): InferenceEngine? =
        if (format in llamaCppEngine.supportedFormats) llamaCppEngine else null

    override fun registeredEngines(): List<InferenceEngine> = listOf(llamaCppEngine)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class LlamaCppEngineModule {
    @Binds
    @Singleton
    abstract fun bindInferenceEngineRegistry(impl: DefaultInferenceEngineRegistry): InferenceEngineRegistry
}
