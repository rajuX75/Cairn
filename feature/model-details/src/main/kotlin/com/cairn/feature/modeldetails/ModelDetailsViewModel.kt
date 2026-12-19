package com.cairn.feature.modeldetails

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.compatibility.CompatibilityEvaluator
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.EnqueueDownloadRequest
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.LicenseCategory
import com.cairn.domain.model.ModelDetail
import com.cairn.domain.model.SensitiveToken
import com.cairn.domain.model.TokenStatus
import com.cairn.domain.usecase.CancelDownloadUseCase
import com.cairn.domain.usecase.EnqueueModelDownloadUseCase
import com.cairn.domain.usecase.GetModelDetailUseCase
import com.cairn.domain.usecase.InspectGgufHeaderUseCase
import com.cairn.domain.usecase.ObserveConnectivityUseCase
import com.cairn.domain.usecase.ObserveDeviceProfileUseCase
import com.cairn.domain.usecase.ObserveDownloadsUseCase
import com.cairn.domain.usecase.ObserveHuggingFaceTokenStatusUseCase
import com.cairn.domain.usecase.ObserveInstalledModelsUseCase
import com.cairn.domain.usecase.PauseDownloadUseCase
import com.cairn.domain.usecase.ResumeDownloadUseCase
import com.cairn.domain.usecase.RetryDownloadUseCase
import com.cairn.domain.usecase.SaveHuggingFaceTokenUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ModelDetailsTab {
    FILES,
    MODEL_CARD,
}

data class PendingDownloadConfirmation(
    val group: GgufFileGroup,
    val needsLicenseAck: Boolean,
    val needsLowCompatAck: Boolean,
)

data class ModelDetailsUiState(
    val repoId: String = "",
    val detail: ModelDetail? = null,
    val selectedTab: ModelDetailsTab = ModelDetailsTab.FILES,
    val isLoading: Boolean = true,
    val error: AppError? = null,
    val tokenStatus: TokenStatus = TokenStatus(isConfigured = false),
    val showTokenDialog: Boolean = false,
    val isSavingToken: Boolean = false,
    val tokenError: AppError? = null,
    val inspectingGroupIds: Set<String> = emptySet(),
    val headerInspectError: AppError? = null,
    val deviceProfile: DeviceProfile? = null,
    val downloadsByGroupId: Map<String, DownloadGroupSummary> = emptyMap(),
    val installedByGroupId: Map<String, InstalledModel> = emptyMap(),
    val downloadError: AppError? = null,
    val pendingConfirmation: PendingDownloadConfirmation? = null,
    val isOffline: Boolean = false,
)

sealed interface ModelDetailsEvent {
    data class Load(val repoId: String, val forceRefresh: Boolean = false) : ModelDetailsEvent
    data class SelectTab(val tab: ModelDetailsTab) : ModelDetailsEvent
    data object OpenTokenDialog : ModelDetailsEvent
    data object DismissTokenDialog : ModelDetailsEvent
    data class SaveToken(val rawToken: String) : ModelDetailsEvent
    data class InspectFileHeader(val groupId: String) : ModelDetailsEvent
    data class RequestDownload(val groupId: String) : ModelDetailsEvent
    data object ConfirmPendingDownload : ModelDetailsEvent
    data object DismissPendingDownload : ModelDetailsEvent
    data class PauseDownload(val groupId: String) : ModelDetailsEvent
    data class ResumeDownload(val groupId: String) : ModelDetailsEvent
    data class RetryDownload(val groupId: String) : ModelDetailsEvent
    data class CancelDownload(val groupId: String) : ModelDetailsEvent
    data object DismissDownloadError : ModelDetailsEvent
}

