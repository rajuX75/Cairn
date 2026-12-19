package com.cairn.feature.chat

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.inference.ContextWindowManager
import com.cairn.domain.model.ChatExportFormat
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatSettings
import com.cairn.domain.model.ChatTurn
import com.cairn.domain.model.Conversation
import com.cairn.domain.model.GenerationStats
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InferenceStreamEvent
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.SamplingParams
import com.cairn.domain.model.VisibleChatMessage
import com.cairn.domain.usecase.AppendChatMessageUseCase
import com.cairn.domain.usecase.CreateConversationUseCase
import com.cairn.domain.usecase.DeleteChatMessageUseCase
import com.cairn.domain.usecase.EvaluateInferencePreflightUseCase
import com.cairn.domain.usecase.ExportConversationUseCase
import com.cairn.domain.usecase.GenerateInferenceTurnUseCase
import com.cairn.domain.usecase.LoadModelForInferenceUseCase
import com.cairn.domain.usecase.ObserveConversationThreadUseCase
import com.cairn.domain.usecase.ObserveInferenceStatusUseCase
import com.cairn.domain.usecase.ObserveInstalledModelsUseCase
import com.cairn.domain.usecase.RenameConversationUseCase
import com.cairn.domain.usecase.StopInferenceGenerationUseCase
import com.cairn.domain.usecase.SwitchChatBranchUseCase
import com.cairn.domain.usecase.UpdateAssistantMessageUseCase
import com.cairn.domain.usecase.UpdateConversationSettingsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ChatUiState(
    val isLoading: Boolean = true,
    val conversation: Conversation? = null,
    val visibleBranch: List<VisibleChatMessage> = emptyList(),
    val installedModels: List<InstalledModel> = emptyList(),
    val runtimeStatus: InferenceRuntimeStatus = InferenceRuntimeStatus(),
    val selectedModelId: String? = null,
    val composerText: String = "",
    val streamingMessageId: String? = null,
    val streamingText: String = "",
    val editingMessage: ChatMessage? = null,
    val isRenameDialogOpen: Boolean = false,
    val isModelSwitcherOpen: Boolean = false,
    val pendingRiskConfirmationModelId: String? = null,
    val pendingRiskPreflight: InferencePreflightResult? = null,
    val pendingRiskActionPrompt: String? = null,
    val estimatedContextTokens: Int = 0,
    val activeContextWindow: Int = 4096,
    val truncatedTurnCount: Int = 0,
    val isNearingContextLimit: Boolean = false,
    val error: AppError? = null,
    val pendingExportContent: String? = null,
    val pendingExportFilename: String? = null,
    val pendingExportMimeType: String? = null,
) {
    val activeModel: InstalledModel?
        get() = installedModels.firstOrNull { it.id == selectedModelId }
            ?: installedModels.firstOrNull { it.id == runtimeStatus.loadedModelId }
            ?: installedModels.firstOrNull { it.isDefault }
            ?: installedModels.firstOrNull()

    val isGenerating: Boolean
        get() = streamingMessageId != null ||
            runtimeStatus.state == InferenceLifecycleState.GENERATING ||
            runtimeStatus.state == InferenceLifecycleState.STOPPING
}

sealed interface ChatEvent {
    data class UpdateComposer(val text: String) : ChatEvent
    data class SendMessage(val promptOverride: String? = null) : ChatEvent
    data object StopGeneration : ChatEvent
    data object RetryLastTurn : ChatEvent
    data class RegenerateAssistant(val assistantMessageId: String) : ChatEvent
    data class StartEditMessage(val message: ChatMessage) : ChatEvent
    data class ConfirmEditMessage(val newContent: String) : ChatEvent
    data object CancelEditMessage : ChatEvent
    data class SwitchBranch(val targetSiblingId: String) : ChatEvent
    data class DeleteMessage(val messageId: String) : ChatEvent
    data class SelectModel(val installedModelId: String, val allowNotRecommended: Boolean = false) : ChatEvent
    data object DismissRiskConfirmation : ChatEvent
    data object ConfirmRiskLoadAndProceed : ChatEvent
    data object OpenModelSwitcher : ChatEvent
    data object DismissModelSwitcher : ChatEvent
    data object OpenRenameDialog : ChatEvent
    data object DismissRenameDialog : ChatEvent
    data class ConfirmRename(val title: String) : ChatEvent
    data class RequestExport(val format: ChatExportFormat) : ChatEvent
    data object ConsumeExport : ChatEvent
    data object DismissError : ChatEvent
}

