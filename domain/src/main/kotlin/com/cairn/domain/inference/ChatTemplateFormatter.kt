package com.cairn.domain.inference

import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatTemplatePreset
import com.cairn.domain.model.ChatTurn
import com.cairn.domain.model.FormattedPrompt
import javax.inject.Inject

/**
 * Resolves GGUF chat templates (with fallback presets when metadata is missing or generic)
 * and formats conversation turns with shared prefix tracking for KV cache reuse.
 */
class ChatTemplateFormatter @Inject constructor() {

    fun detectPreset(metadataTemplate: String?, modelNameHint: String? = null): ChatTemplatePreset {
        val raw = metadataTemplate.orEmpty()
        return when {
            raw.contains("<|start_header_id|>") -> ChatTemplatePreset.LLAMA3
            raw.contains("<start_of_turn>") -> ChatTemplatePreset.GEMMA
            raw.contains("<|assistant|>") || raw.contains("<|user|>") -> ChatTemplatePreset.PHI3
            raw.contains("<|im_start|>") -> ChatTemplatePreset.CHATML
            raw.contains("[INST]") -> ChatTemplatePreset.MISTRAL
            else -> inferPresetFromName(modelNameHint)
        }
    }

    fun format(
        turns: List<ChatTurn>,
        systemPrompt: String?,
        preset: ChatTemplatePreset,
        metadataTemplate: String? = null,
        modelNameHint: String? = null,
        truncatedCount: Int = 0,
        estimatedTokens: Int = 0,
        nearingLimit: Boolean = false,
        previousPrompt: String? = null,
    ): FormattedPrompt {
        val effectivePreset = if (preset == ChatTemplatePreset.AUTO_GGUF) {
            detectPreset(metadataTemplate, modelNameHint)
        } else {
            preset
        }

        val rendered = renderForPreset(
            preset = effectivePreset,
            systemPrompt = systemPrompt?.trim()?.takeIf { it.isNotEmpty() },
            turns = turns,
        )
        val sharedChars = if (previousPrompt != null) {
            longestCommonPrefixLength(previousPrompt, rendered)
        } else {
            0
        }

        return FormattedPrompt(
            promptText = rendered,
            presetUsed = effectivePreset,
            stopSequences = stopSequencesFor(effectivePreset),
            estimatedPromptTokens = estimatedTokens,
            truncatedTurnCount = truncatedCount,
            nearingContextLimit = nearingLimit,
            sharedPrefixChars = sharedChars,
        )
    }

    fun stopSequencesFor(preset: ChatTemplatePreset): List<String> = when (preset) {
        ChatTemplatePreset.AUTO_GGUF, ChatTemplatePreset.CHATML -> listOf("<|im_end|>", "<|endoftext|>")
        ChatTemplatePreset.LLAMA3 -> listOf("<|eot_id|>", "<|end_of_text|>")
        ChatTemplatePreset.GEMMA -> listOf("<end_of_turn>")
        ChatTemplatePreset.PHI3 -> listOf("<|end|>", "<|endoftext|>")
        ChatTemplatePreset.MISTRAL -> listOf("</s>")
        ChatTemplatePreset.RAW -> emptyList()
    }

    private fun inferPresetFromName(nameHint: String?): ChatTemplatePreset {
        val lower = nameHint.orEmpty().lowercase()
        return when {
            "llama-3" in lower || "llama3" in lower -> ChatTemplatePreset.LLAMA3
            "gemma" in lower -> ChatTemplatePreset.GEMMA
            "phi-3" in lower || "phi3" in lower -> ChatTemplatePreset.PHI3
            "mistral" in lower || "mixtral" in lower -> ChatTemplatePreset.MISTRAL
            else -> ChatTemplatePreset.CHATML
        }
    }

    private fun renderForPreset(preset: ChatTemplatePreset, systemPrompt: String?, turns: List<ChatTurn>): String =
        when (preset) {
            ChatTemplatePreset.AUTO_GGUF, ChatTemplatePreset.CHATML -> renderChatMl(systemPrompt, turns)
            ChatTemplatePreset.LLAMA3 -> renderLlama3(systemPrompt, turns)
            ChatTemplatePreset.GEMMA -> renderGemma(systemPrompt, turns)
            ChatTemplatePreset.PHI3 -> renderPhi3(systemPrompt, turns)
            ChatTemplatePreset.MISTRAL -> renderMistral(systemPrompt, turns)
            ChatTemplatePreset.RAW -> renderRaw(systemPrompt, turns)
        }

