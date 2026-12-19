package com.cairn.feature.chat

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ChatSettings
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.PromptPreset
import com.cairn.domain.model.SamplingParams
import com.cairn.domain.usecase.DeletePromptPresetUseCase
import com.cairn.domain.usecase.ObserveConversationThreadUseCase
import com.cairn.domain.usecase.ObservePromptPresetsUseCase
import com.cairn.domain.usecase.SavePromptPresetUseCase
import com.cairn.domain.usecase.UpdateConversationSettingsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ChatSettingsUiState(
    val isLoading: Boolean = true,
    val conversationTitle: String = "",
    val systemPrompt: String = "",
    val settings: ChatSettings = ChatSettings(),
    val presets: List<PromptPreset> = emptyList(),
    val isSaving: Boolean = false,
    val savedBannerVisible: Boolean = false,
    val showSavePresetDialog: Boolean = false,
    val error: AppError? = null,
)

sealed interface ChatSettingsEvent {
    data class UpdateSystemPrompt(val prompt: String) : ChatSettingsEvent
    data class ApplyPreset(val preset: PromptPreset) : ChatSettingsEvent
    data class DeletePreset(val id: String) : ChatSettingsEvent
    data object OpenSavePresetDialog : ChatSettingsEvent
    data object DismissSavePresetDialog : ChatSettingsEvent
    data class ConfirmSavePreset(val name: String) : ChatSettingsEvent
    data class SetTemperature(val value: Float) : ChatSettingsEvent
    data class SetTopP(val value: Float) : ChatSettingsEvent
    data class SetTopK(val value: Int) : ChatSettingsEvent
    data class SetRepeatPenalty(val value: Float) : ChatSettingsEvent
    data class SetMaxTokens(val value: Int) : ChatSettingsEvent
    data class SetContextLength(val value: Int) : ChatSettingsEvent
    data object ResetDefaults : ChatSettingsEvent
    data object SaveSettings : ChatSettingsEvent
    data object DismissBanner : ChatSettingsEvent
}

@HiltViewModel
class ChatSettingsViewModel @Inject constructor(
    private val observeConversationThreadUseCase: ObserveConversationThreadUseCase,
    private val updateConversationSettingsUseCase: UpdateConversationSettingsUseCase,
    private val observePromptPresetsUseCase: ObservePromptPresetsUseCase,
    private val savePromptPresetUseCase: SavePromptPresetUseCase,
    private val deletePromptPresetUseCase: DeletePromptPresetUseCase,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(ChatSettingsUiState())
    val uiState: StateFlow<ChatSettingsUiState> = mutableUiState.asStateFlow()

    private var activeConversationId: String? = null
    private var presetsJob: Job? = null

    init {
        presetsJob = viewModelScope.launch {
            observePromptPresetsUseCase()
                .catch { /* keep existing */ }
                .collect { presets ->
                    mutableUiState.update { it.copy(presets = presets) }
                }
        }
    }

    fun initialize(conversationId: String) {
        if (activeConversationId == conversationId && !mutableUiState.value.isLoading) return
        activeConversationId = conversationId
        viewModelScope.launch {
            mutableUiState.update { it.copy(isLoading = true, error = null) }
            val thread = observeConversationThreadUseCase(conversationId).firstOrNull()
            if (thread == null) {
                mutableUiState.update {
                    it.copy(isLoading = false, error = AppError.Unknown("Conversation not found."))
                }
                return@launch
            }
            mutableUiState.update {
                it.copy(
                    isLoading = false,
                    conversationTitle = thread.conversation.title,
                    systemPrompt = thread.conversation.systemPrompt.orEmpty(),
                    settings = thread.conversation.settings,
                )
            }
        }
    }

    fun onEvent(event: ChatSettingsEvent) {
        when (event) {
            is ChatSettingsEvent.UpdateSystemPrompt -> mutableUiState.update {
                it.copy(systemPrompt = event.prompt, savedBannerVisible = false)
            }
            is ChatSettingsEvent.ApplyPreset -> mutableUiState.update {
                it.copy(systemPrompt = event.preset.text, savedBannerVisible = false)
            }
            is ChatSettingsEvent.DeletePreset -> viewModelScope.launch {
                deletePromptPresetUseCase(event.id)
            }
            ChatSettingsEvent.OpenSavePresetDialog -> mutableUiState.update { it.copy(showSavePresetDialog = true) }
            ChatSettingsEvent.DismissSavePresetDialog -> mutableUiState.update { it.copy(showSavePresetDialog = false) }
            is ChatSettingsEvent.ConfirmSavePreset -> savePreset(event.name)
            is ChatSettingsEvent.SetTemperature -> updateSampling { copy(temperature = event.value) }
            is ChatSettingsEvent.SetTopP -> updateSampling { copy(topP = event.value) }
            is ChatSettingsEvent.SetTopK -> updateSampling { copy(topK = event.value) }
            is ChatSettingsEvent.SetRepeatPenalty -> updateSampling { copy(repeatPenalty = event.value) }
            is ChatSettingsEvent.SetMaxTokens -> updateSampling { copy(maxTokens = event.value) }
            is ChatSettingsEvent.SetContextLength -> updateSampling { copy(contextLengthOverride = event.value) }
            ChatSettingsEvent.ResetDefaults -> mutableUiState.update {
                it.copy(
                    systemPrompt = "",
                    settings = it.settings.copy(sampling = SamplingParams()),
                    savedBannerVisible = false,
                )
            }
            ChatSettingsEvent.SaveSettings -> save()
            ChatSettingsEvent.DismissBanner -> mutableUiState.update { it.copy(savedBannerVisible = false) }
        }
    }

    private fun updateSampling(transform: SamplingParams.() -> SamplingParams) {
        mutableUiState.update { state ->
            state.copy(
                settings = state.settings.copy(sampling = state.settings.sampling.transform()),
                savedBannerVisible = false,
            )
        }
    }

    private fun savePreset(name: String) {
        val text = mutableUiState.value.systemPrompt.trim()
        mutableUiState.update { it.copy(showSavePresetDialog = false) }
        if (text.isEmpty()) return
        viewModelScope.launch {
            savePromptPresetUseCase(name = name, text = text)
        }
    }

    private fun save() {
        val convId = activeConversationId ?: return
        val state = mutableUiState.value
        viewModelScope.launch {
            mutableUiState.update { it.copy(isSaving = true, error = null) }
            when (
                val res = updateConversationSettingsUseCase(
                    conversationId = convId,
                    systemPrompt = state.systemPrompt,
                    settings = state.settings,
                )
            ) {
                is AppResult.Success -> mutableUiState.update {
                    it.copy(isSaving = false, savedBannerVisible = true)
                }
                is AppResult.Failure -> mutableUiState.update {
                    it.copy(isSaving = false, error = res.error)
                }
            }
        }
    }

    companion object {
        val MAX_TOKENS_OPTIONS = listOf(256, 512, 1024, 2048)
        val CONTEXT_LENGTH_OPTIONS = ModelInferenceConfig.SUPPORTED_CONTEXT_LENGTHS
    }
}
