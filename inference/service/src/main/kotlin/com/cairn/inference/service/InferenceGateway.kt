package com.cairn.inference.service

import com.cairn.domain.error.AppError
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.GgufHeaderSummary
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update

data class InferenceGatewayStatus(
    val state: InferenceState = InferenceState.IDLE,
    val stats: EngineStats = EngineStats(),
    val lastHeader: GgufHeaderSummary? = null,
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
class LocalInferenceGateway @Inject constructor(private val engineRegistry: InferenceEngineRegistry) :
    InferenceGateway {
    private val initialStats = engineRegistry.engineFor(ModelFormat.GGUF)?.stats() ?: EngineStats()
    private val _statusState = MutableStateFlow(
        InferenceGatewayStatus(
            state = initialStats.state,
            stats = initialStats,
            backendInfo = initialStats.backendInfo,
        ),
    )

    @Volatile
    private var activeEngine: InferenceEngine? = engineRegistry.engineFor(ModelFormat.GGUF)

    override val statusState: StateFlow<InferenceGatewayStatus> = _statusState.asStateFlow()

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = flow {
        val engine = engineRegistry.engineFor(ModelFormat.GGUF)
        if (engine == null) {
            val error = AppError.EngineCrash(technicalDetail = "No GGUF inference engine registered.")
            _statusState.update {
                it.copy(state = InferenceState.ERROR, lastError = error)
            }
            emit(LoadState.Failed(error))
            return@flow
        }
        activeEngine = engine

        engine.load(modelPath, params).collect { loadState ->
            when (loadState) {
                LoadState.Preparing,
                is LoadState.Progress,
                -> _statusState.update {
                    it.copy(
                        state = InferenceState.LOADING,
                        stats = engine.stats(),
                        backendInfo = engine.stats().backendInfo,
                        lastError = null,
                    )
                }
                is LoadState.Ready -> _statusState.update {
                    it.copy(
                        state = InferenceState.READY,
                        stats = engine.stats(),
                        lastHeader = loadState.header,
                        backendInfo = engine.stats().backendInfo,
                        lastError = null,
                    )
                }
                is LoadState.Failed -> _statusState.update {
                    it.copy(
                        state = InferenceState.ERROR,
                        stats = engine.stats(),
                        backendInfo = engine.stats().backendInfo,
                        lastError = loadState.error,
                    )
                }
            }
            emit(loadState)
        }
    }

    override fun generate(request: GenerationRequest): Flow<TokenEvent> = flow {
        val engine = activeEngine ?: engineRegistry.engineFor(ModelFormat.GGUF)
        if (engine == null) {
            val error = AppError.EngineCrash(technicalDetail = "No GGUF inference engine registered.")
            _statusState.update {
                it.copy(state = InferenceState.ERROR, lastError = error)
            }
            emit(TokenEvent.Error(error))
            return@flow
        }

        _statusState.update {
            it.copy(
                state = InferenceState.GENERATING,
                stats = engine.stats(),
                lastError = null,
            )
        }

        engine.generate(request).collect { event ->
            when (event) {
                is TokenEvent.Token -> Unit
                is TokenEvent.Done -> _statusState.update {
                    it.copy(
                        state = InferenceState.READY,
                        stats = event.stats,
                        backendInfo = event.stats.backendInfo,
                        lastError = null,
                    )
                }
                is TokenEvent.Error -> _statusState.update {
                    it.copy(
                        state = InferenceState.ERROR,
                        stats = engine.stats(),
                        backendInfo = engine.stats().backendInfo,
                        lastError = event.error,
                    )
                }
            }
            emit(event)
        }
    }

    override suspend fun stop() {
        val engine = activeEngine ?: engineRegistry.engineFor(ModelFormat.GGUF) ?: return
        _statusState.update { it.copy(state = InferenceState.STOPPING) }
        engine.stop()
    }

    override suspend fun unload() {
        val engine = activeEngine ?: engineRegistry.engineFor(ModelFormat.GGUF)
        engine?.unload()
        val stats = engine?.stats() ?: EngineStats()
        _statusState.update {
            it.copy(
                state = InferenceState.IDLE,
                stats = stats,
                lastHeader = null,
                backendInfo = stats.backendInfo,
                lastError = null,
            )
        }
    }

    override suspend fun setIdleTimeoutMinutes(minutes: Int) = Unit
}

@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceServiceModule {
    @Binds
    @Singleton
    abstract fun bindInferenceGateway(impl: LocalInferenceGateway): InferenceGateway
}
