package com.cairn.data.chat

import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.CairnFtsQueryFormatter
import com.cairn.core.database.dao.ConversationDao
import com.cairn.core.database.dao.MessageDao
import com.cairn.core.database.entity.ConversationEntity
import com.cairn.core.database.entity.MessageEntity
import com.cairn.domain.chat.ChatExporter
import com.cairn.domain.chat.ChatTreeResolver
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ChatExportFormat
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatSettings
import com.cairn.domain.model.Conversation
import com.cairn.domain.model.ConversationListItem
import com.cairn.domain.model.ConversationThread
import com.cairn.domain.model.GenerationStats
import com.cairn.domain.repository.ChatRepository
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
@Suppress("TooManyFunctions")
class ChatRepositoryImpl @Inject constructor(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val treeResolver: ChatTreeResolver,
    private val exporter: ChatExporter,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ChatRepository {

    override fun observeConversations(): Flow<List<ConversationListItem>> = conversationDao.observeAll()
        .map { entities ->
            entities.map { entity ->
                val messages = messageDao.getForConversation(entity.id).map { it.toDomain() }
                buildListItem(entity.toDomain(), messages, matchedSnippet = null)
            }
        }
        .flowOn(ioDispatcher)

    override suspend fun searchConversations(query: String): AppResult<List<ConversationListItem>> =
        withContext(ioDispatcher) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                val all = conversationDao.getAll().map { entity ->
                    val messages = messageDao.getForConversation(entity.id).map { it.toDomain() }
                    buildListItem(entity.toDomain(), messages, matchedSnippet = null)
                }
                return@withContext AppResult.Success(all)
            }
            val ftsQuery = CairnFtsQueryFormatter.formatPrefixQuery(trimmed)
            if (ftsQuery.isEmpty()) {
                return@withContext AppResult.Success(emptyList())
            }
            val titleHits = conversationDao.searchByTitleFts(ftsQuery)
            val contentHits = messageDao.searchContentFts(ftsQuery)

            val snippetsByConv = mutableMapOf<String, String>()
            contentHits.forEach { msg ->
                if (msg.conversationId !in snippetsByConv) {
                    snippetsByConv[msg.conversationId] = msg.content.trim().take(MAX_PREVIEW_CHARS)
                }
            }

            val mergedIds = linkedSetOf<String>()
            titleHits.forEach { mergedIds += it.id }
            contentHits.forEach { mergedIds += it.conversationId }

            val items = mergedIds.mapNotNull { convId ->
                val conv = conversationDao.getById(convId)?.toDomain() ?: return@mapNotNull null
                val messages = messageDao.getForConversation(convId).map { it.toDomain() }
                buildListItem(conv, messages, matchedSnippet = snippetsByConv[convId])
            }.sortedByDescending { it.conversation.updatedAtMillis }

            AppResult.Success(items)
        }

    override fun observeConversationThread(conversationId: String): Flow<ConversationThread?> = combine(
        conversationDao.observeById(conversationId),
        messageDao.observeForConversation(conversationId),
    ) { convEntity, msgEntities ->
        val conv = convEntity?.toDomain() ?: return@combine null
        val messages = msgEntities.map { it.toDomain() }
        val visible = treeResolver.resolveVisibleBranch(messages, conv.activeLeafId)
        ConversationThread(
            conversation = conv,
            allMessages = messages,
            visibleBranch = visible,
        )
    }.flowOn(ioDispatcher)

    override suspend fun createConversation(
        title: String,
        systemPrompt: String?,
        settings: ChatSettings,
    ): AppResult<Conversation> = withContext(ioDispatcher) {
        val now = System.currentTimeMillis()
        val conv = Conversation(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifEmpty { DEFAULT_CHAT_TITLE }.take(MAX_TITLE_CHARS),
            createdAtMillis = now,
            updatedAtMillis = now,
            systemPrompt = systemPrompt?.trim()?.takeIf { it.isNotEmpty() },
            settings = settings,
            activeLeafId = null,
        )
        conversationDao.upsert(conv.toEntity())
        AppResult.Success(conv)
    }

    override suspend fun renameConversation(conversationId: String, title: String): AppResult<Unit> =
        withContext(ioDispatcher) {
            val cleaned = title.trim().take(MAX_TITLE_CHARS)
            if (cleaned.isEmpty()) {
                return@withContext AppResult.Failure(AppError.Unknown("Conversation title cannot be empty."))
            }
            conversationDao.updateTitle(conversationId, cleaned, System.currentTimeMillis())
            AppResult.Success(Unit)
        }

    override suspend fun updateConversationSettings(
        conversationId: String,
        systemPrompt: String?,
        settings: ChatSettings,
    ): AppResult<Unit> = withContext(ioDispatcher) {
        val cleanPrompt = systemPrompt?.trim()?.takeIf { it.isNotEmpty() }
        val encoded = json.encodeToString(settings)
        conversationDao.updateSettings(conversationId, cleanPrompt, encoded, System.currentTimeMillis())
        AppResult.Success(Unit)
    }

    override suspend fun deleteConversation(conversationId: String): AppResult<Unit> = withContext(ioDispatcher) {
        conversationDao.deleteById(conversationId)
        AppResult.Success(Unit)
    }

    override suspend fun appendMessage(
        conversationId: String,
        parentId: String?,
        role: ChatRole,
        content: String,
        modelId: String?,
        tokenCount: Int?,
        stats: GenerationStats?,
    ): AppResult<ChatMessage> = withContext(ioDispatcher) {
        val conv = conversationDao.getById(conversationId)
            ?: return@withContext AppResult.Failure(AppError.Unknown("Conversation not found."))
        val now = System.currentTimeMillis()
        val message = ChatMessage(
            id = UUID.randomUUID().toString(),
            conversationId = conversationId,
            parentId = parentId,
            role = role,
            content = content,
            modelId = modelId,
            createdAtMillis = now,
            tokenCount = tokenCount,
            stats = stats,
        )
        messageDao.upsert(message.toEntity())
        conversationDao.updateActiveLeaf(conversationId, message.id, now)

        if (role == ChatRole.USER && conv.title == DEFAULT_CHAT_TITLE && content.isNotBlank()) {
            val autoTitle = deriveAutoTitle(content)
            if (autoTitle.isNotEmpty()) {
                conversationDao.updateTitle(conversationId, autoTitle, now)
            }
        }
        AppResult.Success(message)
    }

    override suspend fun updateAssistantMessage(
        messageId: String,
        content: String,
        tokenCount: Int?,
        stats: GenerationStats?,
        modelId: String?,
    ): AppResult<Unit> = withContext(ioDispatcher) {
        val statsJson = stats?.let { json.encodeToString(it) }
        messageDao.updateCompletion(
            id = messageId,
            content = content,
            tokenCount = tokenCount,
            genStatsJson = statsJson,
            modelId = modelId,
        )
        val msg = messageDao.getById(messageId)
        if (msg != null) {
            conversationDao.updateActiveLeaf(msg.conversationId, msg.id, System.currentTimeMillis())
        }
        AppResult.Success(Unit)
    }

    override suspend fun switchBranch(conversationId: String, targetSiblingMessageId: String): AppResult<String?> =
        withContext(ioDispatcher) {
            val messages = messageDao.getForConversation(conversationId).map { it.toDomain() }
            val nextLeafId = treeResolver.resolveLeafForBranch(messages, targetSiblingMessageId)
                ?: return@withContext AppResult.Failure(AppError.Unknown("Branch target not found."))
            conversationDao.updateActiveLeaf(conversationId, nextLeafId, System.currentTimeMillis())
            AppResult.Success(nextLeafId)
        }

    override suspend fun deleteMessage(conversationId: String, messageId: String): AppResult<Unit> =
        withContext(ioDispatcher) {
            val conv = conversationDao.getById(conversationId)
                ?: return@withContext AppResult.Failure(AppError.Unknown("Conversation not found."))
            val allMessages = messageDao.getForConversation(conversationId).map { it.toDomain() }
            val target = allMessages.firstOrNull { it.id == messageId }
                ?: return@withContext AppResult.Success(Unit)
            val idsToDelete = treeResolver.collectSubtreeIds(allMessages, messageId)
            messageDao.deleteByIds(idsToDelete)

            val remaining = allMessages.filterNot { it.id in idsToDelete }
            val nextLeafId = treeResolver.resolveLeafAfterDelete(
                remainingMessages = remaining,
                deletedNode = target,
                previousActiveLeafId = conv.activeLeafId,
            )
            conversationDao.updateActiveLeaf(conversationId, nextLeafId, System.currentTimeMillis())
            AppResult.Success(Unit)
        }

    override suspend fun exportConversation(conversationId: String, format: ChatExportFormat): AppResult<String> =
        withContext(ioDispatcher) {
            val conv = conversationDao.getById(conversationId)?.toDomain()
                ?: return@withContext AppResult.Failure(AppError.Unknown("Conversation not found."))
            val messages = messageDao.getForConversation(conversationId).map { it.toDomain() }
            val visible = treeResolver.resolveVisibleBranch(messages, conv.activeLeafId).map { it.message }
            AppResult.Success(exporter.export(conv, visible, format))
        }

    override suspend fun wipeAllConversations(): AppResult<Unit> = withContext(ioDispatcher) {
        conversationDao.deleteAll()
        AppResult.Success(Unit)
    }

    private fun buildListItem(
        conversation: Conversation,
        messages: List<ChatMessage>,
        matchedSnippet: String?,
    ): ConversationListItem {
        val visible = treeResolver.resolveVisibleBranch(messages, conversation.activeLeafId)
        val preview = visible.lastOrNull()?.message?.content?.trim()?.take(MAX_PREVIEW_CHARS).orEmpty()
        val lastModelId = visible.lastOrNull { it.message.role == ChatRole.ASSISTANT }?.message?.modelId
        return ConversationListItem(
            conversation = conversation,
            previewText = preview,
            messageCount = visible.size,
            lastModelId = lastModelId,
            matchedSnippet = matchedSnippet,
        )
    }

    private fun deriveAutoTitle(prompt: String): String {
        val singleLine = prompt.trim().replace(Regex("\\s+"), " ")
        return if (singleLine.length <= MAX_AUTO_TITLE_CHARS) {
            singleLine
        } else {
            singleLine.take(MAX_AUTO_TITLE_CHARS - 1).trimEnd() + "…"
        }
    }

    private fun ConversationEntity.toDomain(): Conversation {
        val parsedSettings = settingsJson?.let { raw ->
            runCatching { json.decodeFromString<ChatSettings>(raw) }.getOrNull()
        } ?: ChatSettings()
        return Conversation(
            id = id,
            title = title,
            createdAtMillis = createdAt,
            updatedAtMillis = updatedAt,
            systemPrompt = systemPrompt,
            settings = parsedSettings,
            activeLeafId = activeLeafId,
        )
    }

    private fun Conversation.toEntity(): ConversationEntity = ConversationEntity(
        id = id,
        title = title,
        createdAt = createdAtMillis,
        updatedAt = updatedAtMillis,
        systemPrompt = systemPrompt,
        settingsJson = json.encodeToString(settings),
        activeLeafId = activeLeafId,
    )

    private fun MessageEntity.toDomain(): ChatMessage {
        val parsedRole = when (role.lowercase()) {
            "system" -> ChatRole.SYSTEM
            "assistant" -> ChatRole.ASSISTANT
            else -> ChatRole.USER
        }
        val parsedStats = genStatsJson?.let { raw ->
            runCatching { json.decodeFromString<GenerationStats>(raw) }.getOrNull()
        }
        return ChatMessage(
            id = id,
            conversationId = conversationId,
            parentId = parentId,
            role = parsedRole,
            content = content,
            modelId = modelId,
            createdAtMillis = createdAt,
            tokenCount = tokenCount,
            stats = parsedStats,
        )
    }

    private fun ChatMessage.toEntity(): MessageEntity = MessageEntity(
        id = id,
        conversationId = conversationId,
        parentId = parentId,
        role = role.name.lowercase(),
        content = content,
        modelId = modelId,
        createdAt = createdAtMillis,
        tokenCount = tokenCount,
        genStatsJson = stats?.let { json.encodeToString(it) },
    )

    companion object {
        const val DEFAULT_CHAT_TITLE = "New chat"
        private const val MAX_TITLE_CHARS = 80
        private const val MAX_AUTO_TITLE_CHARS = 44
        private const val MAX_PREVIEW_CHARS = 120
    }
}
