package com.cairn.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ChatTemplatePreset
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.KvCacheType
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.usecase.EvaluateInferencePreflightUseCase
import com.cairn.domain.usecase.ObserveDeviceProfileUseCase
import com.cairn.domain.usecase.ObserveInstalledModelsUseCase
import com.cairn.domain.usecase.ResetModelInferenceConfigUseCase
import com.cairn.domain.usecase.SaveModelInferenceConfigUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModelSettingsUiState(
    val isLoading: Boolean = true,
    val model: InstalledModel? = null,
    val config: ModelInferenceConfig = ModelInferenceConfig(),
    val detectedCores: Int = 8,
    val preflight: InferencePreflightResult? = null,
    val isSaving: Boolean = false,
    val savedBannerVisible: Boolean = false,
    val error: AppError? = null,
)

sealed interface ModelSettingsEvent {
    data class SetThreads(val threads: Int) : ModelSettingsEvent
    data class SetContextLength(val contextLength: Int) : ModelSettingsEvent
    data class SetKvCacheType(val kvCacheType: KvCacheType) : ModelSettingsEvent
    data class SetUseMmap(val useMmap: Boolean) : ModelSettingsEvent
    data class SetReusePrefix(val reusePrefix: Boolean) : ModelSettingsEvent
    data class SetExperimentalGpu(val enabled: Boolean) : ModelSettingsEvent
    data class SetGpuLayers(val layers: Int) : ModelSettingsEvent
    data class SetTemplatePreset(val preset: ChatTemplatePreset) : ModelSettingsEvent
    data object ResetDefaults : ModelSettingsEvent
    data object SaveOnly : ModelSettingsEvent
    data class SaveAndLoad(val onReadyToLoad: () -> Unit) : ModelSettingsEvent
    data object DismissBanner : ModelSettingsEvent
}

@HiltViewModel
class ModelSettingsViewModel @Inject constructor(
    private val observeInstalledModelsUseCase: ObserveInstalledModelsUseCase,
    private val observeDeviceProfileUseCase: ObserveDeviceProfileUseCase,
    private val evaluatePreflightUseCase: EvaluateInferencePreflightUseCase,
    private val saveConfigUseCase: SaveModelInferenceConfigUseCase,
    private val resetConfigUseCase: ResetModelInferenceConfigUseCase,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(ModelSettingsUiState())
    val uiState: StateFlow<ModelSettingsUiState> = mutableUiState.asStateFlow()

    private var activeModelId: String? = null

    fun initialize(installedModelId: String) {
        if (activeModelId == installedModelId && mutableUiState.value.model != null) return
        activeModelId = installedModelId
        viewModelScope.launch {
            mutableUiState.update { it.copy(isLoading = true, error = null, savedBannerVisible = false) }
            val device = observeDeviceProfileUseCase().firstOrNull()
            val cores = (device?.cpuFeatures?.coreCount ?: 8).coerceIn(2, 16)
            val model = observeInstalledModelsUseCase().firstOrNull()
                ?.firstOrNull { it.id == installedModelId }
            if (model == null) {
                mutableUiState.update {
                    it.copy(
                        isLoading = false,
                        error = AppError.Unknown("Installed model not found."),
                    )
                }
                return@launch
            }
            val initialPreflight = (evaluatePreflightUseCase(installedModelId) as? AppResult.Success)?.data
            val effectiveConfig = model.inferenceConfig
                ?: initialPreflight?.recommendedConfig
                ?: ModelInferenceConfig()
            mutableUiState.update {
                it.copy(
                    isLoading = false,
                    model = model,
                    config = effectiveConfig,
                    detectedCores = cores,
                    preflight = initialPreflight,
                )
            }
            refreshPreflight(effectiveConfig)
        }
    }

    fun onEvent(event: ModelSettingsEvent) {
        when (event) {
            is ModelSettingsEvent.SetThreads -> updateConfig {
                copy(threadCount = event.threads.coerceIn(1, 16))
            }
            is ModelSettingsEvent.SetContextLength -> updateConfig {
                copy(defaultContextLength = event.contextLength.coerceIn(512, 8192))
            }
            is ModelSettingsEvent.SetKvCacheType -> updateConfig {
                copy(kvCacheType = event.kvCacheType)
            }
            is ModelSettingsEvent.SetUseMmap -> updateConfig { copy(useMmap = event.useMmap) }
            is ModelSettingsEvent.SetReusePrefix -> updateConfig {
                copy(reuseKvPrefixCache = event.reusePrefix)
            }
            is ModelSettingsEvent.SetExperimentalGpu -> updateConfig {
                copy(
                    experimentalGpuEnabled = event.enabled,
                    gpuLayers = if (event.enabled) gpuLayers.coerceAtLeast(8) else 0,
                )
            }
            is ModelSettingsEvent.SetGpuLayers -> updateConfig {
                copy(gpuLayers = event.layers.coerceIn(0, 99))
            }
            is ModelSettingsEvent.SetTemplatePreset -> updateConfig {
                copy(fallbackTemplate = event.preset)
            }
            ModelSettingsEvent.ResetDefaults -> resetDefaults()
            ModelSettingsEvent.SaveOnly -> saveConfig(onDone = null)
            is ModelSettingsEvent.SaveAndLoad -> saveConfig(onDone = event.onReadyToLoad)
            ModelSettingsEvent.DismissBanner -> mutableUiState.update { it.copy(savedBannerVisible = false) }
        }
    }

    private fun updateConfig(transform: ModelInferenceConfig.() -> ModelInferenceConfig) {
        val next = mutableUiState.value.config.transform()
        mutableUiState.update { it.copy(config = next, savedBannerVisible = false) }
        refreshPreflight(next)
    }

    private fun refreshPreflight(config: ModelInferenceConfig) {
        val id = activeModelId ?: return
        viewModelScope.launch {
            when (val res = evaluatePreflightUseCase(id, config)) {
                is AppResult.Success -> mutableUiState.update { it.copy(preflight = res.data) }
                is AppResult.Failure -> Unit
            }
        }
    }

    private fun resetDefaults() {
        val id = activeModelId ?: return
        viewModelScope.launch {
            when (val res = resetConfigUseCase(id)) {
                is AppResult.Success -> {
                    mutableUiState.update { it.copy(config = res.data, savedBannerVisible = true) }
                    refreshPreflight(res.data)
                }
                is AppResult.Failure -> mutableUiState.update { it.copy(error = res.error) }
            }
        }
    }

    private fun saveConfig(onDone: (() -> Unit)?) {
        val id = activeModelId ?: return
        val cfg = mutableUiState.value.config
        viewModelScope.launch {
            mutableUiState.update { it.copy(isSaving = true, error = null) }
            when (val res = saveConfigUseCase(id, cfg)) {
                is AppResult.Success -> {
                    mutableUiState.update { it.copy(isSaving = false, savedBannerVisible = true) }
                    onDone?.invoke()
                }
                is AppResult.Failure -> mutableUiState.update {
                    it.copy(isSaving = false, error = res.error)
                }
            }
        }
    }
}
