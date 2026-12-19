package com.cairn.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.StorageBreakdown
import com.cairn.domain.usecase.CleanOrphanedStorageUseCase
import com.cairn.domain.usecase.ObserveStorageBreakdownUseCase
import com.cairn.domain.usecase.RefreshStorageBreakdownUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StorageUiState(
    val isLoading: Boolean = true,
    val breakdown: StorageBreakdown? = null,
    val isCleaning: Boolean = false,
    val reclaimedBytesNotice: Long? = null,
    val error: AppError? = null,
)

sealed interface StorageEvent {
    data object Refresh : StorageEvent
    data object CleanOrphans : StorageEvent
    data object DismissNotice : StorageEvent
}

@HiltViewModel
class StorageViewModel @Inject constructor(
    observeStorageBreakdownUseCase: ObserveStorageBreakdownUseCase,
    private val refreshStorageBreakdownUseCase: RefreshStorageBreakdownUseCase,
    private val cleanOrphanedStorageUseCase: CleanOrphanedStorageUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StorageUiState())
    val uiState: StateFlow<StorageUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            observeStorageBreakdownUseCase()
                .catch { t -> _uiState.update { it.copy(isLoading = false, error = AppError.Unknown(t.message)) } }
                .collect { breakdown ->
                    _uiState.update { it.copy(isLoading = false, breakdown = breakdown, error = null) }
                }
        }
    }

    fun onEvent(event: StorageEvent) {
        when (event) {
            StorageEvent.Refresh -> refresh()
            StorageEvent.CleanOrphans -> cleanOrphans()
            StorageEvent.DismissNotice -> _uiState.update { it.copy(reclaimedBytesNotice = null, error = null) }
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(error = null) }
            when (val res = refreshStorageBreakdownUseCase()) {
                is AppResult.Success -> _uiState.update { it.copy(isLoading = false, breakdown = res.data) }
                is AppResult.Failure -> _uiState.update { it.copy(isLoading = false, error = res.error) }
            }
        }
    }

    private fun cleanOrphans() {
        _uiState.update { it.copy(isCleaning = true, error = null, reclaimedBytesNotice = null) }
        viewModelScope.launch {
            when (val res = cleanOrphanedStorageUseCase()) {
                is AppResult.Success -> _uiState.update {
                    it.copy(isCleaning = false, reclaimedBytesNotice = res.data)
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(isCleaning = false, error = res.error)
                }
            }
        }
    }
}
