package com.cairn.domain.catalog

import com.cairn.domain.model.SanitizedMarkdownBlock
import javax.inject.Inject

data class SanitizedMarkdownDocument(val blocks: List<SanitizedMarkdownBlock>, val truncated: Boolean)

/**
 * Sanitizes untrusted Hugging Face model card Markdown into safe, structured text blocks.
 *
 * Security rules (AGENTS.md §7):
 * - Strips YAML frontmatter (`--- ... ---`).
 * - Strips raw HTML tags, `<script>` / `<style>` blocks, and HTML comments.
 * - Drops remote images (`![alt](url)`) so no implicit network requests or tracking pixels occur.
 * - Strips dangerous link schemes (`javascript:`, `data:`, `file:`) and preserves plain readable text.
 * - Bounds total input length and emitted block count to protect UI performance.
 */
class MarkdownSanitizer @Inject constructor() {

    fun sanitize(rawMarkdown: String?): SanitizedMarkdownDocument {
        if (rawMarkdown.isNullOrBlank()) {
            return SanitizedMarkdownDocument(blocks = emptyList(), truncated = false)
        }

        val wasTruncatedByLength = rawMarkdown.length > MAX_INPUT_CHARS
        val bounded = rawMarkdown.take(MAX_INPUT_CHARS)
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val withoutFrontmatter = stripYamlFrontmatter(bounded)
        val withoutDangerousBlocks = withoutFrontmatter
            .replace(SCRIPT_OR_STYLE_REGEX, "")
            .replace(HTML_COMMENT_REGEX, "")

        val lines = withoutDangerousBlocks.split('\n')
        val blocks = mutableListOf<SanitizedMarkdownBlock>()
        var index = 0
        var truncatedByBlocks = false

        while (index < lines.size && !truncatedByBlocks) {
            if (blocks.size >= MAX_BLOCKS) {
                truncatedByBlocks = true
            } else {
                val trimmed = lines[index].trim()
                index = when {
                    trimmed.isEmpty() -> index + 1
                    trimmed.startsWith("```") -> consumeCodeFence(lines, index, blocks)
                    DIVIDER_REGEX.matches(trimmed) -> {
                        blocks += SanitizedMarkdownBlock.Divider
                        index + 1
                    }
                    HEADING_REGEX.matches(trimmed) -> {
                        consumeHeading(trimmed, blocks)
                        index + 1
                    }
                    trimmed.startsWith(">") -> {
                        val cleaned = sanitizeInline(trimmed.removePrefix(">").trim())
                        if (cleaned.isNotEmpty()) blocks += SanitizedMarkdownBlock.Quote(cleaned)
                        index + 1
                    }
                    BULLET_REGEX.matches(trimmed) -> {
                        val cleaned = sanitizeInline(trimmed.replaceFirst(BULLET_PREFIX_REGEX, ""))
                        if (cleaned.isNotEmpty()) blocks += SanitizedMarkdownBlock.BulletItem(cleaned)
                        index + 1
                    }
                    else -> consumeParagraph(lines, index, blocks)
                }
            }
        }

        return SanitizedMarkdownDocument(
            blocks = blocks,
            truncated = wasTruncatedByLength || truncatedByBlocks,
        )
    }

    private fun consumeCodeFence(
        lines: List<String>,
        startIndex: Int,
        blocks: MutableList<SanitizedMarkdownBlock>,
    ): Int {
        val lang = lines[startIndex].trim().removePrefix("```").trim().take(24).ifEmpty { null }
        val codeLines = mutableListOf<String>()
        var idx = startIndex + 1
        while (idx < lines.size && !lines[idx].trim().startsWith("```")) {
            if (codeLines.size < MAX_CODE_LINES) {
                codeLines += lines[idx].take(MAX_LINE_LENGTH)
            }
            idx++
        }
        if (codeLines.isNotEmpty()) {
            blocks += SanitizedMarkdownBlock.CodeBlock(language = lang, code = codeLines.joinToString("\n"))
        }
        return idx + 1
    }

