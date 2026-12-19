package com.example

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.model.UserSettings
import com.cairn.domain.usecase.ObserveSettingsUseCase
import com.cairn.feature.home.InferenceSpikeOverview
import com.cairn.inference.api.InferenceEngineRegistry
import com.cairn.inference.api.ModelFormat
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class MainAppUiState(
    val settings: UserSettings = UserSettings(),
    val isSettingsLoaded: Boolean = false,
    val spikeOverview: InferenceSpikeOverview,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    observeSettingsUseCase: ObserveSettingsUseCase,
    engineRegistry: InferenceEngineRegistry,
) : ViewModel() {

    private val initialOverview: InferenceSpikeOverview = run {
        val engine = engineRegistry.engineFor(ModelFormat.GGUF)
        val stats = engine?.stats()
        InferenceSpikeOverview(
            engineId = engine?.engineId ?: "none",
            nativeLibraryLoaded = stats?.nativeLibraryLoaded ?: false,
            llamaCppCompiledIn = stats?.llamaCppCompiledIn ?: false,
            backendInfo = stats?.backendInfo ?: "No GGUF engine registered",
        )
    }

    val uiState: StateFlow<MainAppUiState> = observeSettingsUseCase()
        .map { settings ->
            MainAppUiState(
                settings = settings,
                isSettingsLoaded = true,
                spikeOverview = initialOverview,
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = MainAppUiState(spikeOverview = initialOverview),
        )
}
