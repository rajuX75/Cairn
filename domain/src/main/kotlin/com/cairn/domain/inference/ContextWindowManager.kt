package com.cairn.domain.inference

import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatTurn
import javax.inject.Inject
import kotlin.math.ceil

data class ContextWindowFit(
    val keptTurns: List<ChatTurn>,
    val truncatedCount: Int,
    val estimatedPromptTokens: Int,
    val nearingLimit: Boolean,
)

/**
 * Manages conversation turn fitting inside the configured context window while
 * preserving the pinned system prompt and the most recent turns.
 */
class ContextWindowManager @Inject constructor() {

    fun fitTurns(
        turns: List<ChatTurn>,
        systemPrompt: String?,
        contextLength: Int,
        reserveOutputTokens: Int = DEFAULT_RESERVE_OUTPUT_TOKENS,
    ): ContextWindowFit {
        val nonSystemTurns = turns.filter { it.role != ChatRole.SYSTEM }
        val systemTokens = estimateTokens(systemPrompt.orEmpty()) + TEMPLATE_OVERHEAD_PER_TURN
        val safeContext = contextLength.coerceAtLeast(MIN_CONTEXT_TOKENS)
        val promptBudget = (safeContext - reserveOutputTokens.coerceAtMost(safeContext / 2))
            .coerceAtLeast(MIN_PROMPT_BUDGET)

        if (nonSystemTurns.isEmpty()) {
            val nearing = systemTokens >= (promptBudget * NEAR_LIMIT_RATIO).toInt()
            return ContextWindowFit(
                keptTurns = emptyList(),
                truncatedCount = 0,
                estimatedPromptTokens = systemTokens,
                nearingLimit = nearing,
            )
        }

        val keptReversed = mutableListOf<ChatTurn>()
        var runningTokens = systemTokens
        for (index in nonSystemTurns.lastIndex downTo 0) {
            val candidate = nonSystemTurns[index]
            val turnTokens = estimateTokens(candidate.content) + TEMPLATE_OVERHEAD_PER_TURN
            val mustKeepLatest = keptReversed.isEmpty()
            if (runningTokens + turnTokens <= promptBudget || mustKeepLatest) {
                keptReversed += candidate
                runningTokens += turnTokens
            } else {
                break
            }
        }

        val keptTurns = keptReversed.asReversed()
        val truncatedCount = (nonSystemTurns.size - keptTurns.size).coerceAtLeast(0)
        val nearingLimit = truncatedCount > 0 || runningTokens >= (promptBudget * NEAR_LIMIT_RATIO).toInt()
        return ContextWindowFit(
            keptTurns = keptTurns,
            truncatedCount = truncatedCount,
            estimatedPromptTokens = runningTokens,
            nearingLimit = nearingLimit,
        )
    }

    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        // Conservative ~3.6 chars/token estimate tuned for mixed English & code before native tokenize.
        return ceil(text.length / CHARS_PER_TOKEN).toInt().coerceAtLeast(1)
    }

    companion object {
        private const val CHARS_PER_TOKEN = 3.6
        private const val TEMPLATE_OVERHEAD_PER_TURN = 8
        private const val DEFAULT_RESERVE_OUTPUT_TOKENS = 256
        private const val MIN_CONTEXT_TOKENS = 256
        private const val MIN_PROMPT_BUDGET = 128
        private const val NEAR_LIMIT_RATIO = 0.85
    }
}
