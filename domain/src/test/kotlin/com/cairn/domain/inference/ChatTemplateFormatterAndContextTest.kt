package com.cairn.domain.inference

import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatTemplatePreset
import com.cairn.domain.model.ChatTurn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTemplateFormatterAndContextTest {

    private val formatter = ChatTemplateFormatter()
    private val contextManager = ContextWindowManager()

    @Test
    fun `auto detects Llama 3, Gemma, and ChatML presets from GGUF metadata`() {
        assertEquals(
            ChatTemplatePreset.LLAMA3,
            formatter.detectPreset("{% if true %}<|start_header_id|>user<|end_header_id|>{% endif %}"),
        )
        assertEquals(
            ChatTemplatePreset.GEMMA,
            formatter.detectPreset("<start_of_turn>user\n{{ content }}<end_of_turn>"),
        )
        assertEquals(
            ChatTemplatePreset.CHATML,
            formatter.detectPreset("<|im_start|>user\n{{ content }}<|im_end|>"),
        )
        assertEquals(
            ChatTemplatePreset.MISTRAL,
            formatter.detectPreset(null, modelNameHint = "Mistral-7B-Instruct-v0.3"),
        )
    }

    @Test
    fun `format computes shared KV cache prefix length across sequential turns`() {
        val turn1 = listOf(ChatTurn("1", ChatRole.USER, "Who wrote The Hobbit?"))
        val first = formatter.format(
            turns = turn1,
            systemPrompt = "Be concise.",
            preset = ChatTemplatePreset.CHATML,
        )
        val turn2 = turn1 + listOf(
            ChatTurn("2", ChatRole.ASSISTANT, "J.R.R. Tolkien."),
            ChatTurn("3", ChatRole.USER, "When was it published?"),
        )
        val second = formatter.format(
            turns = turn2,
            systemPrompt = "Be concise.",
            preset = ChatTemplatePreset.CHATML,
            previousPrompt = first.promptText + "J.R.R. Tolkien.<|im_end|>\n",
        )
        assertTrue(second.sharedPrefixChars > first.promptText.length)
        assertEquals(listOf("<|im_end|>", "<|endoftext|>"), second.stopSequences)
    }

    @Test
    fun `context window truncates oldest turns first while keeping system prompt and latest turn`() {
        val turns = (1..8).map { i ->
            ChatTurn(
                id = "t-$i",
                role = if (i % 2 == 1) ChatRole.USER else ChatRole.ASSISTANT,
                content = "Turn $i " + "alpha beta gamma delta ".repeat(12),
            )
        }
        val fit = contextManager.fitTurns(
            turns = turns,
            systemPrompt = "System instructions must stay pinned.",
            contextLength = 512,
            reserveOutputTokens = 128,
        )
        assertTrue(fit.truncatedCount > 0)
        assertTrue(fit.nearingLimit)
        assertEquals("t-8", fit.keptTurns.last().id)
        assertFalse(fit.keptTurns.any { it.id == "t-1" })
    }
}
