package com.cairn.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ConversationListItem
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.NetworkStatus
import com.cairn.domain.usecase.AcknowledgeCrashReportsUseCase
import com.cairn.domain.usecase.AnalyzeDeviceUseCase
import com.cairn.domain.usecase.ObserveConnectivityUseCase
import com.cairn.domain.usecase.ObserveConversationsUseCase
import com.cairn.domain.usecase.ObserveCrashReportsUseCase
import com.cairn.domain.usecase.ObserveDeviceProfileUseCase
import com.cairn.domain.usecase.ObserveDownloadsUseCase
import com.cairn.domain.usecase.ObserveInferenceStatusUseCase
import com.cairn.domain.usecase.ObserveInstalledModelsUseCase
import com.cairn.domain.usecase.UnloadInferenceModelUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InferenceSpikeOverview(
    val engineId: String,
    val nativeLibraryLoaded: Boolean,
    val llamaCppCompiledIn: Boolean,
    val backendInfo: String,
)

data class HomeUiState(
    val isLoading: Boolean = true,
    val deviceProfile: DeviceProfile? = null,
    val defaultInstalledModel: InstalledModel? = null,
    val installedCount: Int = 0,
    val activeDownload: DownloadGroupSummary? = null,
    val runtimeStatus: InferenceRuntimeStatus = InferenceRuntimeStatus(),
    val recentConversations: List<ConversationListItem> = emptyList(),
    val networkStatus: NetworkStatus = NetworkStatus(),
    val unacknowledgedCrashCount: Int = 0,
    val error: AppError? = null,
)

@HiltViewModel
@Suppress("LongParameterList")
class HomeViewModel @Inject constructor(
    private val observeDeviceProfileUseCase: ObserveDeviceProfileUseCase,
    private val analyzeDeviceUseCase: AnalyzeDeviceUseCase,
    observeInstalledModelsUseCase: ObserveInstalledModelsUseCase,
    observeDownloadsUseCase: ObserveDownloadsUseCase,
    observeInferenceStatusUseCase: ObserveInferenceStatusUseCase,
    observeConversationsUseCase: ObserveConversationsUseCase,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
    observeCrashReportsUseCase: ObserveCrashReportsUseCase,
    private val acknowledgeCrashReportsUseCase: AcknowledgeCrashReportsUseCase,
    private val unloadInferenceModelUseCase: UnloadInferenceModelUseCase,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = mutableUiState.asStateFlow()

    init {
        viewModelScope.launch {
            observeDeviceProfileUseCase().collect { profile ->
                if (profile != null) {
                    mutableUiState.update { it.copy(isLoading = false, deviceProfile = profile, error = null) }
                }
            }
        }
        viewModelScope.launch {
            observeInstalledModelsUseCase()
                .catch { /* keep existing */ }
                .collect { models ->
                    val defaultModel = models.firstOrNull { it.isDefault } ?: models.firstOrNull()
                    mutableUiState.update {
                        it.copy(defaultInstalledModel = defaultModel, installedCount = models.size)
                    }
                }
        }
        viewModelScope.launch {
            observeDownloadsUseCase()
                .catch { /* keep existing */ }
                .collect { groups ->
                    val active = groups.firstOrNull {
                        it.aggregateState.isActive || it.aggregateState == DownloadState.PAUSED
                    }
                    mutableUiState.update { it.copy(activeDownload = active) }
                }
        }
        viewModelScope.launch {
            observeInferenceStatusUseCase()
                .catch { /* keep existing */ }
                .collect { status ->
                    mutableUiState.update { it.copy(runtimeStatus = status) }
                }
        }
        viewModelScope.launch {
            observeConversationsUseCase()
                .catch { /* keep existing */ }
                .collect { conversations ->
                    mutableUiState.update { it.copy(recentConversations = conversations.take(3)) }
                }
        }
        viewModelScope.launch {
            observeConnectivityUseCase()
                .catch { /* keep existing */ }
                .collect { status ->
                    mutableUiState.update { it.copy(networkStatus = status) }
                }
        }
        viewModelScope.launch {
            observeCrashReportsUseCase()
                .catch { /* keep existing */ }
                .collect { reports ->
                    val count = reports.count { !it.acknowledged }
                    mutableUiState.update { it.copy(unacknowledgedCrashCount = count) }
                }
        }
        ensureDeviceProfile()
    }

    fun dismissCrashNotice() {
        viewModelScope.launch {
            acknowledgeCrashReportsUseCase()
        }
    }

    fun unloadActiveModel() {
        viewModelScope.launch {
            unloadInferenceModelUseCase()
        }
    }

    fun refreshProfile() {
        viewModelScope.launch {
            mutableUiState.update { it.copy(isLoading = it.deviceProfile == null, error = null) }
            when (val result = analyzeDeviceUseCase(forceRefresh = true)) {
                is AppResult.Success -> {
                    mutableUiState.update { it.copy(isLoading = false, deviceProfile = result.data, error = null) }
                }
                is AppResult.Failure -> {
                    mutableUiState.update { it.copy(isLoading = false, error = result.error) }
                }
            }
        }
    }

    private fun ensureDeviceProfile() {
        viewModelScope.launch {
            when (val result = analyzeDeviceUseCase(forceRefresh = false)) {
                is AppResult.Success -> {
                    mutableUiState.update { it.copy(isLoading = false, deviceProfile = result.data, error = null) }
                }
                is AppResult.Failure -> {
                    mutableUiState.update { it.copy(isLoading = false, error = result.error) }
                }
            }
        }
    }
}