@HiltViewModel
@Suppress("LongParameterList")
class ModelDetailsViewModel @Inject constructor(
    private val getModelDetailUseCase: GetModelDetailUseCase,
    private val inspectGgufHeaderUseCase: InspectGgufHeaderUseCase,
    private val saveHuggingFaceTokenUseCase: SaveHuggingFaceTokenUseCase,
    observeHuggingFaceTokenStatusUseCase: ObserveHuggingFaceTokenStatusUseCase,
    observeDeviceProfileUseCase: ObserveDeviceProfileUseCase,
    observeDownloadsUseCase: ObserveDownloadsUseCase,
    observeInstalledModelsUseCase: ObserveInstalledModelsUseCase,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
    private val enqueueModelDownloadUseCase: EnqueueModelDownloadUseCase,
    private val pauseDownloadUseCase: PauseDownloadUseCase,
    private val resumeDownloadUseCase: ResumeDownloadUseCase,
    private val retryDownloadUseCase: RetryDownloadUseCase,
    private val cancelDownloadUseCase: CancelDownloadUseCase,
    private val compatibilityEvaluator: CompatibilityEvaluator,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModelDetailsUiState())
    val uiState: StateFlow<ModelDetailsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            observeHuggingFaceTokenStatusUseCase().collect { status ->
                _uiState.update { it.copy(tokenStatus = status) }
            }
        }
        viewModelScope.launch {
            observeDeviceProfileUseCase().collect { profile ->
                _uiState.update { it.copy(deviceProfile = profile) }
            }
        }
        viewModelScope.launch {
            observeDownloadsUseCase()
                .catch { /* keep existing */ }
                .collect { groups ->
                    _uiState.update { current ->
                        current.copy(downloadsByGroupId = groups.associateBy { it.groupId })
                    }
                }
        }
        viewModelScope.launch {
            observeInstalledModelsUseCase()
                .catch { /* keep existing */ }
                .collect { installed ->
                    _uiState.update { current ->
                        current.copy(installedByGroupId = installed.associateBy { it.fileGroupId })
                    }
                }
        }
        viewModelScope.launch {
            observeConnectivityUseCase()
                .catch { /* keep existing */ }
                .collect { status ->
                    _uiState.update { it.copy(isOffline = !status.isOnline) }
                }
        }
    }

    fun onEvent(event: ModelDetailsEvent) {
        when (event) {
            is ModelDetailsEvent.Load -> loadModel(event.repoId, event.forceRefresh)
            is ModelDetailsEvent.SelectTab -> _uiState.update { it.copy(selectedTab = event.tab) }
            ModelDetailsEvent.OpenTokenDialog -> _uiState.update {
                it.copy(showTokenDialog = true, tokenError = null)
            }
            ModelDetailsEvent.DismissTokenDialog -> _uiState.update {
                it.copy(showTokenDialog = false, tokenError = null)
            }
            is ModelDetailsEvent.SaveToken -> saveToken(event.rawToken)
            is ModelDetailsEvent.InspectFileHeader -> inspectHeader(event.groupId)
            is ModelDetailsEvent.RequestDownload -> requestDownload(event.groupId)
            ModelDetailsEvent.ConfirmPendingDownload -> confirmPendingDownload()
            ModelDetailsEvent.DismissPendingDownload -> _uiState.update { it.copy(pendingConfirmation = null) }
            is ModelDetailsEvent.PauseDownload -> runDownloadControl { pauseDownloadUseCase(event.groupId) }
            is ModelDetailsEvent.ResumeDownload -> runDownloadControl { resumeDownloadUseCase(event.groupId) }
            is ModelDetailsEvent.RetryDownload -> runDownloadControl { retryDownloadUseCase(event.groupId) }
            is ModelDetailsEvent.CancelDownload -> runDownloadControl { cancelDownloadUseCase(event.groupId) }
            ModelDetailsEvent.DismissDownloadError -> _uiState.update { it.copy(downloadError = null) }
        }
    }

    private fun loadModel(repoId: String, forceRefresh: Boolean) {
        val current = _uiState.value
        if (!forceRefresh && current.repoId == repoId && current.detail != null) return

        _uiState.update {
            it.copy(
                repoId = repoId,
                isLoading = true,
                error = null,
                headerInspectError = null,
                downloadError = null,
            )
        }
        viewModelScope.launch {
            when (val result = getModelDetailUseCase(repoId = repoId, forceRefresh = forceRefresh)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(detail = result.data, isLoading = false, error = null)
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(isLoading = false, error = result.error)
                }
            }
        }
    }

    private fun saveToken(rawToken: String) {
        val repoId = _uiState.value.repoId
        _uiState.update { it.copy(isSavingToken = true, tokenError = null) }
        viewModelScope.launch {
            when (val result = saveHuggingFaceTokenUseCase(SensitiveToken(rawToken))) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSavingToken = false,
                            showTokenDialog = false,
                            tokenError = null,
                            tokenStatus = result.data,
                        )
                    }
                    if (repoId.isNotBlank()) {
                        loadModel(repoId = repoId, forceRefresh = true)
                    }
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(isSavingToken = false, tokenError = result.error)
                }
            }
        }
    }

    private fun inspectHeader(groupId: String) {
        val state = _uiState.value
        val detail = state.detail ?: return
        val targetGroup = detail.fileGroups.firstOrNull { it.groupId == groupId } ?: return
        val firstFile = targetGroup.files.firstOrNull() ?: return

        _uiState.update {
            it.copy(inspectingGroupIds = it.inspectingGroupIds + groupId, headerInspectError = null)
        }
        viewModelScope.launch {
            val result = inspectGgufHeaderUseCase(
                repoId = detail.summary.repoId,
                revision = firstFile.revision,
                filePath = firstFile.path,
            )
            when (result) {
                is AppResult.Success -> {
                    val header = result.data
                    _uiState.update { current ->
                        val currentDetail = current.detail ?: return@update current
                        val updatedGroups = currentDetail.fileGroups.map { group ->
                            if (group.groupId != groupId) {
                                group
                            } else {
                                val enriched = group.copy(headerInfo = header)
                                val reassessed = current.deviceProfile?.let { profile ->
                                    compatibilityEvaluator.evaluate(
                                        device = profile,
                                        fileGroup = enriched,
                                        architecture = header.architecture ?: currentDetail.architecture,
                                        paramCount = currentDetail.summary.estimatedParamCount,
                                        modelContextLength = header.contextLength ?: currentDetail.contextLength,
                                    )
                                } ?: enriched.compatibility
                                enriched.copy(compatibility = reassessed)
                            }
                        }
                        current.copy(
                            detail = currentDetail.copy(fileGroups = updatedGroups),
                            inspectingGroupIds = current.inspectingGroupIds - groupId,
                            headerInspectError = null,
                        )
                    }
                }
                is AppResult.Failure -> _uiState.update { current ->
                    current.copy(
                        inspectingGroupIds = current.inspectingGroupIds - groupId,
                        headerInspectError = result.error,
                    )
                }
            }
        }
    }

    private fun requestDownload(groupId: String) {
        val detail = _uiState.value.detail ?: return
        val group = detail.fileGroups.firstOrNull { it.groupId == groupId } ?: return

        val needsLicenseAck = detail.licenseNotice.category != LicenseCategory.PERMISSIVE
        val compat = group.compatibility?.label
        val needsLowCompatAck = compat == CompatibilityLabel.NOT_RECOMMENDED ||
            compat == CompatibilityLabel.EXPERIMENTAL ||
            compat == CompatibilityLabel.LIMITED

        if (needsLicenseAck || needsLowCompatAck) {
            _uiState.update {
                it.copy(
                    downloadError = null,
                    pendingConfirmation = PendingDownloadConfirmation(
                        group = group,
                        needsLicenseAck = needsLicenseAck,
                        needsLowCompatAck = needsLowCompatAck,
                    ),
                )
            }
        } else {
            enqueueGroup(detail = detail, group = group, licenseAck = true, lowCompatAck = true)
        }
    }

    private fun confirmPendingDownload() {
        val pending = _uiState.value.pendingConfirmation ?: return
        val detail = _uiState.value.detail ?: return
        _uiState.update { it.copy(pendingConfirmation = null) }
        enqueueGroup(
            detail = detail,
            group = pending.group,
            licenseAck = true,
            lowCompatAck = true,
        )
    }

    private fun enqueueGroup(detail: ModelDetail, group: GgufFileGroup, licenseAck: Boolean, lowCompatAck: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(downloadError = null) }
            when (
                val res = enqueueModelDownloadUseCase(
                    EnqueueDownloadRequest(
                        detail = detail,
                        group = group,
                        licenseAcknowledged = licenseAck,
                        lowCompatAcknowledged = lowCompatAck,
                    ),
                )
            ) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> _uiState.update { it.copy(downloadError = res.error) }
            }
        }
    }

    private fun runDownloadControl(block: suspend () -> AppResult<*>) {
        viewModelScope.launch {
            _uiState.update { it.copy(downloadError = null) }
            when (val res = block()) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> _uiState.update { it.copy(downloadError = res.error) }
            }
        }
    }
}