    private fun renderChatMl(systemPrompt: String?, turns: List<ChatTurn>): String = buildString {
        if (systemPrompt != null) {
            append("<|im_start|>system\n").append(systemPrompt).append("<|im_end|>\n")
        }
        turns.forEach { turn ->
            val roleTag = when (turn.role) {
                ChatRole.SYSTEM -> "system"
                ChatRole.USER -> "user"
                ChatRole.ASSISTANT -> "assistant"
            }
            append("<|im_start|>").append(roleTag).append('\n').append(turn.content).append("<|im_end|>\n")
        }
        append("<|im_start|>assistant\n")
    }

    private fun renderLlama3(systemPrompt: String?, turns: List<ChatTurn>): String = buildString {
        if (systemPrompt != null) {
            append("<|start_header_id|>system<|end_header_id|>\n\n")
            append(systemPrompt)
            append("<|eot_id|>")
        }
        turns.forEach { turn ->
            val roleTag = when (turn.role) {
                ChatRole.SYSTEM -> "system"
                ChatRole.USER -> "user"
                ChatRole.ASSISTANT -> "assistant"
            }
            append("<|start_header_id|>").append(roleTag).append("<|end_header_id|>\n\n")
            append(turn.content)
            append("<|eot_id|>")
        }
        append("<|start_header_id|>assistant<|end_header_id|>\n\n")
    }

    private fun renderGemma(systemPrompt: String?, turns: List<ChatTurn>): String = buildString {
        var systemPrepended = false
        turns.forEach { turn ->
            val roleTag = if (turn.role == ChatRole.ASSISTANT) "model" else "user"
            append("<start_of_turn>").append(roleTag).append('\n')
            if (!systemPrepended && roleTag == "user" && systemPrompt != null) {
                append(systemPrompt).append("\n\n")
                systemPrepended = true
            }
            append(turn.content).append("<end_of_turn>\n")
        }
        if (!systemPrepended && systemPrompt != null) {
            append("<start_of_turn>user\n").append(systemPrompt).append("<end_of_turn>\n")
        }
        append("<start_of_turn>model\n")
    }

    private fun renderPhi3(systemPrompt: String?, turns: List<ChatTurn>): String = buildString {
        if (systemPrompt != null) {
            append("<|system|>\n").append(systemPrompt).append("<|end|>\n")
        }
        turns.forEach { turn ->
            val roleTag = when (turn.role) {
                ChatRole.SYSTEM -> "system"
                ChatRole.USER -> "user"
                ChatRole.ASSISTANT -> "assistant"
            }
            append("<|").append(roleTag).append("|>\n").append(turn.content).append("<|end|>\n")
        }
        append("<|assistant|>\n")
    }

    private fun renderMistral(systemPrompt: String?, turns: List<ChatTurn>): String = buildString {
        var systemPrepended = false
        turns.forEach { turn ->
            when (turn.role) {
                ChatRole.USER -> {
                    append("[INST] ")
                    if (!systemPrepended && systemPrompt != null) {
                        append(systemPrompt).append("\n\n")
                        systemPrepended = true
                    }
                    append(turn.content).append(" [/INST]")
                }
                ChatRole.ASSISTANT -> append(turn.content).append("</s>")
                ChatRole.SYSTEM -> Unit
            }
        }
        if (turns.none { it.role == ChatRole.USER } && systemPrompt != null) {
            append("[INST] ").append(systemPrompt).append(" [/INST]")
        }
    }

    private fun renderRaw(systemPrompt: String?, turns: List<ChatTurn>): String = buildString {
        if (systemPrompt != null) {
            append(systemPrompt).append("\n\n")
        }
        turns.forEach { turn ->
            val prefix = when (turn.role) {
                ChatRole.SYSTEM -> "System: "
                ChatRole.USER -> "User: "
                ChatRole.ASSISTANT -> "Assistant: "
            }
            append(prefix).append(turn.content).append('\n')
        }
        append("Assistant: ")
    }

    private fun longestCommonPrefixLength(first: String, second: String): Int {
        val limit = minOf(first.length, second.length)
        var i = 0
        while (i < limit && first[i] == second[i]) {
            i++
        }
        return i
    }
}
