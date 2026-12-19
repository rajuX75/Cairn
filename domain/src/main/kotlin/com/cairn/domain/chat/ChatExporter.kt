package com.cairn.domain.chat

import com.cairn.domain.model.ChatExportFormat
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatSettings
import com.cairn.domain.model.Conversation
import com.cairn.domain.model.GenerationStats
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Formats a Cairn conversation's active branch into offline Markdown or structured JSON.
 */
class ChatExporter @Inject constructor(private val json: Json) {

    fun export(conversation: Conversation, messages: List<ChatMessage>, format: ChatExportFormat): String =
        when (format) {
            ChatExportFormat.MARKDOWN -> formatMarkdown(conversation, messages)
            ChatExportFormat.JSON -> formatJson(conversation, messages)
        }

    private fun formatMarkdown(conversation: Conversation, messages: List<ChatMessage>): String = buildString {
        appendLine("# ${conversation.title}")
        appendLine()
        appendLine("- Created: ${formatIsoUtc(conversation.createdAtMillis)}")
        appendLine("- Updated: ${formatIsoUtc(conversation.updatedAtMillis)}")
        if (!conversation.systemPrompt.isNullOrBlank()) {
            appendLine()
            appendLine("## System Prompt")
            appendLine()
            appendLine(conversation.systemPrompt.trim())
        }
        appendLine()
        appendLine("## Messages")
        appendLine()
        messages.forEach { message ->
            val roleTitle = when (message.role) {
                ChatRole.SYSTEM -> "System"
                ChatRole.USER -> "User"
                ChatRole.ASSISTANT -> "Assistant"
            }
            val modelSuffix = message.modelId?.takeIf { it.isNotBlank() }?.let { " (`$it`)" }.orEmpty()
            appendLine("### $roleTitle$modelSuffix")
            appendLine()
            appendLine(message.content)
            message.stats?.takeIf { it.tokensGenerated > 0 }?.let { stats ->
                appendLine()
                appendLine(
                    "_${stats.tokensGenerated} tokens • " +
                        "${"%.1f".format(stats.tokensPerSecond)} tok/s • " +
                        "${stats.ttftMs} ms TTFT_",
                )
            }
            appendLine()
        }
    }.trimEnd() + "\n"

    private fun formatJson(conversation: Conversation, messages: List<ChatMessage>): String {
        val payload = ExportedConversationJson(
            schemaVersion = 1,
            id = conversation.id,
            title = conversation.title,
            createdAtUtc = formatIsoUtc(conversation.createdAtMillis),
            updatedAtUtc = formatIsoUtc(conversation.updatedAtMillis),
            systemPrompt = conversation.systemPrompt,
            settings = conversation.settings,
            messages = messages.map { message ->
                ExportedMessageJson(
                    id = message.id,
                    parentId = message.parentId,
                    role = message.role.name.lowercase(),
                    content = message.content,
                    modelId = message.modelId,
                    createdAtUtc = formatIsoUtc(message.createdAtMillis),
                    tokenCount = message.tokenCount,
                    stats = message.stats,
                )
            },
        )
        return json.encodeToString(payload)
    }

    private fun formatIsoUtc(epochMillis: Long): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(epochMillis).atOffset(ZoneOffset.UTC))

    @Serializable
    private data class ExportedConversationJson(
        val schemaVersion: Int,
        val id: String,
        val title: String,
        val createdAtUtc: String,
        val updatedAtUtc: String,
        val systemPrompt: String?,
        val settings: ChatSettings,
        val messages: List<ExportedMessageJson>,
    )

    @Serializable
    private data class ExportedMessageJson(
        val id: String,
        val parentId: String?,
        val role: String,
        val content: String,
        val modelId: String?,
        val createdAtUtc: String,
        val tokenCount: Int?,
        val stats: GenerationStats?,
    )
}
