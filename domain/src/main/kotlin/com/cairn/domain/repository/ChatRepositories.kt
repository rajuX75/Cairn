package com.cairn.domain.repository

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
import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
interface ChatRepository {
    fun observeConversations(): Flow<List<ConversationListItem>>
    suspend fun searchConversations(query: String): AppResult<List<ConversationListItem>>
    fun observeConversationThread(conversationId: String): Flow<ConversationThread?>
    suspend fun createConversation(
        title: String,
        systemPrompt: String? = null,
        settings: ChatSettings = ChatSettings(),
    ): AppResult<Conversation>

    suspend fun renameConversation(conversationId: String, title: String): AppResult<Unit>
    suspend fun updateConversationSettings(
        conversationId: String,
        systemPrompt: String?,
        settings: ChatSettings,
    ): AppResult<Unit>

    suspend fun deleteConversation(conversationId: String): AppResult<Unit>

    @Suppress("LongParameterList")
    suspend fun appendMessage(
        conversationId: String,
        parentId: String?,
        role: ChatRole,
        content: String,
        modelId: String? = null,
        tokenCount: Int? = null,
        stats: GenerationStats? = null,
    ): AppResult<ChatMessage>

    suspend fun updateAssistantMessage(
        messageId: String,
        content: String,
        tokenCount: Int? = null,
        stats: GenerationStats? = null,
        modelId: String? = null,
    ): AppResult<Unit>

    suspend fun switchBranch(conversationId: String, targetSiblingMessageId: String): AppResult<String?>
    suspend fun deleteMessage(conversationId: String, messageId: String): AppResult<Unit>
    suspend fun exportConversation(conversationId: String, format: ChatExportFormat): AppResult<String>
    suspend fun wipeAllConversations(): AppResult<Unit>
}

interface PromptPresetRepository {
    fun observePresets(): Flow<List<PromptPreset>>
    suspend fun savePreset(name: String, text: String, id: String? = null): AppResult<PromptPreset>
    suspend fun deletePreset(id: String): AppResult<Unit>
}