    private fun consumeHeading(trimmed: String, blocks: MutableList<SanitizedMarkdownBlock>) {
        val match = HEADING_REGEX.matchEntire(trimmed) ?: return
        val level = match.groupValues[1].length.coerceIn(1, 6)
        val cleaned = sanitizeInline(match.groupValues[2])
        if (cleaned.isNotEmpty()) {
            blocks += SanitizedMarkdownBlock.Heading(level = level, text = cleaned)
        }
    }

    private fun consumeParagraph(
        lines: List<String>,
        startIndex: Int,
        blocks: MutableList<SanitizedMarkdownBlock>,
    ): Int {
        val paragraphParts = mutableListOf<String>()
        var idx = startIndex
        while (idx < lines.size) {
            val candidate = lines[idx].trim()
            if (isBlockBoundary(candidate)) break
            val cleaned = sanitizeInline(candidate)
            if (cleaned.isNotEmpty()) {
                paragraphParts += cleaned
            }
            idx++
        }
        if (paragraphParts.isNotEmpty()) {
            blocks += SanitizedMarkdownBlock.Paragraph(
                paragraphParts.joinToString(" ").take(MAX_PARAGRAPH_CHARS),
            )
        }
        return idx
    }

    private fun isBlockBoundary(candidate: String): Boolean = candidate.isEmpty() ||
        candidate.startsWith("```") ||
        DIVIDER_REGEX.matches(candidate) ||
        HEADING_REGEX.matches(candidate) ||
        candidate.startsWith(">") ||
        BULLET_REGEX.matches(candidate)

    private fun stripYamlFrontmatter(input: String): String {
        if (!input.startsWith("---\n") && input != "---") return input
        val endIdx = input.indexOf("\n---", startIndex = 3)
        if (endIdx == -1) return input
        val afterClose = input.indexOf('\n', startIndex = endIdx + 4)
        return if (afterClose == -1) "" else input.substring(afterClose + 1)
    }

    private fun sanitizeInline(line: String): String {
        val withoutImages = IMAGE_REGEX.replace(line, "")
        val safeLinks = LINK_REGEX.replace(withoutImages) { match ->
            val label = match.groupValues[1].trim()
            val url = match.groupValues[2].trim()
            if (label.isEmpty()) {
                ""
            } else if (url.startsWith("https://", ignoreCase = true)) {
                "$label ($url)"
            } else {
                label
            }
        }
        return safeLinks
            .replace(HTML_TAG_REGEX, "")
            .replace(INLINE_STYLE_REGEX, "$1")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .take(MAX_LINE_LENGTH)
    }

    companion object {
        private const val MAX_INPUT_CHARS = 32_000
        private const val MAX_BLOCKS = 80
        private const val MAX_CODE_LINES = 60
        private const val MAX_LINE_LENGTH = 600
        private const val MAX_PARAGRAPH_CHARS = 1500

        private val SCRIPT_OR_STYLE_REGEX =
            Regex("""<(script|style)\b[^>]*>.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val HTML_COMMENT_REGEX = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
        private val IMAGE_REGEX = Regex("""!\[[^\]]*]\([^)]*\)""")
        private val LINK_REGEX = Regex("""\[([^\]]+)]\(([^)]+)\)""")
        private val INLINE_STYLE_REGEX = Regex("""[*_~`]+([^*_~`]+)[*_~`]+""")
        private val HEADING_REGEX = Regex("""^(#{1,6})\s+(.+)$""")
        private val DIVIDER_REGEX = Regex("""^([-*_])\1{2,}$""")
        private val BULLET_REGEX = Regex("""^(?:[-*+]|\d+\.)\s+.+$""")
        private val BULLET_PREFIX_REGEX = Regex("""^(?:[-*+]|\d+\.)\s+""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
    }
}
