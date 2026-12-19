package com.cairn.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cairn.core.database.entity.ConversationEntity
import com.cairn.core.database.entity.DeviceProfileEntity
import com.cairn.core.database.entity.MessageEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CairnDatabaseTest {

    private lateinit var database: CairnDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CairnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `device profile persists and emits latest snapshot`() = runTest {
        val entity = DeviceProfileEntity(
            id = "current",
            json = """{"tier":"MID"}""",
            capturedAt = 1_700_000_000L,
        )
        database.deviceProfileDao().upsert(entity)
        val latest = database.deviceProfileDao().observeLatest().first()
        assertEquals(entity, latest)
    }

    @Test
    fun `message tree preserves parent_id branching and FTS indexes titles and content`() = runTest {
        val conversation = ConversationEntity(
            id = "conv-1",
            title = "Offline GGUF Architecture Notes",
            createdAt = 100L,
            updatedAt = 200L,
            systemPrompt = "Be concise.",
            settingsJson = null,
            activeLeafId = "msg-2b",
        )
        database.conversationDao().upsert(conversation)

        val root = MessageEntity(
            id = "msg-1",
            conversationId = "conv-1",
            parentId = null,
            role = "user",
            content = "Explain quantization tradeoffs for Q4_K_M on mobile.",
            modelId = null,
            createdAt = 101L,
            tokenCount = 10,
            genStatsJson = null,
        )
        val branchA = MessageEntity(
            id = "msg-2a",
            conversationId = "conv-1",
            parentId = "msg-1",
            role = "assistant",
            content = "Q4_K_M balances perplexity and memory bandwidth on ARM64.",
            modelId = "llama-3.2-3b",
            createdAt = 102L,
            tokenCount = 12,
            genStatsJson = null,
        )
        val branchB = MessageEntity(
            id = "msg-2b",
            conversationId = "conv-1",
            parentId = "msg-1",
            role = "assistant",
            content = "Regenerated explanation covering KV cache memory pressure.",
            modelId = "qwen2.5-3b",
            createdAt = 103L,
            tokenCount = 11,
            genStatsJson = null,
        )

        database.messageDao().upsert(root)
        database.messageDao().upsert(branchA)
        database.messageDao().upsert(branchB)

        val storedMessages = database.messageDao().observeForConversation("conv-1").first()
        assertEquals(3, storedMessages.size)
        assertEquals("msg-1", storedMessages.first { it.id == "msg-2b" }.parentId)

        val titleHits = database.conversationDao().searchByTitleFts(
            CairnFtsQueryFormatter.formatPrefixQuery("Architecture"),
        )
        assertEquals(1, titleHits.size)
        assertEquals("conv-1", titleHits.first().id)

        val contentHits = database.messageDao().searchContentFts(
            CairnFtsQueryFormatter.formatPrefixQuery("bandwidth"),
        )
        assertEquals(1, contentHits.size)
        assertEquals("msg-2a", contentHits.first().id)

        // Verify Room's FTS delete trigger removes deleted message from search results
        database.messageDao().deleteById("msg-2a")
        val afterDeleteHits = database.messageDao().searchContentFts(
            CairnFtsQueryFormatter.formatPrefixQuery("bandwidth"),
        )
        assertTrue(afterDeleteHits.isEmpty())
    }
}
