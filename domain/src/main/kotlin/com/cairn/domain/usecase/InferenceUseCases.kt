package com.cairn.domain.usecase

import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BenchmarkRunOutcome
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.ChatTurn
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InferenceStreamEvent
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.SamplingParams
import com.cairn.domain.repository.BenchmarkRepository
import com.cairn.domain.repository.InferenceRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveInferenceStatusUseCase @Inject constructor(private val repository: InferenceRepository) {
    operator fun invoke(): Flow<InferenceRuntimeStatus> = repository.observeRuntimeStatus()
}

class EvaluateInferencePreflightUseCase @Inject constructor(private val repository: InferenceRepository) {
    suspend operator fun invoke(
        installedModelId: String,
        configOverride: ModelInferenceConfig? = null,
    ): AppResult<InferencePreflightResult> = repository.evaluatePreflight(installedModelId, configOverride)
}

class LoadModelForInferenceUseCase @Inject constructor(private val repository: InferenceRepository) {
    suspend operator fun invoke(
        installedModelId: String,
        allowNotRecommended: Boolean = false,
        configOverride: ModelInferenceConfig? = null,
    ): AppResult<InferenceRuntimeStatus> = repository.loadModel(
        installedModelId = installedModelId,
        allowNotRecommended = allowNotRecommended,
        configOverride = configOverride,
    )
}

class GenerateInferenceTurnUseCase @Inject constructor(private val repository: InferenceRepository) {
    operator fun invoke(
        turns: List<ChatTurn>,
        systemPrompt: String?,
        sampling: SamplingParams = SamplingParams(),
    ): Flow<InferenceStreamEvent> = repository.generateTurn(turns, systemPrompt, sampling)
}

class RunBenchmarkUseCase @Inject constructor(private val repository: InferenceRepository) {
    suspend operator fun invoke(installedModelId: String): AppResult<BenchmarkRunOutcome> =
        repository.runQuickBenchmark(installedModelId)
}

class StopInferenceGenerationUseCase @Inject constructor(private val repository: InferenceRepository) {
    suspend operator fun invoke(): AppResult<Unit> = repository.stopGeneration()
}

class UnloadInferenceModelUseCase @Inject constructor(private val repository: InferenceRepository) {
    suspend operator fun invoke(): AppResult<Unit> = repository.unloadModel()
}

class SaveModelInferenceConfigUseCase @Inject constructor(private val repository: InferenceRepository) {
    suspend operator fun invoke(installedModelId: String, config: ModelInferenceConfig): AppResult<Unit> =
        repository.saveModelConfig(installedModelId, config)
}

class ResetModelInferenceConfigUseCase @Inject constructor(private val repository: InferenceRepository) {
    suspend operator fun invoke(installedModelId: String): AppResult<ModelInferenceConfig> =
        repository.resetModelConfig(installedModelId)
}

class ObserveBenchmarksUseCase @Inject constructor(private val repository: BenchmarkRepository) {
    operator fun invoke(installedModelId: String): Flow<List<BenchmarkSummary>> =
        repository.observeBenchmarks(installedModelId)
}

class ObserveAllBenchmarksUseCase @Inject constructor(private val repository: BenchmarkRepository) {
    operator fun invoke(): Flow<List<BenchmarkSummary>> = repository.observeAllBenchmarks()
}

class ClearBenchmarksUseCase @Inject constructor(private val repository: BenchmarkRepository) {
    suspend operator fun invoke(): AppResult<Unit> = repository.clearBenchmarks()
}
