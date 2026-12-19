package com.cairn.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.usecase.AnalyzeDeviceUseCase
import com.cairn.domain.usecase.CompleteOnboardingUseCase
import com.cairn.domain.usecase.ObserveDeviceProfileUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface DeviceAnalysisUiState {
    data object Loading : DeviceAnalysisUiState
    data class Success(
        val profile: DeviceProfile,
        val isRefreshing: Boolean = false,
        val isCompleting: Boolean = false,
    ) : DeviceAnalysisUiState

    data class Error(val error: AppError) : DeviceAnalysisUiState
}

sealed interface DeviceAnalysisEvent {
    data object Refresh : DeviceAnalysisEvent
    data object CompleteOnboarding : DeviceAnalysisEvent
}

sealed interface DeviceAnalysisEffect {
    data object ProceedAfterOnboarding : DeviceAnalysisEffect
}

@HiltViewModel
class DeviceAnalysisViewModel @Inject constructor(
    private val analyzeDeviceUseCase: AnalyzeDeviceUseCase,
    private val observeDeviceProfileUseCase: ObserveDeviceProfileUseCase,
    private val completeOnboardingUseCase: CompleteOnboardingUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow<DeviceAnalysisUiState>(DeviceAnalysisUiState.Loading)
    val uiState: StateFlow<DeviceAnalysisUiState> = _uiState.asStateFlow()

    private val _effects = Channel<DeviceAnalysisEffect>(Channel.BUFFERED)
    val effects: Flow<DeviceAnalysisEffect> = _effects.receiveAsFlow()

    private var analysisJob: Job? = null

    init {
        viewModelScope.launch {
            runCatching {
                observeDeviceProfileUseCase()
                    .catch { /* Probe result from runAnalysis handles user-facing errors. */ }
                    .collect { profile ->
                        if (profile != null) {
                            val activeRefresh = analysisJob?.isActive == true
                            _uiState.update { current ->
                                val completing = (current as? DeviceAnalysisUiState.Success)?.isCompleting ?: false
                                DeviceAnalysisUiState.Success(
                                    profile = profile,
                                    isRefreshing = activeRefresh,
                                    isCompleting = completing,
                                )
                            }
                        }
                    }
            }.onFailure { error ->
                if (error is CancellationException) throw error
            }
        }
        runAnalysis(forceRefresh = true)
    }

    fun onEvent(event: DeviceAnalysisEvent) {
        when (event) {
            DeviceAnalysisEvent.Refresh -> runAnalysis(forceRefresh = true)
            DeviceAnalysisEvent.CompleteOnboarding -> completeOnboarding()
        }
    }

    private fun completeOnboarding() {
        val current = _uiState.value
        if (current is DeviceAnalysisUiState.Success && current.isCompleting) return

        viewModelScope.launch {
            _uiState.update { state ->
                if (state is DeviceAnalysisUiState.Success) state.copy(isCompleting = true) else state
            }
            val result = runCatching { completeOnboardingUseCase() }
            result.exceptionOrNull()?.let { error ->
                if (error is CancellationException) throw error
            }
            _effects.send(DeviceAnalysisEffect.ProceedAfterOnboarding)
        }
    }

    private fun runAnalysis(forceRefresh: Boolean) {
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            _uiState.update { current ->
                when (current) {
                    is DeviceAnalysisUiState.Success -> current.copy(isRefreshing = true)
                    else -> DeviceAnalysisUiState.Loading
                }
            }
            val result = runCatching { analyzeDeviceUseCase(forceRefresh = forceRefresh) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                }
                .getOrElse { error ->
                    AppResult.Failure(AppError.Unknown(technicalDetail = error.message))
                }

            when (result) {
                is AppResult.Success -> {
                    _uiState.update { current ->
                        val completing = (current as? DeviceAnalysisUiState.Success)?.isCompleting ?: false
                        DeviceAnalysisUiState.Success(
                            profile = result.data,
                            isRefreshing = false,
                            isCompleting = completing,
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.value = DeviceAnalysisUiState.Error(result.error)
                }
            }
        }
    }
}
