package com.cairn.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.SensitiveToken
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.TokenStatus
import com.cairn.domain.model.UserSettings
import com.cairn.domain.usecase.ClearCachedCatalogUseCase
import com.cairn.domain.usecase.ClearHuggingFaceTokenUseCase
import com.cairn.domain.usecase.ObserveConnectivityUseCase
import com.cairn.domain.usecase.ObserveHuggingFaceTokenStatusUseCase
import com.cairn.domain.usecase.ObserveSettingsUseCase
import com.cairn.domain.usecase.SaveHuggingFaceTokenUseCase
import com.cairn.domain.usecase.UpdateBatterySaverThrottleUseCase
import com.cairn.domain.usecase.UpdateIdleUnloadMinutesUseCase
import com.cairn.domain.usecase.UpdateThemeModeUseCase
import com.cairn.domain.usecase.UpdateWifiOnlyUseCase
import com.cairn.domain.usecase.WipeAllConversationsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SettingsWipeAction {
    CACHE,
    CONVERSATIONS,
}

enum class SettingsMaintenanceNotice {
    CACHE_CLEARED,
    CONVERSATIONS_WIPED,
}

data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val tokenStatus: TokenStatus = TokenStatus(isConfigured = false),
    val isOffline: Boolean = false,
    val showTokenDialog: Boolean = false,
    val isSavingToken: Boolean = false,
    val tokenError: AppError? = null,
    val pendingWipeAction: SettingsWipeAction? = null,
    val isWiping: Boolean = false,
    val maintenanceNotice: SettingsMaintenanceNotice? = null,
    val maintenanceError: AppError? = null,
)

private data class TokenDialogState(
    val showDialog: Boolean = false,
    val isSaving: Boolean = false,
    val error: AppError? = null,
)

private data class MaintenanceState(
    val pendingWipeAction: SettingsWipeAction? = null,
    val isWiping: Boolean = false,
    val notice: SettingsMaintenanceNotice? = null,
    val error: AppError? = null,
)

sealed interface SettingsEvent {
    data class SelectTheme(val themeMode: ThemeMode) : SettingsEvent
    data class SetWifiOnly(val enabled: Boolean) : SettingsEvent
    data class SetBatterySaverThrottle(val enabled: Boolean) : SettingsEvent
    data class SelectIdleUnloadMinutes(val minutes: Int) : SettingsEvent
    data object OpenTokenDialog : SettingsEvent
    data object DismissTokenDialog : SettingsEvent
    data class SaveToken(val rawToken: String) : SettingsEvent
    data object ClearToken : SettingsEvent
    data object RequestClearCache : SettingsEvent
    data object RequestWipeConversations : SettingsEvent
    data object DismissWipeDialog : SettingsEvent
    data object ConfirmWipe : SettingsEvent
    data object DismissMaintenanceNotice : SettingsEvent
}

