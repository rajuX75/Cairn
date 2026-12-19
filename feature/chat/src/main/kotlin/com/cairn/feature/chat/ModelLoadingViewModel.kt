package com.cairn.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BenchmarkRunOutcome
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatTurn
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InferenceStreamEvent
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.KvCacheType
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.usecase.EvaluateInferencePreflightUseCase
import com.cairn.domain.usecase.GenerateInferenceTurnUseCase
import com.cairn.domain.usecase.LoadModelForInferenceUseCase
import com.cairn.domain.usecase.ObserveBenchmarksUseCase
import com.cairn.domain.usecase.ObserveInferenceStatusUseCase
import com.cairn.domain.usecase.ObserveInstalledModelsUseCase
import com.cairn.domain.usecase.RunBenchmarkUseCase
import com.cairn.domain.usecase.SaveModelInferenceConfigUseCase
import com.cairn.domain.usecase.StopInferenceGenerationUseCase
import com.cairn.domain.usecase.UnloadInferenceModelUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModelLoadingUiState(
    val isInitializing: Boolean = true,
    val model: InstalledModel? = null,
    val preflight: InferencePreflightResult? = null,
    val runtimeStatus: InferenceRuntimeStatus = InferenceRuntimeStatus(),
    val pendingRiskConfirmation: Boolean = false,
    val promptInput: String = "Explain in two sentences why local AI protects privacy.",
    val outputText: String = "",
    val truncatedTurnCount: Int = 0,
    val sharedPrefixChars: Int = 0,
    val recentBenchmarks: List<BenchmarkSummary> = emptyList(),
    val isRunningBenchmark: Boolean = false,
    val lastBenchmarkOutcome: BenchmarkRunOutcome? = null,
    val localError: AppError? = null,
)

sealed interface ModelLoadingEvent {
    data class LoadRequested(val allowNotRecommended: Boolean = false) : ModelLoadingEvent
    data object DismissRiskDialog : ModelLoadingEvent
    data object RetryWithReducedContext : ModelLoadingEvent
    data object CancelOrUnload : ModelLoadingEvent
    data class UpdatePrompt(val prompt: String) : ModelLoadingEvent
    data object GenerateSampleTurn : ModelLoadingEvent
    data object RunQuickBenchmark : ModelLoadingEvent
    data object StopGeneration : ModelLoadingEvent
    data object DismissError : ModelLoadingEvent
}

