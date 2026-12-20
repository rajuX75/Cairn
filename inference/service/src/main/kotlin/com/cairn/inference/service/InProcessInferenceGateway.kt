package com.cairn.inference.service

import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.InferenceEngineRegistry
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.ModelFormat
import com.cairn.inference.api.TokenEvent
import com.cairn.domain.error.AppError
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

/**
 * In-process gateway implementation delegating to the registered [InferenceEngineRegistry].
 * Restores the :inference:service module contract without introducing network dependencies.
 */
@Singleton
class InProcessInferenceGateway @Inject constructor(
    private val engineRegistry: InferenceEngineRegistry,
) : InferenceGateway {

    private val _statusState = MutableStateFlow(
        run {
            val engine = engineRegistry.engineFor(ModelFormat.GGUF)
            val stats = engine?.stats()
            InferenceGatewayStatus(
                state = stats?.state ?: InferenceState.IDLE,
                stats = stats ?: com.cairn.inference.api.EngineStats(),
                backendInfo = stats?.backendInfo ?: "unavailable",
            )
        },
    )

    override val statusState: StateFlow<InferenceGatewayStatus> = _statusState.asStateFlow()

    @Volatile
    private var idleTimeoutMinutes: Int = 5

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> {
        val engine = engineRegistry.engineFor(ModelFormat.GGUF)
            ?: return flow {
                val err = AppError.UnsupportedArchitecture(
                    architecture = ModelFormat.GGUF.name,
                    technicalDetail = "No inference engine registered for GGUF format.",
                )
                _statusState.update { it.copy(state = InferenceState.ERROR, lastError = err) }
                emit(LoadState.Failed(err))
            }

        return engine.load(modelPath, params).onEach { state ->
            when (state) {
                LoadState.Preparing -> _statusState.update {
                    it.copy(
                        state = InferenceState.LOADING,
                        stats = engine.stats(),
                        backendInfo = engine.stats().backendInfo,
                        lastError = null,
                    )
                }
                is LoadState.Progress -> _statusState.update {
                    it.copy(state = InferenceState.LOADING, stats = engine.stats())
                }
                is LoadState.Ready -> _statusState.update {
                    val s = engine.stats()
                    it.copy(
                        state = InferenceState.READY,
                        lastHeader = state.header,
                        stats = s,
                        backendInfo = s.backendInfo,
                        lastError = null,
                    )
                }
                is LoadState.Failed -> _statusState.update {
                    it.copy(
                        state = InferenceState.ERROR,
                        lastHeader = null,
                        stats = engine.stats(),
                        lastError = state.error,
                    )
                }
            }
        }
    }

    override fun generate(request: GenerationRequest): Flow<TokenEvent> {
        val engine = engineRegistry.engineFor(ModelFormat.GGUF)
            ?: return flow {
                val err = AppError.UnsupportedArchitecture(
                    architecture = ModelFormat.GGUF.name,
                    technicalDetail = "No inference engine registered for GGUF format.",
                )
                _statusState.update { it.copy(state = InferenceState.ERROR, lastError = err) }
                emit(TokenEvent.Error(err))
            }

        _statusState.update { it.copy(state = InferenceState.GENERATING, lastError = null) }
        return engine.generate(request).onEach { event ->
            when (event) {
                is TokenEvent.Token -> Unit
                is TokenEvent.Done -> _statusState.update {
                    it.copy(
                        state = InferenceState.READY,
                        stats = event.stats,
                        backendInfo = event.stats.backendInfo,
                    )
                }
                is TokenEvent.Error -> _statusState.update {
                    it.copy(
                        state = InferenceState.ERROR,
                        stats = engine.stats(),
                        lastError = event.error,
                    )
                }
            }
        }
    }

    override suspend fun stop() {
        engineRegistry.engineFor(ModelFormat.GGUF)?.stop()
        _statusState.update { current ->
            val nextState = if (current.state == InferenceState.GENERATING || current.state == InferenceState.STOPPING) {
                InferenceState.READY
            } else {
                current.state
            }
            current.copy(state = nextState)
        }
    }

    override suspend fun unload() {
        val engine = engineRegistry.engineFor(ModelFormat.GGUF)
        engine?.unload()
        _statusState.update {
            InferenceGatewayStatus(
                state = InferenceState.IDLE,
                lastHeader = null,
                stats = engine?.stats() ?: com.cairn.inference.api.EngineStats(),
                backendInfo = engine?.stats()?.backendInfo ?: "unavailable",
            )
        }
    }

    override suspend fun setIdleTimeoutMinutes(minutes: Int) {
        idleTimeoutMinutes = minutes.coerceAtLeast(1)
    }
}
