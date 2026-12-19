package com.cairn.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.DownloadState
import com.cairn.domain.usecase.CancelDownloadUseCase
import com.cairn.domain.usecase.ClearTerminalDownloadsUseCase
import com.cairn.domain.usecase.ObserveConnectivityUseCase
import com.cairn.domain.usecase.ObserveDownloadsUseCase
import com.cairn.domain.usecase.PauseDownloadUseCase
import com.cairn.domain.usecase.ResumeDownloadUseCase
import com.cairn.domain.usecase.RetryDownloadUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DownloadsUiState(
    val isLoading: Boolean = true,
    val isOffline: Boolean = false,
    val groups: List<DownloadGroupSummary> = emptyList(),
    val actionError: AppError? = null,
) {
    val activeGroups: List<DownloadGroupSummary>
        get() = groups.filter { it.aggregateState.isActive }

    val attentionGroups: List<DownloadGroupSummary>
        get() = groups.filter {
            it.aggregateState == DownloadState.PAUSED || it.aggregateState == DownloadState.FAILED
        }

    val terminalGroups: List<DownloadGroupSummary>
        get() = groups.filter {
            it.aggregateState == DownloadState.COMPLETED || it.aggregateState == DownloadState.CANCELLED
        }

    val hasClearableItems: Boolean
        get() = groups.any { it.aggregateState.isTerminal }
}

sealed interface DownloadsEvent {
    data class Pause(val groupId: String) : DownloadsEvent
    data class Resume(val groupId: String) : DownloadsEvent
    data class Retry(val groupId: String) : DownloadsEvent
    data class Cancel(val groupId: String) : DownloadsEvent
    data object ClearTerminal : DownloadsEvent
    data object DismissError : DownloadsEvent
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    observeDownloadsUseCase: ObserveDownloadsUseCase,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
    private val pauseDownloadUseCase: PauseDownloadUseCase,
    private val resumeDownloadUseCase: ResumeDownloadUseCase,
    private val retryDownloadUseCase: RetryDownloadUseCase,
    private val cancelDownloadUseCase: CancelDownloadUseCase,
    private val clearTerminalDownloadsUseCase: ClearTerminalDownloadsUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DownloadsUiState())
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            observeDownloadsUseCase()
                .catch { throwable ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            actionError = AppError.Unknown(throwable.message),
                        )
                    }
                }
                .collect { items ->
                    _uiState.update {
                        it.copy(isLoading = false, groups = items)
                    }
                }
        }
        viewModelScope.launch {
            observeConnectivityUseCase()
                .catch { /* keep existing connectivity */ }
                .collect { status ->
                    _uiState.update { it.copy(isOffline = !status.isOnline) }
                }
        }
    }

    fun onEvent(event: DownloadsEvent) {
        when (event) {
            is DownloadsEvent.Pause -> runAction { pauseDownloadUseCase(event.groupId) }
            is DownloadsEvent.Resume -> runAction { resumeDownloadUseCase(event.groupId) }
            is DownloadsEvent.Retry -> runAction { retryDownloadUseCase(event.groupId) }
            is DownloadsEvent.Cancel -> runAction { cancelDownloadUseCase(event.groupId) }
            DownloadsEvent.ClearTerminal -> runAction { clearTerminalDownloadsUseCase() }
            DownloadsEvent.DismissError -> _uiState.update { it.copy(actionError = null) }
        }
    }

    private fun runAction(block: suspend () -> AppResult<*>) {
        viewModelScope.launch {
            _uiState.update { it.copy(actionError = null) }
            when (val result = block()) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> _uiState.update { it.copy(actionError = result.error) }
            }
        }
    }
}
