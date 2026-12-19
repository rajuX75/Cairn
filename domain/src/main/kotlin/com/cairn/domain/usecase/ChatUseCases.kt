package com.cairn.domain.usecase

import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ChatExportFormat
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatSettings
import com.cairn.domain.model.Conversation
import com.cairn.domain.model.ConversationListItem
import com.cairn.domain.model.ConversationThread
import com.cairn.domain.model.GenerationStats
import com.cairn.domain.model.PromptPreset
import com.cairn.domain.repository.ChatRepository
import com.cairn.domain.repository.PromptPresetRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveConversationsUseCase @Inject constructor(private val repository: ChatRepository) {
    operator fun invoke(): Flow<List<ConversationListItem>> = repository.observeConversations()
}

class SearchConversationsUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(query: String): AppResult<List<ConversationListItem>> =
        repository.searchConversations(query)
}

class ObserveConversationThreadUseCase @Inject constructor(private val repository: ChatRepository) {
    operator fun invoke(conversationId: String): Flow<ConversationThread?> =
        repository.observeConversationThread(conversationId)
}

class CreateConversationUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(
        title: String = "New chat",
        systemPrompt: String? = null,
        settings: ChatSettings = ChatSettings(),
    ): AppResult<Conversation> = repository.createConversation(title, systemPrompt, settings)
}

class RenameConversationUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(conversationId: String, title: String): AppResult<Unit> =
        repository.renameConversation(conversationId, title)
}

class UpdateConversationSettingsUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(
        conversationId: String,
        systemPrompt: String?,
        settings: ChatSettings,
    ): AppResult<Unit> = repository.updateConversationSettings(conversationId, systemPrompt, settings)
}

class DeleteConversationUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(conversationId: String): AppResult<Unit> = repository.deleteConversation(conversationId)
}

class AppendChatMessageUseCase @Inject constructor(private val repository: ChatRepository) {
    @Suppress("LongParameterList")
    suspend operator fun invoke(
        conversationId: String,
        parentId: String?,
        role: ChatRole,
        content: String,
        modelId: String? = null,
        tokenCount: Int? = null,
        stats: GenerationStats? = null,
    ): AppResult<ChatMessage> = repository.appendMessage(
        conversationId = conversationId,
        parentId = parentId,
        role = role,
        content = content,
        modelId = modelId,
        tokenCount = tokenCount,
        stats = stats,
    )
}

class UpdateAssistantMessageUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(
        messageId: String,
        content: String,
        tokenCount: Int? = null,
        stats: GenerationStats? = null,
        modelId: String? = null,
    ): AppResult<Unit> = repository.updateAssistantMessage(
        messageId = messageId,
        content = content,
        tokenCount = tokenCount,
        stats = stats,
        modelId = modelId,
    )
}

class SwitchChatBranchUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(conversationId: String, targetSiblingMessageId: String): AppResult<String?> =
        repository.switchBranch(conversationId, targetSiblingMessageId)
}

class DeleteChatMessageUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(conversationId: String, messageId: String): AppResult<Unit> =
        repository.deleteMessage(conversationId, messageId)
}

class ExportConversationUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(conversationId: String, format: ChatExportFormat): AppResult<String> =
        repository.exportConversation(conversationId, format)
}

class ObservePromptPresetsUseCase @Inject constructor(private val repository: PromptPresetRepository) {
    operator fun invoke(): Flow<List<PromptPreset>> = repository.observePresets()
}

class SavePromptPresetUseCase @Inject constructor(private val repository: PromptPresetRepository) {
    suspend operator fun invoke(name: String, text: String, id: String? = null): AppResult<PromptPreset> =
        repository.savePreset(name, text, id)
}

class DeletePromptPresetUseCase @Inject constructor(private val repository: PromptPresetRepository) {
    suspend operator fun invoke(id: String): AppResult<Unit> = repository.deletePreset(id)
}

class WipeAllConversationsUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(): AppResult<Unit> = repository.wipeAllConversations()
}
