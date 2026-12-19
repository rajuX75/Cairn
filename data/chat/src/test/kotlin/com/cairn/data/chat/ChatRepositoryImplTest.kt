package com.cairn.data.chat

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cairn.core.database.CairnDatabase
import com.cairn.domain.chat.ChatExporter
import com.cairn.domain.chat.ChatTreeResolver
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ChatExportFormat
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatSettings
import com.cairn.domain.model.GenerationStats
import com.cairn.domain.model.SamplingParams
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatRepositoryImplTest {

    private lateinit var database: CairnDatabase
    private lateinit var chatRepository: ChatRepositoryImpl
    private lateinit var presetRepository: PromptPresetRepositoryImpl

    private val testDispatcher = UnconfinedTestDispatcher()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CairnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        chatRepository = ChatRepositoryImpl(
            conversationDao = database.conversationDao(),
            messageDao = database.messageDao(),
            treeResolver = ChatTreeResolver(),
            exporter = ChatExporter(json),
            json = json,
            ioDispatcher = testDispatcher,
        )
        presetRepository = PromptPresetRepositoryImpl(
            promptPresetDao = database.promptPresetDao(),
            ioDispatcher = testDispatcher,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `create append auto-title branch switching and subtree delete work end to end`() = runTest(testDispatcher) {
        val convResult = chatRepository.createConversation(
            title = ChatRepositoryImpl.DEFAULT_CHAT_TITLE,
            systemPrompt = "You are offline.",
        )
        assertTrue(convResult is AppResult.Success)
        val convId = (convResult as AppResult.Success).data.id

        val u1 = (
            chatRepository.appendMessage(
                conversationId = convId,
                parentId = null,
                role = ChatRole.USER,
                content = "How does GGUF quantization affect device memory usage?",
            ) as AppResult.Success
            ).data

        val a1 = (
            chatRepository.appendMessage(
                conversationId = convId,
                parentId = u1.id,
                role = ChatRole.ASSISTANT,
                content = "Q4_K_M uses roughly 0.55 bytes per parameter.",
                modelId = "Qwen2.5-3B-Q4_K_M",
                tokenCount = 12,
                stats = GenerationStats(12, 18.0, 190L),
            ) as AppResult.Success
            ).data

        // Regenerate sibling branch from u1
        val a2 = (
            chatRepository.appendMessage(
                conversationId = convId,
                parentId = u1.id,
                role = ChatRole.ASSISTANT,
                content = "Lower-bit quantizations shrink RAM and speed up token bandwidth.",
                modelId = "Qwen2.5-3B-Q4_K_M",
            ) as AppResult.Success
            ).data

        var thread = chatRepository.observeConversationThread(convId).first()
        assertNotNull(thread)
        assertTrue(thread!!.conversation.title.startsWith("How does GGUF quantization"))
        assertTrue(thread.conversation.title.endsWith("…"))
        assertTrue(thread.conversation.title.length <= 44)
        assertEquals(listOf(u1.id, a2.id), thread.visibleBranch.map { it.message.id })
        assertEquals(1, thread.visibleBranch[1].siblingIndex)
        assertEquals(2, thread.visibleBranch[1].siblingCount)

        // Switch back to branch 1 (a1)
        val switched = chatRepository.switchBranch(convId, a1.id)
        assertTrue(switched is AppResult.Success)
        thread = chatRepository.observeConversationThread(convId).first()
        assertEquals(listOf(u1.id, a1.id), thread!!.visibleBranch.map { it.message.id })

        // Delete a1 subtree -> active leaf recovers to sibling a2
        chatRepository.deleteMessage(convId, a1.id)
        thread = chatRepository.observeConversationThread(convId).first()
        assertEquals(listOf(u1.id, a2.id), thread!!.visibleBranch.map { it.message.id })
    }

    @Test
    fun `searchConversations queries FTS4 title and message content and export returns active branch`() =
        runTest(testDispatcher) {
            val convA = (chatRepository.createConversation("Kotlin Architecture") as AppResult.Success).data
            chatRepository.appendMessage(
                conversationId = convA.id,
                parentId = null,
                role = ChatRole.USER,
                content = "How do Room FTS4 triggers synchronize virtual tables?",
            )

            val convB = (chatRepository.createConversation("Travel Packing List") as AppResult.Success).data
            chatRepository.appendMessage(
                conversationId = convB.id,
                parentId = null,
                role = ChatRole.USER,
                content = "List cold weather layering items.",
            )

            val titleHit = chatRepository.searchConversations("Architecture") as AppResult.Success
            assertEquals(listOf(convA.id), titleHit.data.map { it.conversation.id })

            val contentHit = chatRepository.searchConversations("triggers") as AppResult.Success
            assertEquals(listOf(convA.id), contentHit.data.map { it.conversation.id })
            assertTrue(contentHit.data.first().matchedSnippet.orEmpty().contains("triggers"))

            chatRepository.updateConversationSettings(
                conversationId = convA.id,
                systemPrompt = "Cite SQLite docs.",
                settings = ChatSettings(sampling = SamplingParams(temperature = 0.25f, maxTokens = 512)),
            )

            val mdExport = chatRepository.exportConversation(convA.id, ChatExportFormat.MARKDOWN) as AppResult.Success
            assertTrue(mdExport.data.contains("# Kotlin Architecture"))
            assertTrue(mdExport.data.contains("Cite SQLite docs."))
            assertTrue(mdExport.data.contains("How do Room FTS4 triggers synchronize virtual tables?"))

            val jsonExport = chatRepository.exportConversation(convA.id, ChatExportFormat.JSON) as AppResult.Success
            assertTrue(jsonExport.data.contains("\"title\":\"Kotlin Architecture\""))
            assertFalse(jsonExport.data.contains("Travel Packing List"))
        }

    @Test
    fun `prompt preset repository seeds defaults and supports save and delete`() = runTest(testDispatcher) {
        val initial = presetRepository.observePresets().first()
        assertEquals(4, initial.size)

        val saved = presetRepository.savePreset(
            name = "Rust Auditor",
            text = "Audit unsafe blocks and lifetimes.",
        )
        assertTrue(saved is AppResult.Success)
        val createdId = (saved as AppResult.Success).data.id

        val afterAdd = presetRepository.observePresets().first()
        assertEquals(5, afterAdd.size)
        assertTrue(afterAdd.any { it.name == "Rust Auditor" })

        presetRepository.deletePreset(createdId)
        val afterDelete = presetRepository.observePresets().first()
        assertEquals(4, afterDelete.size)
    }

    @Test
    fun `wipeAllConversations clears conversations, messages, and FTS search index while preserving presets`() =
        runTest(testDispatcher) {
            // Seed default presets + one conversation with message
            val presetsBefore = presetRepository.observePresets().first()
            assertEquals(4, presetsBefore.size)

            val conv = (chatRepository.createConversation("Offline Notes") as AppResult.Success).data
            chatRepository.appendMessage(
                conversationId = conv.id,
                parentId = null,
                role = ChatRole.USER,
                content = "Keep this private note local only.",
            )
            assertEquals(1, chatRepository.observeConversations().first().size)

            val wiped = chatRepository.wipeAllConversations()
            assertTrue(wiped is AppResult.Success)
            assertTrue(chatRepository.observeConversations().first().isEmpty())
            val searchAfter = chatRepository.searchConversations("private") as AppResult.Success
            assertTrue(searchAfter.data.isEmpty())
            assertEquals(4, presetRepository.observePresets().first().size)
        }
}