@HiltViewModel
@Suppress("LongParameterList")
class SettingsViewModel @Inject constructor(
    observeSettingsUseCase: ObserveSettingsUseCase,
    observeHuggingFaceTokenStatusUseCase: ObserveHuggingFaceTokenStatusUseCase,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
    private val updateThemeModeUseCase: UpdateThemeModeUseCase,
    private val updateWifiOnlyUseCase: UpdateWifiOnlyUseCase,
    private val updateBatterySaverThrottleUseCase: UpdateBatterySaverThrottleUseCase,
    private val updateIdleUnloadMinutesUseCase: UpdateIdleUnloadMinutesUseCase,
    private val saveHuggingFaceTokenUseCase: SaveHuggingFaceTokenUseCase,
    private val clearHuggingFaceTokenUseCase: ClearHuggingFaceTokenUseCase,
    private val clearCachedCatalogUseCase: ClearCachedCatalogUseCase,
    private val wipeAllConversationsUseCase: WipeAllConversationsUseCase,
) : ViewModel() {

    private val dialogState = MutableStateFlow(TokenDialogState())
    private val maintenanceState = MutableStateFlow(MaintenanceState())

    val uiState: StateFlow<SettingsUiState> = combine(
        observeSettingsUseCase(),
        observeHuggingFaceTokenStatusUseCase(),
        observeConnectivityUseCase(),
        dialogState,
        maintenanceState,
    ) { settings, tokenStatus, networkStatus, dialog, maintenance ->
        SettingsUiState(
            settings = settings,
            tokenStatus = tokenStatus,
            isOffline = !networkStatus.isOnline,
            showTokenDialog = dialog.showDialog,
            isSavingToken = dialog.isSaving,
            tokenError = dialog.error,
            pendingWipeAction = maintenance.pendingWipeAction,
            isWiping = maintenance.isWiping,
            maintenanceNotice = maintenance.notice,
            maintenanceError = maintenance.error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(),
    )

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.SelectTheme -> viewModelScope.launch { updateThemeModeUseCase(event.themeMode) }
            is SettingsEvent.SetWifiOnly -> viewModelScope.launch { updateWifiOnlyUseCase(event.enabled) }
            is SettingsEvent.SetBatterySaverThrottle ->
                viewModelScope.launch { updateBatterySaverThrottleUseCase(event.enabled) }
            is SettingsEvent.SelectIdleUnloadMinutes ->
                viewModelScope.launch { updateIdleUnloadMinutesUseCase(event.minutes) }
            SettingsEvent.OpenTokenDialog -> dialogState.update {
                it.copy(showDialog = true, error = null)
            }
            SettingsEvent.DismissTokenDialog -> dialogState.update {
                it.copy(showDialog = false, error = null)
            }
            is SettingsEvent.SaveToken -> saveToken(event.rawToken)
            SettingsEvent.ClearToken -> viewModelScope.launch { clearHuggingFaceTokenUseCase() }
            SettingsEvent.RequestClearCache -> maintenanceState.update {
                it.copy(pendingWipeAction = SettingsWipeAction.CACHE, error = null)
            }
            SettingsEvent.RequestWipeConversations -> maintenanceState.update {
                it.copy(pendingWipeAction = SettingsWipeAction.CONVERSATIONS, error = null)
            }
            SettingsEvent.DismissWipeDialog -> maintenanceState.update {
                if (it.isWiping) it else it.copy(pendingWipeAction = null)
            }
            SettingsEvent.ConfirmWipe -> confirmWipe()
            SettingsEvent.DismissMaintenanceNotice -> maintenanceState.update {
                it.copy(notice = null, error = null)
            }
        }
    }

    private fun saveToken(rawToken: String) {
        dialogState.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            when (val result = saveHuggingFaceTokenUseCase(SensitiveToken(rawToken))) {
                is AppResult.Success -> dialogState.update {
                    TokenDialogState(showDialog = false, isSaving = false, error = null)
                }
                is AppResult.Failure -> dialogState.update {
                    it.copy(isSaving = false, error = result.error)
                }
            }
        }
    }

    private fun confirmWipe() {
        val action = maintenanceState.value.pendingWipeAction ?: return
        maintenanceState.update { it.copy(isWiping = true, error = null) }
        viewModelScope.launch {
            val result = when (action) {
                SettingsWipeAction.CACHE -> clearCachedCatalogUseCase()
                SettingsWipeAction.CONVERSATIONS -> wipeAllConversationsUseCase()
            }
            when (result) {
                is AppResult.Success -> maintenanceState.update {
                    MaintenanceState(
                        pendingWipeAction = null,
                        isWiping = false,
                        notice = when (action) {
                            SettingsWipeAction.CACHE -> SettingsMaintenanceNotice.CACHE_CLEARED
                            SettingsWipeAction.CONVERSATIONS -> SettingsMaintenanceNotice.CONVERSATIONS_WIPED
                        },
                    )
                }
                is AppResult.Failure -> maintenanceState.update {
                    it.copy(pendingWipeAction = null, isWiping = false, error = result.error)
                }
            }
        }
    }
}
