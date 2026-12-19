package com.cairn.inference.service

import com.cairn.domain.error.AppError
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.GgufHeaderSummary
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow

data class InferenceGatewayStatus(
    val state: InferenceState = InferenceState.IDLE,
    val lastHeader: GgufHeaderSummary? = null,
    val stats: EngineStats = EngineStats(),
    val backendInfo: String = "unavailable",
    val thermalWarning: String? = null,
    val lastError: AppError? = null,
)

interface InferenceGateway {
    val statusState: StateFlow<InferenceGatewayStatus>

    fun load(modelPath: String, params: LoadParams): Flow<LoadState>

    fun generate(request: GenerationRequest): Flow<TokenEvent>

    suspend fun stop()

    suspend fun unload()

    suspend fun setIdleTimeoutMinutes(minutes: Int)
}

@Singleton
class InProcessStubInferenceGateway @Inject constructor(private val engineRegistry: InferenceEngineRegistry) :
    InferenceGateway {
    private val initialStats = engineRegistry.engineFor(ModelFormat.GGUF)?.stats() ?: EngineStats()
    private val _statusState = MutableStateFlow(
        InferenceGatewayStatus(
            state = initialStats.state,
            stats = initialStats,
            backendInfo = initialStats.backendInfo,
        ),
    )

    override val statusState: StateFlow<InferenceGatewayStatus> = _statusState.asStateFlow()

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = flow {
        val engine = engineRegistry.engineFor(ModelFormat.GGUF)
        if (engine == null) {
            val error = AppError.EngineCrash(technicalDetail = "No GGUF inference engine registered.")
            _statusState.value = _statusState.value.copy(state = InferenceState.ERROR, lastError = error)
            emit(LoadState.Failed(error))
            return@flow
        }
        engine.load(modelPath, params).collect { state ->
            when (state) {
                LoadState.Preparing, is LoadState.Progress -> {
                    _statusState.value = _statusState.value.copy(
                        state = InferenceState.LOADING,
                        lastError = null,
                    )
                }
                is LoadState.Ready -> {
                    _statusState.value = _statusState.value.copy(
                        state = InferenceState.READY,
                        lastHeader = state.header,
                        stats = engine.stats(),
                        backendInfo = engine.stats().backendInfo,
                        lastError = null,
                    )
                }
                is LoadState.Failed -> {
                    _statusState.value = _statusState.value.copy(
                        state = InferenceState.ERROR,
                        lastError = state.error,
                    )
                }
            }
            emit(state)
        }
    }

    override fun generate(request: GenerationRequest): Flow<TokenEvent> = flow {
        val engine = engineRegistry.engineFor(ModelFormat.GGUF)
        if (engine == null) {
            emit(
                TokenEvent.Error(
                    AppError.EngineCrash(technicalDetail = "No GGUF inference engine registered."),
                ),
            )
            return@flow
        }
        engine.generate(request).collect { emit(it) }
    }

    override suspend fun stop() {
        engineRegistry.engineFor(ModelFormat.GGUF)?.stop()
    }

    override suspend fun unload() {
        engineRegistry.engineFor(ModelFormat.GGUF)?.unload()
        _statusState.value = _statusState.value.copy(
            state = InferenceState.IDLE,
            lastHeader = null,
            lastError = null,
        )
    }

    override suspend fun setIdleTimeoutMinutes(minutes: Int) = Unit
}

@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceServiceModule {
    @Binds
    @Singleton
    abstract fun bindInferenceGateway(impl: InProcessStubInferenceGateway): InferenceGateway
}
