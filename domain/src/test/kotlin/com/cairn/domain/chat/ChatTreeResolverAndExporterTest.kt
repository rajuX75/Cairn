package com.cairn.domain.chat

import com.cairn.domain.model.ChatExportFormat
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatSettings
import com.cairn.domain.model.Conversation
import com.cairn.domain.model.GenerationStats
import com.cairn.domain.model.SamplingParams
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTreeResolverAndExporterTest {

    private val resolver = ChatTreeResolver()
    private val exporter = ChatExporter(Json { ignoreUnknownKeys = true })

    @Test
    fun `resolveVisibleBranch handles branching edits and regenerations`() {
        val u1 = msg("u1", null, ChatRole.USER, "Explain GGUF", 100L)
        val a1 = msg("a1", "u1", ChatRole.ASSISTANT, "First answer", 200L)
        val a2 = msg("a2", "u1", ChatRole.ASSISTANT, "Regenerated answer", 300L)
        val u2 = msg("u2", "a2", ChatRole.USER, "Show code", 400L)
        val a3 = msg("a3", "u2", ChatRole.ASSISTANT, "Code snippet", 500L)

        val visible = resolver.resolveVisibleBranch(listOf(u1, a1, a2, u2, a3), activeLeafId = "a3")

        assertEquals(listOf("u1", "a2", "u2", "a3"), visible.map { it.message.id })
        assertEquals(0, visible[0].siblingIndex)
        assertEquals(1, visible[0].siblingCount)
        assertEquals(1, visible[1].siblingIndex)
        assertEquals(2, visible[1].siblingCount)
        assertEquals(listOf("a1", "a2"), visible[1].siblingIds)
    }

    @Test
    fun `resolveLeafForBranch descends to newest leaf of selected sibling`() {
        val u1 = msg("u1", null, ChatRole.USER, "Root", 100L)
        val a1 = msg("a1", "u1", ChatRole.ASSISTANT, "Branch 1", 200L)
        val u1b = msg("u1b", "a1", ChatRole.USER, "Follow up", 250L)
        val a1b = msg("a1b", "u1b", ChatRole.ASSISTANT, "Deep leaf", 280L)
        val a2 = msg("a2", "u1", ChatRole.ASSISTANT, "Branch 2", 300L)

        val leafForBranch1 = resolver.resolveLeafForBranch(listOf(u1, a1, u1b, a1b, a2), startNodeId = "a1")
        val leafForBranch2 = resolver.resolveLeafForBranch(listOf(u1, a1, u1b, a1b, a2), startNodeId = "a2")

        assertEquals("a1b", leafForBranch1)
        assertEquals("a2", leafForBranch2)
    }

    @Test
    fun `resolveVisibleBranch breaks cycles safely`() {
        val m1 = msg("m1", "m2", ChatRole.USER, "Loop A", 100L)
        val m2 = msg("m2", "m1", ChatRole.ASSISTANT, "Loop B", 200L)

        val visible = resolver.resolveVisibleBranch(listOf(m1, m2), activeLeafId = "m2")
        assertEquals(listOf("m1", "m2"), visible.map { it.message.id })
    }

    @Test
    fun `collectSubtreeIds and resolveLeafAfterDelete prune subtree and preserve sibling branch`() {
        val u1 = msg("u1", null, ChatRole.USER, "Hello", 100L)
        val a1 = msg("a1", "u1", ChatRole.ASSISTANT, "Branch 1", 200L)
        val a2 = msg("a2", "u1", ChatRole.ASSISTANT, "Branch 2", 300L)
        val u2 = msg("u2", "a2", ChatRole.USER, "Follow up", 400L)
        val all = listOf(u1, a1, a2, u2)

        val subtree = resolver.collectSubtreeIds(all, "a2")
        assertEquals(setOf("a2", "u2"), subtree.toSet())

        val remaining = all.filterNot { it.id in subtree }
        val nextLeaf = resolver.resolveLeafAfterDelete(remaining, deletedNode = a2, previousActiveLeafId = "u2")
        assertEquals("a1", nextLeaf)

        assertNull(resolver.resolveLeafAfterDelete(emptyList(), deletedNode = u1, previousActiveLeafId = "u1"))
    }

    @Test
    fun `exporter renders markdown and structured json for active branch`() {
        val conv = Conversation(
            id = "c1",
            title = "Offline Kotlin Helper",
            createdAtMillis = 1_700_000_000_000L,
            updatedAtMillis = 1_700_000_010_000L,
            systemPrompt = "Be concise.",
            settings = ChatSettings(sampling = SamplingParams(temperature = 0.4f, maxTokens = 512)),
            activeLeafId = "a1",
        )
        val messages = listOf(
            msg("u1", null, ChatRole.USER, "Write a sum helper", 1_700_000_001_000L),
            msg(
                id = "a1",
                parentId = "u1",
                role = ChatRole.ASSISTANT,
                content = "```kotlin\nfun sum(x: List<Int>) = x.sum()\n```",
                createdAt = 1_700_000_005_000L,
                modelId = "Qwen2.5-3B-Q4_K_M",
                stats = GenerationStats(tokensGenerated = 18, tokensPerSecond = 24.5, ttftMs = 140L),
            ),
        )

        val md = exporter.export(conv, messages, ChatExportFormat.MARKDOWN)
        assertTrue(md.contains("# Offline Kotlin Helper"))
        assertTrue(md.contains("## System Prompt"))
        assertTrue(md.contains("Be concise."))
        assertTrue(md.contains("### Assistant (`Qwen2.5-3B-Q4_K_M`)"))
        assertTrue(md.contains("18 tokens"))

        val jsonText = exporter.export(conv, messages, ChatExportFormat.JSON)
        assertTrue(jsonText.contains("\"schemaVersion\":1"))
        assertTrue(jsonText.contains("\"title\":\"Offline Kotlin Helper\""))
        assertTrue(jsonText.contains("\"parentId\":\"u1\""))
        assertTrue(jsonText.contains("\"tokensGenerated\":18"))
    }

    private fun msg(
        id: String,
        parentId: String?,
        role: ChatRole,
        content: String,
        createdAt: Long,
        modelId: String? = null,
        stats: GenerationStats? = null,
    ): ChatMessage = ChatMessage(
        id = id,
        conversationId = "c1",
        parentId = parentId,
        role = role,
        content = content,
        modelId = modelId,
        createdAtMillis = createdAt,
        tokenCount = content.length / 4,
        stats = stats,
    )
}
