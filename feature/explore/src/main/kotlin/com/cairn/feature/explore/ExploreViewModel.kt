package com.cairn.feature.explore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.compatibility.CompatibilityEvaluator
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.CompatibilityFilter
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.ModelSearchQuery
import com.cairn.domain.model.ModelSort
import com.cairn.domain.model.ModelSummary
import com.cairn.domain.model.ParameterSizeFilter
import com.cairn.domain.usecase.ObserveConnectivityUseCase
import com.cairn.domain.usecase.ObserveDeviceProfileUseCase
import com.cairn.domain.usecase.SearchModelsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExploreUiState(
    val searchText: String = "",
    val sort: ModelSort = ModelSort.DOWNLOADS,
    val parameterSize: ParameterSizeFilter = ParameterSizeFilter.ANY,
    val compatibilityFilter: CompatibilityFilter = CompatibilityFilter.ALL,
    val compatibleFirst: Boolean = true,
    val models: List<ModelSummary> = emptyList(),
    val nextCursorUrl: String? = null,
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val fromCache: Boolean = false,
    val isOffline: Boolean = false,
    val error: AppError? = null,
    val deviceProfile: DeviceProfile? = null,
) {
    val hasActiveFilters: Boolean
        get() = searchText.isNotBlank() ||
            parameterSize != ParameterSizeFilter.ANY ||
            compatibilityFilter != CompatibilityFilter.ALL
}

sealed interface ExploreEvent {
    data class SearchChanged(val text: String) : ExploreEvent
    data class QuickFamilySelected(val family: String) : ExploreEvent
    data object SubmitSearch : ExploreEvent
    data object ClearSearch : ExploreEvent
    data class SelectSort(val sort: ModelSort) : ExploreEvent
    data class SelectParameterSize(val filter: ParameterSizeFilter) : ExploreEvent
    data class SelectCompatibility(val filter: CompatibilityFilter) : ExploreEvent
    data object ToggleCompatibleFirst : ExploreEvent
    data object ResetFilters : ExploreEvent
    data object Retry : ExploreEvent
    data object LoadMore : ExploreEvent
}

@HiltViewModel
class ExploreViewModel @Inject constructor(
    private val searchModelsUseCase: SearchModelsUseCase,
    observeDeviceProfileUseCase: ObserveDeviceProfileUseCase,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExploreUiState())
    val uiState: StateFlow<ExploreUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var rawModels: List<ModelSummary> = emptyList()

    init {
        viewModelScope.launch {
            observeDeviceProfileUseCase().collect { profile ->
                _uiState.update { state ->
                    state.copy(
                        deviceProfile = profile,
                        models = sortModelsForDisplay(rawModels, state.compatibleFirst),
                    )
                }
            }
        }
        viewModelScope.launch {
            observeConnectivityUseCase()
                .catch { /* keep existing */ }
                .collect { status ->
                    val offline = !status.isOnline
                    val wasOffline = _uiState.value.isOffline
                    val hadEmptyError = _uiState.value.error != null && _uiState.value.models.isEmpty()
                    _uiState.update { it.copy(isOffline = offline) }
                    if (wasOffline && !offline && hadEmptyError) {
                        loadPage(reset = true, debounceMs = 0L)
                    }
                }
        }
        loadPage(reset = true, debounceMs = 0L)
    }

    fun onEvent(event: ExploreEvent) {
        when (event) {
            is ExploreEvent.SearchChanged -> {
                _uiState.update { it.copy(searchText = event.text) }
                loadPage(reset = true, debounceMs = SEARCH_DEBOUNCE_MS)
            }
            is ExploreEvent.QuickFamilySelected -> {
                val current = _uiState.value.searchText.trim()
                val next = if (current.equals(event.family, ignoreCase = true)) "" else event.family
                _uiState.update { it.copy(searchText = next) }
                loadPage(reset = true, debounceMs = 0L)
            }
            ExploreEvent.SubmitSearch -> loadPage(reset = true, debounceMs = 0L)
            ExploreEvent.ClearSearch -> {
                _uiState.update { it.copy(searchText = "") }
                loadPage(reset = true, debounceMs = 0L)
            }
            is ExploreEvent.SelectSort -> {
                _uiState.update { it.copy(sort = event.sort) }
                loadPage(reset = true, debounceMs = 0L)
            }
            is ExploreEvent.SelectParameterSize -> {
                _uiState.update { it.copy(parameterSize = event.filter) }
                loadPage(reset = true, debounceMs = 0L)
            }
            is ExploreEvent.SelectCompatibility -> {
                _uiState.update { it.copy(compatibilityFilter = event.filter) }
                loadPage(reset = true, debounceMs = 0L)
            }
            ExploreEvent.ToggleCompatibleFirst -> {
                _uiState.update { state ->
                    val next = !state.compatibleFirst
                    state.copy(
                        compatibleFirst = next,
                        models = sortModelsForDisplay(rawModels, next),
                    )
                }
            }
            ExploreEvent.ResetFilters -> {
                _uiState.update {
                    it.copy(
                        searchText = "",
                        parameterSize = ParameterSizeFilter.ANY,
                        compatibilityFilter = CompatibilityFilter.ALL,
                        compatibleFirst = true,
                    )
                }
                loadPage(reset = true, debounceMs = 0L)
            }
            ExploreEvent.Retry -> loadPage(reset = true, debounceMs = 0L)
            ExploreEvent.LoadMore -> {
                val state = _uiState.value
                if (!state.isLoading && !state.isLoadingMore && state.nextCursorUrl != null) {
                    loadPage(reset = false, debounceMs = 0L)
                }
            }
        }
    }

    private fun loadPage(reset: Boolean, debounceMs: Long) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val current = _uiState.value
            val cursor = if (reset) null else current.nextCursorUrl
            _uiState.update {
                if (reset) {
                    it.copy(isLoading = true, isLoadingMore = false, error = null)
                } else {
                    it.copy(isLoadingMore = true, error = null)
                }
            }

            val query = ModelSearchQuery(
                search = current.searchText.trim(),
                sort = current.sort,
                parameterSize = current.parameterSize,
                compatibility = current.compatibilityFilter,
                cursorUrl = cursor,
            )

            when (val result = searchModelsUseCase(query)) {
                is AppResult.Success -> {
                    val page = result.data
                    rawModels = if (reset) {
                        page.items
                    } else {
                        (rawModels + page.items).distinctBy { it.repoId }
                    }
                    _uiState.update { state ->
                        state.copy(
                            models = sortModelsForDisplay(rawModels, state.compatibleFirst),
                            nextCursorUrl = page.nextCursorUrl,
                            isLoading = false,
                            isLoadingMore = false,
                            fromCache = page.fromCache,
                            error = null,
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            isLoadingMore = false,
                            error = result.error,
                        )
                    }
                }
            }
        }
    }

    private fun sortModelsForDisplay(
        items: List<ModelSummary>,
        compatibleFirst: Boolean,
    ): List<ModelSummary> {
        if (!compatibleFirst) return items
        return items.sortedBy { CompatibilityEvaluator.rankOf(it.bestCompatibility) }
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 350L
    }
}
