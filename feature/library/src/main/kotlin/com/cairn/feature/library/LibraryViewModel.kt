package com.cairn.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.StorageBreakdown
import com.cairn.domain.usecase.DeleteInstalledModelUseCase
import com.cairn.domain.usecase.ImportLocalGgufUseCase
import com.cairn.domain.usecase.ObserveConnectivityUseCase
import com.cairn.domain.usecase.ObserveDownloadsUseCase
import com.cairn.domain.usecase.ObserveInferenceStatusUseCase
import com.cairn.domain.usecase.ObserveInstalledModelsUseCase
import com.cairn.domain.usecase.ObserveStorageBreakdownUseCase
import com.cairn.domain.usecase.RedownloadInstalledModelUseCase
import com.cairn.domain.usecase.SetDefaultModelUseCase
import com.cairn.domain.usecase.UnloadInferenceModelUseCase
import com.cairn.domain.usecase.VerifyInstalledModelUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryNoticeType {
    IMPORTED_UNVERIFIED,
    VERIFY_PASSED,
    REDOWNLOAD_QUEUED,
}

data class LibraryNotice(val type: LibraryNoticeType, val modelName: String)

data class LibraryUiState(
    val isLoading: Boolean = true,
    val isOffline: Boolean = false,
    val models: List<InstalledModel> = emptyList(),
    val activeDownloadsCount: Int = 0,
    val storageBreakdown: StorageBreakdown? = null,
    val runtimeStatus: InferenceRuntimeStatus = InferenceRuntimeStatus(),
    val isImporting: Boolean = false,
    val verifyingModelIds: Set<String> = emptySet(),
    val pendingDeleteModel: InstalledModel? = null,
    val error: AppError? = null,
    val notice: LibraryNotice? = null,
)

sealed interface LibraryEvent {
    data class SetDefault(val installedModelId: String) : LibraryEvent
    data class VerifyModel(val installedModelId: String) : LibraryEvent
    data class RequestDelete(val model: InstalledModel) : LibraryEvent
    data object CancelDelete : LibraryEvent
    data object ConfirmDelete : LibraryEvent
    data class RedownloadModel(val installedModelId: String) : LibraryEvent
    data class ImportLocalUri(val uriString: String) : LibraryEvent
    data object UnloadActiveModel : LibraryEvent
    data object DismissError : LibraryEvent
    data object DismissNotice : LibraryEvent
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    observeInstalledModelsUseCase: ObserveInstalledModelsUseCase,
    observeDownloadsUseCase: ObserveDownloadsUseCase,
    observeStorageBreakdownUseCase: ObserveStorageBreakdownUseCase,
    observeInferenceStatusUseCase: ObserveInferenceStatusUseCase,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
    private val setDefaultModelUseCase: SetDefaultModelUseCase,
    private val verifyInstalledModelUseCase: VerifyInstalledModelUseCase,
    private val deleteInstalledModelUseCase: DeleteInstalledModelUseCase,
    private val redownloadInstalledModelUseCase: RedownloadInstalledModelUseCase,
    private val importLocalGgufUseCase: ImportLocalGgufUseCase,
    private val unloadInferenceModelUseCase: UnloadInferenceModelUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            observeInstalledModelsUseCase()
                .catch { t -> _uiState.update { it.copy(isLoading = false, error = AppError.Unknown(t.message)) } }
                .collect { items ->
                    val sorted = items.sortedWith(
                        compareBy<InstalledModel>(
                            {
                                com.cairn.domain.compatibility.CompatibilityEvaluator
                                    .looksLikeAuxiliaryFileName(it.displayName)
                            },
                            { !it.isDefault },
                            { it.totalSizeBytes },
                        ),
                    )
                    _uiState.update { it.copy(isLoading = false, models = sorted) }
                }
        }
        viewModelScope.launch {
            observeDownloadsUseCase()
                .catch { /* keep existing count */ }
                .collect { groups ->
                    val active = groups.count { it.aggregateState.isActive }
                    _uiState.update { it.copy(activeDownloadsCount = active) }
                }
        }
        viewModelScope.launch {
            observeStorageBreakdownUseCase()
                .catch { /* keep existing breakdown */ }
                .collect { breakdown ->
                    _uiState.update { it.copy(storageBreakdown = breakdown) }
                }
        }
        viewModelScope.launch {
            observeInferenceStatusUseCase()
                .catch { /* keep existing status */ }
                .collect { status ->
                    _uiState.update { it.copy(runtimeStatus = status) }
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

    fun onEvent(event: LibraryEvent) {
        when (event) {
            is LibraryEvent.SetDefault -> runMutation { setDefaultModelUseCase(event.installedModelId) }
            is LibraryEvent.VerifyModel -> verifyModel(event.installedModelId)
            is LibraryEvent.RequestDelete -> _uiState.update { it.copy(pendingDeleteModel = event.model) }
            LibraryEvent.CancelDelete -> _uiState.update { it.copy(pendingDeleteModel = null) }
            LibraryEvent.ConfirmDelete -> confirmDelete()
            is LibraryEvent.RedownloadModel -> redownloadModel(event.installedModelId)
            is LibraryEvent.ImportLocalUri -> importLocalUri(event.uriString)
            LibraryEvent.UnloadActiveModel -> runMutation { unloadInferenceModelUseCase() }
            LibraryEvent.DismissError -> _uiState.update { it.copy(error = null) }
            LibraryEvent.DismissNotice -> _uiState.update { it.copy(notice = null) }
        }
    }

    private fun verifyModel(installedModelId: String) {
        _uiState.update { it.copy(verifyingModelIds = it.verifyingModelIds + installedModelId, error = null) }
        viewModelScope.launch {
            when (val res = verifyInstalledModelUseCase(installedModelId)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        verifyingModelIds = it.verifyingModelIds - installedModelId,
                        notice = LibraryNotice(LibraryNoticeType.VERIFY_PASSED, res.data.displayName),
                    )
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(
                        verifyingModelIds = it.verifyingModelIds - installedModelId,
                        error = res.error,
                    )
                }
            }
        }
    }

    private fun confirmDelete() {
        val target = _uiState.value.pendingDeleteModel ?: return
        _uiState.update { it.copy(pendingDeleteModel = null, error = null) }
        runMutation { deleteInstalledModelUseCase(target.id) }
    }

    private fun redownloadModel(installedModelId: String) {
        _uiState.update { it.copy(error = null, notice = null) }
        viewModelScope.launch {
            when (val res = redownloadInstalledModelUseCase(installedModelId)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        notice = LibraryNotice(LibraryNoticeType.REDOWNLOAD_QUEUED, res.data.displayName),
                    )
                }
                is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
            }
        }
    }

    private fun importLocalUri(uriString: String) {
        _uiState.update { it.copy(isImporting = true, error = null, notice = null) }
        viewModelScope.launch {
            when (val res = importLocalGgufUseCase(uriString = uriString)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        isImporting = false,
                        notice = LibraryNotice(LibraryNoticeType.IMPORTED_UNVERIFIED, res.data.displayName),
                    )
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(isImporting = false, error = res.error)
                }
            }
        }
    }

    private fun runMutation(block: suspend () -> AppResult<*>) {
        viewModelScope.launch {
            _uiState.update { it.copy(error = null) }
            when (val res = block()) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> _uiState.update { it.copy(error = res.error) }
            }
        }
    }
}
