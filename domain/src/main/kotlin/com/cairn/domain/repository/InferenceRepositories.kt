package com.cairn.domain.repository

import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BenchmarkRunOutcome
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.ChatTurn
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InferenceStreamEvent
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.SamplingParams
import kotlinx.coroutines.flow.Flow

interface InferenceRepository {
    fun observeRuntimeStatus(): Flow<InferenceRuntimeStatus>

    suspend fun evaluatePreflight(
        installedModelId: String,
        configOverride: ModelInferenceConfig? = null,
    ): AppResult<InferencePreflightResult>

    suspend fun loadModel(
        installedModelId: String,
        allowNotRecommended: Boolean = false,
        configOverride: ModelInferenceConfig? = null,
    ): AppResult<InferenceRuntimeStatus>

    fun generateTurn(
        turns: List<ChatTurn>,
        systemPrompt: String?,
        sampling: SamplingParams = SamplingParams(),
    ): Flow<InferenceStreamEvent>

    suspend fun runQuickBenchmark(installedModelId: String): AppResult<BenchmarkRunOutcome>

    suspend fun stopGeneration(): AppResult<Unit>

    suspend fun unloadModel(): AppResult<Unit>

    suspend fun saveModelConfig(installedModelId: String, config: ModelInferenceConfig): AppResult<Unit>

    suspend fun resetModelConfig(installedModelId: String): AppResult<ModelInferenceConfig>

    fun defaultConfigForDevice(installedModelId: String): ModelInferenceConfig
}

interface BenchmarkRepository {
    fun observeBenchmarks(installedModelId: String): Flow<List<BenchmarkSummary>>

    fun observeAllBenchmarks(): Flow<List<BenchmarkSummary>>

    suspend fun recordBenchmark(summary: BenchmarkSummary): AppResult<Unit>

    suspend fun clearBenchmarks(): AppResult<Unit>
}
