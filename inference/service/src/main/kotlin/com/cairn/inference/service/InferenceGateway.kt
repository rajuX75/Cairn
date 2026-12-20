package com.cairn.inference.service

import com.cairn.domain.error.AppError
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.GgufHeaderSummary
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.TokenEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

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