@HiltViewModel
@Suppress("LongParameterList", "TooManyFunctions")
class ChatViewModel @Inject constructor(
    private val observeConversationThreadUseCase: ObserveConversationThreadUseCase,
    private val createConversationUseCase: CreateConversationUseCase,
    private val renameConversationUseCase: RenameConversationUseCase,
    private val updateConversationSettingsUseCase: UpdateConversationSettingsUseCase,
    private val appendChatMessageUseCase: AppendChatMessageUseCase,
    private val updateAssistantMessageUseCase: UpdateAssistantMessageUseCase,
    private val switchChatBranchUseCase: SwitchChatBranchUseCase,
    private val deleteChatMessageUseCase: DeleteChatMessageUseCase,
    private val exportConversationUseCase: ExportConversationUseCase,
    private val observeInstalledModelsUseCase: ObserveInstalledModelsUseCase,
    private val observeInferenceStatusUseCase: ObserveInferenceStatusUseCase,
    private val evaluateInferencePreflightUseCase: EvaluateInferencePreflightUseCase,
    private val loadModelForInferenceUseCase: LoadModelForInferenceUseCase,
    private val generateInferenceTurnUseCase: GenerateInferenceTurnUseCase,
    private val stopInferenceGenerationUseCase: StopInferenceGenerationUseCase,
    private val contextWindowManager: ContextWindowManager,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = mutableUiState.asStateFlow()

    private var activeConversationId: String? = null
    private var threadJob: Job? = null
    private var generationJob: Job? = null

    init {
        viewModelScope.launch {
            observeInstalledModelsUseCase()
                .catch { /* keep existing */ }
                .collect { models ->
                    mutableUiState.update { state ->
                        val sorted = models.sortedWith(
                            compareBy<InstalledModel>(
                                {
                                    com.cairn.domain.compatibility.CompatibilityEvaluator
                                        .looksLikeAuxiliaryFileName(it.displayName)
                                },
                                { !it.isDefault },
                                { it.totalSizeBytes },
                            ),
                        )
                        val nextSelected = state.selectedModelId?.takeIf { id -> sorted.any { it.id == id } }
                            ?: state.conversation?.settings?.preferredModelId
                            ?: state.runtimeStatus.loadedModelId
                            ?: sorted.firstOrNull {
                                it.isDefault &&
                                    !com.cairn.domain.compatibility.CompatibilityEvaluator
                                        .looksLikeAuxiliaryFileName(it.displayName)
                            }?.id
                            ?: sorted.firstOrNull()?.id
                        state.copy(installedModels = sorted, selectedModelId = nextSelected)
                    }
                    recomputeContextFit()
                }
        }
        viewModelScope.launch {
            observeInferenceStatusUseCase()
                .catch { /* keep existing */ }
                .collect { status ->
                    mutableUiState.update { state ->
                        val nextSelected = state.selectedModelId ?: status.loadedModelId
                        state.copy(runtimeStatus = status, selectedModelId = nextSelected)
                    }
                    recomputeContextFit()
                }
        }
    }

    fun initialize(conversationId: String?, initialModelId: String?) {
        val currentId = activeConversationId
        if (currentId != null && (conversationId == null || conversationId == currentId)) {
            if (initialModelId != null) {
                mutableUiState.update { it.copy(selectedModelId = initialModelId) }
            }
            return
        }
        viewModelScope.launch {
            mutableUiState.update { it.copy(isLoading = true, error = null) }
            val resolvedId = if (conversationId != null) {
                conversationId
            } else {
                val installed = observeInstalledModelsUseCase().firstOrNull().orEmpty()
                val preferred = initialModelId
                    ?: mutableUiState.value.runtimeStatus.loadedModelId
                    ?: installed.firstOrNull { it.isDefault }?.id
                    ?: installed.firstOrNull()?.id
                when (
                    val created = createConversationUseCase(
                        settings = ChatSettings(preferredModelId = preferred),
                    )
                ) {
                    is AppResult.Success -> created.data.id
                    is AppResult.Failure -> {
                        mutableUiState.update { it.copy(isLoading = false, error = created.error) }
                        return@launch
                    }
                }
            }
            if (initialModelId != null) {
                mutableUiState.update { it.copy(selectedModelId = initialModelId) }
            }
            activeConversationId = resolvedId
            observeThread(resolvedId)
        }
    }

    fun onEvent(event: ChatEvent) {
        when (event) {
            is ChatEvent.UpdateComposer -> mutableUiState.update { it.copy(composerText = event.text) }
            is ChatEvent.SendMessage -> handleSendMessage(promptOverride = event.promptOverride)
            ChatEvent.StopGeneration -> handleStopGeneration()
            ChatEvent.RetryLastTurn -> handleRetryLastTurn()
            is ChatEvent.RegenerateAssistant -> handleRegenerateAssistant(event.assistantMessageId)
            is ChatEvent.ConfirmEditMessage -> handleConfirmEdit(event.newContent)
            is ChatEvent.SwitchBranch -> handleSwitchBranch(event.targetSiblingId)
            is ChatEvent.DeleteMessage -> handleDeleteMessage(event.messageId)
            is ChatEvent.SelectModel -> handleSelectModel(event.installedModelId, event.allowNotRecommended)
            ChatEvent.ConfirmRiskLoadAndProceed -> handleConfirmRiskAndProceed()
            is ChatEvent.ConfirmRename -> handleRename(event.title)
            is ChatEvent.RequestExport -> handleExport(event.format)
            else -> handleUiDialogEvent(event)
        }
    }

    private fun handleUiDialogEvent(event: ChatEvent) {
        when (event) {
            is ChatEvent.StartEditMessage -> mutableUiState.update { it.copy(editingMessage = event.message) }
            ChatEvent.CancelEditMessage -> mutableUiState.update { it.copy(editingMessage = null) }
            ChatEvent.DismissRiskConfirmation -> mutableUiState.update {
                it.copy(
                    pendingRiskConfirmationModelId = null,
                    pendingRiskPreflight = null,
                    pendingRiskActionPrompt = null,
                )
            }
            ChatEvent.OpenModelSwitcher -> mutableUiState.update { it.copy(isModelSwitcherOpen = true) }
            ChatEvent.DismissModelSwitcher -> mutableUiState.update { it.copy(isModelSwitcherOpen = false) }
            ChatEvent.OpenRenameDialog -> mutableUiState.update { it.copy(isRenameDialogOpen = true) }
            ChatEvent.DismissRenameDialog -> mutableUiState.update { it.copy(isRenameDialogOpen = false) }
            ChatEvent.ConsumeExport -> mutableUiState.update {
                it.copy(
                    pendingExportContent = null,
                    pendingExportFilename = null,
                    pendingExportMimeType = null,
                )
            }
            ChatEvent.DismissError -> mutableUiState.update { it.copy(error = null) }
            else -> Unit
        }
    }

    private fun observeThread(conversationId: String) {
        threadJob?.cancel()
        threadJob = viewModelScope.launch {
            observeConversationThreadUseCase(conversationId)
                .catch { err ->
                    mutableUiState.update {
                        it.copy(isLoading = false, error = AppError.Unknown(err.message ?: "Failed to load chat"))
                    }
                }
                .collect { thread ->
                    if (thread == null) {
                        mutableUiState.update {
                            it.copy(
                                isLoading = false,
                                error = AppError.Unknown("Conversation was deleted or is unavailable."),
                            )
                        }
                        return@collect
                    }
                    mutableUiState.update { state ->
                        val nextModelId = state.selectedModelId
                            ?: thread.conversation.settings.preferredModelId
                            ?: state.activeModel?.id
                        state.copy(
                            isLoading = false,
                            conversation = thread.conversation,
                            visibleBranch = thread.visibleBranch,
                            selectedModelId = nextModelId,
                        )
                    }
                    recomputeContextFit()
                }
        }
    }

    private fun handleSendMessage(promptOverride: String?, allowRiskLoad: Boolean = false) {
        val convId = activeConversationId ?: return
        val state = mutableUiState.value
        if (state.isGenerating) return

        val prompt = (promptOverride ?: state.composerText).trim()
        if (prompt.isEmpty()) return

        val targetModel = state.activeModel
        if (targetModel == null) {
            mutableUiState.update {
                it.copy(error = AppError.Unknown("Install or import a GGUF model before chatting."))
            }
            return
        }

        generationJob = viewModelScope.launch {
            if (!ensureModelLoaded(targetModel, allowRiskLoad, pendingPrompt = prompt)) {
                return@launch
            }
            if (promptOverride == null) {
                mutableUiState.update { it.copy(composerText = "", error = null) }
            } else {
                mutableUiState.update { it.copy(error = null) }
            }

            val parentId = mutableUiState.value.visibleBranch.lastOrNull()?.message?.id
            val userMsg = when (
                val res = appendChatMessageUseCase(
                    conversationId = convId,
                    parentId = parentId,
                    role = ChatRole.USER,
                    content = prompt,
                    tokenCount = contextWindowManager.estimateTokens(prompt),
                )
            ) {
                is AppResult.Success -> res.data
                is AppResult.Failure -> {
                    mutableUiState.update { it.copy(error = res.error) }
                    return@launch
                }
            }

            streamAssistantReply(
                conversationId = convId,
                parentUserMessage = userMsg,
                targetModel = targetModel,
            )
        }
    }

    private fun handleConfirmEdit(newContent: String) {
        val convId = activeConversationId ?: return
        val target = mutableUiState.value.editingMessage ?: return
        val trimmed = newContent.trim()
        mutableUiState.update { it.copy(editingMessage = null) }
        if (trimmed.isEmpty() || mutableUiState.value.isGenerating) return

        val model = mutableUiState.value.activeModel
        if (model == null) {
            mutableUiState.update {
                it.copy(error = AppError.Unknown("Install or import a GGUF model to regenerate this branch."))
            }
            return
        }

        generationJob = viewModelScope.launch {
            if (!ensureModelLoaded(model, allowRiskLoad = false, pendingPrompt = trimmed)) {
                return@launch
            }
            val editedMsg = when (
                val res = appendChatMessageUseCase(
                    conversationId = convId,
                    parentId = target.parentId,
                    role = ChatRole.USER,
                    content = trimmed,
                    tokenCount = contextWindowManager.estimateTokens(trimmed),
                )
            ) {
                is AppResult.Success -> res.data
                is AppResult.Failure -> {
                    mutableUiState.update { it.copy(error = res.error) }
                    return@launch
                }
            }

            streamAssistantReply(
                conversationId = convId,
                parentUserMessage = editedMsg,
                targetModel = model,
            )
        }
    }

    private fun handleRegenerateAssistant(assistantMessageId: String) {
        val convId = activeConversationId
        val state = mutableUiState.value
        val assistantMsg = state.visibleBranch.firstOrNull { it.message.id == assistantMessageId }?.message
        val parentUser = assistantMsg?.parentId?.let { parentId ->
            state.visibleBranch.firstOrNull { it.message.id == parentId }?.message
        }
        if (convId == null || state.isGenerating || parentUser == null) return

        val model = state.activeModel ?: run {
            mutableUiState.update {
                it.copy(error = AppError.Unknown("Install or import a GGUF model to regenerate."))
            }
            return
        }

        generationJob = viewModelScope.launch {
            if (ensureModelLoaded(model, allowRiskLoad = false, pendingPrompt = null)) {
                mutableUiState.update { it.copy(error = null) }
                streamAssistantReply(
                    conversationId = convId,
                    parentUserMessage = parentUser,
                    targetModel = model,
                )
            }
        }
    }

    private fun handleRetryLastTurn() {
        val state = mutableUiState.value
        if (state.isGenerating) return

        val lastAssistant = state.visibleBranch.lastOrNull { it.message.role == ChatRole.ASSISTANT }?.message
        if (lastAssistant != null && lastAssistant.content.isBlank()) {
            handleRegenerateAssistant(lastAssistant.id)
            return
        }
        val lastUser = state.visibleBranch.lastOrNull { it.message.role == ChatRole.USER }?.message ?: return
        val convId = activeConversationId ?: return
        val model = state.activeModel ?: return
        generationJob = viewModelScope.launch {
            if (ensureModelLoaded(model, allowRiskLoad = false, pendingPrompt = null)) {
                mutableUiState.update { it.copy(error = null) }
                streamAssistantReply(convId, lastUser, model)
            }
        }
    }

    private suspend fun ensureModelLoaded(
        model: InstalledModel,
        allowRiskLoad: Boolean,
        pendingPrompt: String?,
    ): Boolean {
        val runtime = mutableUiState.value.runtimeStatus
        if (runtime.loadedModelId == model.id && runtime.state == InferenceLifecycleState.READY) {
            return true
        }
        val preflight = when (val pf = evaluateInferencePreflightUseCase(model.id)) {
            is AppResult.Success -> pf.data
            is AppResult.Failure -> {
                mutableUiState.update { it.copy(error = pf.error) }
                return false
            }
        }
        if (preflight.isBlocked) {
            val detail = preflight.warnings.firstOrNull() ?: "Model cannot run on this device."
            mutableUiState.update { it.copy(error = AppError.UnsupportedArchitecture("ram_or_abi", detail)) }
            return false
        }
        if (preflight.requiresRiskConfirmation && !allowRiskLoad) {
            mutableUiState.update {
                it.copy(
                    pendingRiskConfirmationModelId = model.id,
                    pendingRiskPreflight = preflight,
                    pendingRiskActionPrompt = pendingPrompt,
                )
            }
            return false
        }
        return when (val loadRes = loadModelForInferenceUseCase(model.id, allowNotRecommended = allowRiskLoad)) {
            is AppResult.Success -> true
            is AppResult.Failure -> {
                mutableUiState.update { it.copy(error = loadRes.error) }
                false
            }
        }
    }

    private suspend fun streamAssistantReply(
        conversationId: String,
        parentUserMessage: ChatMessage,
        targetModel: InstalledModel,
    ) {
        val assistantPlaceholder = when (
            val res = appendChatMessageUseCase(
                conversationId = conversationId,
                parentId = parentUserMessage.id,
                role = ChatRole.ASSISTANT,
                content = "",
                modelId = targetModel.displayName,
            )
        ) {
            is AppResult.Success -> res.data
            is AppResult.Failure -> {
                mutableUiState.update { it.copy(error = res.error) }
                return
            }
        }

        mutableUiState.update {
            it.copy(
                streamingMessageId = assistantPlaceholder.id,
                streamingText = "",
                error = null,
            )
        }

        val currentThread = observeConversationThreadUseCase(conversationId).firstOrNull()
        val conv = currentThread?.conversation ?: mutableUiState.value.conversation
        val pathToUser = buildPathTurns(
            branch = currentThread?.visibleBranch.orEmpty(),
            stopAtMessageId = parentUserMessage.id,
        )
        val sampling: SamplingParams = conv?.settings?.sampling ?: SamplingParams()

        val accumulator = StringBuilder()
        var finalEvent: InferenceStreamEvent? = null

        generateInferenceTurnUseCase(
            turns = pathToUser,
            systemPrompt = conv?.systemPrompt,
            sampling = sampling,
        )
            .catch { err ->
                finalEvent = InferenceStreamEvent.Failed(AppError.EngineCrash(technicalDetail = err.message))
            }
            .collect { event ->
                when (event) {
                    is InferenceStreamEvent.Started -> recomputeContextFit()
                    is InferenceStreamEvent.Token -> {
                        accumulator.append(event.text)
                        mutableUiState.update { it.copy(streamingText = accumulator.toString()) }
                    }
                    is InferenceStreamEvent.Completed -> finalEvent = event
                    is InferenceStreamEvent.Cancelled -> finalEvent = event
                    is InferenceStreamEvent.Failed -> finalEvent = event
                }
            }

        when (val terminal = finalEvent) {
            is InferenceStreamEvent.Completed -> {
                val finalText = terminal.fullText.ifEmpty { accumulator.toString() }
                updateAssistantMessageUseCase(
                    messageId = assistantPlaceholder.id,
                    content = finalText,
                    tokenCount = terminal.tokensGenerated,
                    stats = GenerationStats(
                        tokensGenerated = terminal.tokensGenerated,
                        tokensPerSecond = terminal.tokensPerSecond,
                        ttftMs = terminal.ttftMs,
                    ),
                    modelId = targetModel.displayName,
                )
            }
            is InferenceStreamEvent.Cancelled -> {
                val partial = terminal.partialText.ifEmpty { accumulator.toString() }
                if (partial.isBlank()) {
                    deleteChatMessageUseCase(conversationId, assistantPlaceholder.id)
                } else {
                    updateAssistantMessageUseCase(
                        messageId = assistantPlaceholder.id,
                        content = partial,
                        tokenCount = terminal.tokensGenerated,
                        stats = null,
                        modelId = targetModel.displayName,
                    )
                }
            }
            is InferenceStreamEvent.Failed -> {
                val partial = accumulator.toString()
                if (partial.isBlank()) {
                    deleteChatMessageUseCase(conversationId, assistantPlaceholder.id)
                } else {
                    updateAssistantMessageUseCase(
                        messageId = assistantPlaceholder.id,
                        content = partial,
                        tokenCount = contextWindowManager.estimateTokens(partial),
                        stats = null,
                        modelId = targetModel.displayName,
                    )
                }
                mutableUiState.update { it.copy(error = terminal.error) }
            }
            else -> {
                val collected = accumulator.toString()
                if (collected.isNotBlank()) {
                    updateAssistantMessageUseCase(
                        messageId = assistantPlaceholder.id,
                        content = collected,
                        tokenCount = contextWindowManager.estimateTokens(collected),
                        stats = null,
                        modelId = targetModel.displayName,
                    )
                }
            }
        }

        mutableUiState.update {
            it.copy(streamingMessageId = null, streamingText = "")
        }
        recomputeContextFit()
    }

    private fun buildPathTurns(branch: List<VisibleChatMessage>, stopAtMessageId: String): List<ChatTurn> {
        val result = mutableListOf<ChatTurn>()
        for (visible in branch) {
            val msg = visible.message
            if (msg.role != ChatRole.SYSTEM && msg.content.isNotBlank()) {
                result += ChatTurn(id = msg.id, role = msg.role, content = msg.content)
            }
            if (msg.id == stopAtMessageId) break
        }
        return result
    }

    private fun handleStopGeneration() {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            stopInferenceGenerationUseCase()
        }
    }

    private fun handleSwitchBranch(targetSiblingId: String) {
        val convId = activeConversationId ?: return
        if (mutableUiState.value.isGenerating) return
        viewModelScope.launch {
            switchChatBranchUseCase(convId, targetSiblingId)
        }
    }

    private fun handleDeleteMessage(messageId: String) {
        val convId = activeConversationId ?: return
        if (mutableUiState.value.isGenerating) return
        viewModelScope.launch {
            deleteChatMessageUseCase(convId, messageId)
        }
    }

    private fun handleSelectModel(installedModelId: String, allowNotRecommended: Boolean) {
        val conv = mutableUiState.value.conversation
        mutableUiState.update {
            it.copy(
                selectedModelId = installedModelId,
                isModelSwitcherOpen = false,
                error = null,
            )
        }
        viewModelScope.launch {
            if (conv != null) {
                updateConversationSettingsUseCase(
                    conversationId = conv.id,
                    systemPrompt = conv.systemPrompt,
                    settings = conv.settings.copy(preferredModelId = installedModelId),
                )
            }
            val model = mutableUiState.value.installedModels.firstOrNull { it.id == installedModelId } ?: return@launch
            ensureModelLoaded(model, allowRiskLoad = allowNotRecommended, pendingPrompt = null)
        }
    }

    private fun handleConfirmRiskAndProceed() {
        val state = mutableUiState.value
        val modelId = state.pendingRiskConfirmationModelId ?: return
        val prompt = state.pendingRiskActionPrompt
        mutableUiState.update {
            it.copy(
                pendingRiskConfirmationModelId = null,
                pendingRiskPreflight = null,
                pendingRiskActionPrompt = null,
            )
        }
        if (prompt != null) {
            handleSendMessage(promptOverride = prompt, allowRiskLoad = true)
        } else {
            handleSelectModel(modelId, allowNotRecommended = true)
        }
    }

    private fun handleRename(title: String) {
        val convId = activeConversationId ?: return
        mutableUiState.update { it.copy(isRenameDialogOpen = false) }
        viewModelScope.launch {
            renameConversationUseCase(convId, title)
        }
    }

    private fun handleExport(format: ChatExportFormat) {
        val state = mutableUiState.value
        val conv = state.conversation ?: return
        val slug = conv.title
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .ifEmpty { "cairn-chat" }
        viewModelScope.launch {
            when (val res = exportConversationUseCase(conv.id, format)) {
                is AppResult.Success -> mutableUiState.update {
                    it.copy(
                        pendingExportContent = res.data,
                        pendingExportFilename = "$slug.${format.extension}",
                        pendingExportMimeType = format.mimeType,
                    )
                }
                is AppResult.Failure -> mutableUiState.update { it.copy(error = res.error) }
            }
        }
    }

    private fun recomputeContextFit() {
        val state = mutableUiState.value
        val conv = state.conversation
        val ctxLength = conv?.settings?.sampling?.contextLengthOverride
            ?: state.runtimeStatus.activeContextLength.takeIf { it > 0 }
            ?: state.activeModel?.inferenceConfig?.defaultContextLength
            ?: 4096

        val turns = state.visibleBranch
            .map { it.message }
            .filter { it.role != ChatRole.SYSTEM && it.content.isNotBlank() }
            .map { ChatTurn(id = it.id, role = it.role, content = it.content) }

        val fit = contextWindowManager.fitTurns(
            turns = turns,
            systemPrompt = conv?.systemPrompt,
            contextLength = ctxLength,
        )
        mutableUiState.update {
            it.copy(
                estimatedContextTokens = fit.estimatedPromptTokens,
                activeContextWindow = ctxLength,
                truncatedTurnCount = fit.truncatedCount,
                isNearingContextLimit = fit.nearingLimit,
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        threadJob?.cancel()
        generationJob?.cancel()
    }
}
