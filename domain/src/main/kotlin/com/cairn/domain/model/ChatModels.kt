package com.cairn.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ChatSettings(val preferredModelId: String? = null, val sampling: SamplingParams = SamplingParams())

@Serializable
data class GenerationStats(val tokensGenerated: Int = 0, val tokensPerSecond: Double = 0.0, val ttftMs: Long = 0L)

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val parentId: String?,
    val role: ChatRole,
    val content: String,
    val modelId: String? = null,
    val createdAtMillis: Long,
    val tokenCount: Int? = null,
    val stats: GenerationStats? = null,
)

data class VisibleChatMessage(
    val message: ChatMessage,
    val siblingIndex: Int,
    val siblingCount: Int,
    val siblingIds: List<String>,
)

data class Conversation(
    val id: String,
    val title: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val systemPrompt: String? = null,
    val settings: ChatSettings = ChatSettings(),
    val activeLeafId: String? = null,
)

data class ConversationListItem(
    val conversation: Conversation,
    val previewText: String,
    val messageCount: Int,
    val lastModelId: String?,
    val matchedSnippet: String? = null,
)

data class ConversationThread(
    val conversation: Conversation,
    val allMessages: List<ChatMessage>,
    val visibleBranch: List<VisibleChatMessage>,
)

data class PromptPreset(val id: String, val name: String, val text: String)

enum class ChatExportFormat(val extension: String, val mimeType: String) {
    MARKDOWN(extension = "md", mimeType = "text/markdown"),
    JSON(extension = "json", mimeType = "application/json"),
}