@HiltViewModel
@Suppress("LongParameterList")
class ModelLoadingViewModel @Inject constructor(
    private val observeInstalledModelsUseCase: ObserveInstalledModelsUseCase,
    private val observeInferenceStatusUseCase: ObserveInferenceStatusUseCase,
    private val evaluatePreflightUseCase: EvaluateInferencePreflightUseCase,
    private val loadModelForInferenceUseCase: LoadModelForInferenceUseCase,
    private val unloadInferenceModelUseCase: UnloadInferenceModelUseCase,
    private val generateInferenceTurnUseCase: GenerateInferenceTurnUseCase,
    private val runBenchmarkUseCase: RunBenchmarkUseCase,
    private val stopInferenceGenerationUseCase: StopInferenceGenerationUseCase,
    private val saveModelInferenceConfigUseCase: SaveModelInferenceConfigUseCase,
    private val observeBenchmarksUseCase: ObserveBenchmarksUseCase,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(ModelLoadingUiState())
    val uiState: StateFlow<ModelLoadingUiState> = mutableUiState.asStateFlow()

    private var activeModelId: String? = null
    private var generationJob: Job? = null
    private var benchmarksJob: Job? = null

    init {
        viewModelScope.launch {
            observeInferenceStatusUseCase()
                .catch { /* keep last status */ }
                .collect { status ->
                    mutableUiState.update { it.copy(runtimeStatus = status) }
                }
        }
    }

    fun initialize(installedModelId: String) {
        if (activeModelId == installedModelId && mutableUiState.value.model != null) return
        activeModelId = installedModelId
        observeBenchmarks(installedModelId)

        viewModelScope.launch {
            mutableUiState.update { it.copy(isInitializing = true, localError = null) }
            val model = observeInstalledModelsUseCase().firstOrNull()
                ?.firstOrNull { it.id == installedModelId }
            if (model == null) {
                mutableUiState.update {
                    it.copy(
                        isInitializing = false,
                        localError = AppError.Unknown("Installed model not found."),
                    )
                }
                return@launch
            }
            val preflight = when (val res = evaluatePreflightUseCase(installedModelId)) {
                is AppResult.Success -> res.data
                is AppResult.Failure -> {
                    mutableUiState.update { it.copy(isInitializing = false, model = model, localError = res.error) }
                    return@launch
                }
            }

            mutableUiState.update {
                it.copy(
                    isInitializing = false,
                    model = model,
                    preflight = preflight,
                )
            }

            val status = mutableUiState.value.runtimeStatus
            val alreadyLoaded = status.loadedModelId == installedModelId &&
                (status.state == InferenceLifecycleState.READY || status.state == InferenceLifecycleState.GENERATING)
            if (!alreadyLoaded && !preflight.isBlocked) {
                if (preflight.requiresRiskConfirmation) {
                    mutableUiState.update { it.copy(pendingRiskConfirmation = true) }
                } else {
                    startLoad(allowNotRecommended = false)
                }
            }
        }
    }

    fun onEvent(event: ModelLoadingEvent) {
        when (event) {
            is ModelLoadingEvent.LoadRequested -> {
                mutableUiState.update { it.copy(pendingRiskConfirmation = false, localError = null) }
                val preflight = mutableUiState.value.preflight
                if (preflight?.requiresRiskConfirmation == true && !event.allowNotRecommended) {
                    mutableUiState.update { it.copy(pendingRiskConfirmation = true) }
                } else {
                    startLoad(allowNotRecommended = event.allowNotRecommended)
                }
            }
            ModelLoadingEvent.DismissRiskDialog -> mutableUiState.update { it.copy(pendingRiskConfirmation = false) }
            ModelLoadingEvent.RetryWithReducedContext -> retryWithReducedContext()
            ModelLoadingEvent.CancelOrUnload -> cancelOrUnload()
            is ModelLoadingEvent.UpdatePrompt -> mutableUiState.update { it.copy(promptInput = event.prompt) }
            ModelLoadingEvent.GenerateSampleTurn -> generateSampleTurn()
            ModelLoadingEvent.RunQuickBenchmark -> runQuickBenchmark()
            ModelLoadingEvent.StopGeneration -> stopGeneration()
            ModelLoadingEvent.DismissError -> mutableUiState.update { it.copy(localError = null) }
        }
    }

    private fun observeBenchmarks(installedModelId: String) {
        benchmarksJob?.cancel()
        benchmarksJob = viewModelScope.launch {
            observeBenchmarksUseCase(installedModelId)
                .catch { /* keep empty */ }
                .collect { list ->
                    mutableUiState.update { it.copy(recentBenchmarks = list.take(5)) }
                }
        }
    }

    private fun startLoad(allowNotRecommended: Boolean, overrideConfig: ModelInferenceConfig? = null) {
        val id = activeModelId ?: return
        viewModelScope.launch {
            mutableUiState.update { it.copy(localError = null) }
            when (
                val res = loadModelForInferenceUseCase(
                    installedModelId = id,
                    allowNotRecommended = allowNotRecommended,
                    configOverride = overrideConfig,
                )
            ) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> mutableUiState.update { it.copy(localError = res.error) }
            }
        }
    }

    private fun retryWithReducedContext() {
        val id = activeModelId ?: return
        val currentCfg = mutableUiState.value.model?.inferenceConfig
            ?: mutableUiState.value.preflight?.recommendedConfig
            ?: ModelInferenceConfig()
        val currentCtx = mutableUiState.value.preflight?.effectiveContextLength
            ?.takeIf { it > 0 }
            ?: currentCfg.defaultContextLength
        val nextCtx = when {
            currentCtx > 2048 -> 2048
            currentCtx > 1024 -> 1024
            else -> 512
        }
        val reduced = currentCfg.copy(
            defaultContextLength = nextCtx,
            kvCacheType = KvCacheType.F16,
            useMmap = true,
            experimentalGpuEnabled = false,
            gpuLayers = 0,
        )
        viewModelScope.launch {
            saveModelInferenceConfigUseCase(id, reduced)
            val refreshedPreflight = (evaluatePreflightUseCase(id, reduced) as? AppResult.Success)?.data
            mutableUiState.update { it.copy(preflight = refreshedPreflight, localError = null) }
            startLoad(allowNotRecommended = true, overrideConfig = reduced)
        }
    }

    private fun cancelOrUnload() {
        generationJob?.cancel()
        viewModelScope.launch {
            unloadInferenceModelUseCase()
            mutableUiState.update { it.copy(localError = null) }
        }
    }

    private fun generateSampleTurn() {
        val prompt = mutableUiState.value.promptInput.trim()
        if (prompt.isEmpty()) return
        generationJob?.cancel()
        mutableUiState.update {
            it.copy(
                outputText = "",
                truncatedTurnCount = 0,
                sharedPrefixChars = 0,
                localError = null,
            )
        }
        val turns = listOf(ChatTurn(id = UUID.randomUUID().toString(), role = ChatRole.USER, content = prompt))
        generationJob = viewModelScope.launch {
            generateInferenceTurnUseCase(turns = turns, systemPrompt = null).collect { event ->
                when (event) {
                    is InferenceStreamEvent.Started -> mutableUiState.update {
                        it.copy(
                            truncatedTurnCount = event.formattedPrompt.truncatedTurnCount,
                            sharedPrefixChars = event.formattedPrompt.sharedPrefixChars,
                        )
                    }
                    is InferenceStreamEvent.Token -> mutableUiState.update {
                        it.copy(outputText = it.outputText + event.text)
                    }
                    is InferenceStreamEvent.Completed -> mutableUiState.update {
                        it.copy(outputText = event.fullText)
                    }
                    is InferenceStreamEvent.Cancelled -> Unit
                    is InferenceStreamEvent.Failed -> mutableUiState.update {
                        it.copy(localError = event.error)
                    }
                }
            }
        }
    }

    private fun runQuickBenchmark() {
        val id = activeModelId ?: return
        if (mutableUiState.value.isRunningBenchmark) return
        viewModelScope.launch {
            mutableUiState.update { it.copy(isRunningBenchmark = true, localError = null) }
            when (val res = runBenchmarkUseCase(id)) {
                is AppResult.Success -> mutableUiState.update {
                    it.copy(isRunningBenchmark = false, lastBenchmarkOutcome = res.data)
                }
                is AppResult.Failure -> mutableUiState.update {
                    it.copy(isRunningBenchmark = false, localError = res.error)
                }
            }
        }
    }

    private fun stopGeneration() {
        viewModelScope.launch {
            stopInferenceGenerationUseCase()
        }
    }
}
