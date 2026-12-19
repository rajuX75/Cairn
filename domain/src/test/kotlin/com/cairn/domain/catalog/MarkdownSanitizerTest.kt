package com.cairn.domain.catalog

import com.cairn.domain.model.SanitizedMarkdownBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownSanitizerTest {

    private val sanitizer = MarkdownSanitizer()

    @Test
    fun `strips YAML frontmatter, raw HTML, scripts, remote images, and javascript links`() {
        val raw = """
            ---
            license: apache-2.0
            tags:
              - gguf
            ---
            # Qwen 2.5 Instruct
            <script>alert('xss')</script>
            <!-- hidden tracking comment -->
            ![remote banner](https://evil.example/track.png)
            Read the [docs](https://huggingface.co/Qwen) or [click](javascript:alert(1)) <b>safely</b>.

            - Fast local inference
            > Offline-first quote

            ```kotlin
            println("hello")
            ```
        """.trimIndent()

        val doc = sanitizer.sanitize(raw)
        assertFalse(doc.truncated)

        val serialized = doc.blocks.joinToString("\n") { block ->
            when (block) {
                is SanitizedMarkdownBlock.Heading -> block.text
                is SanitizedMarkdownBlock.Paragraph -> block.text
                is SanitizedMarkdownBlock.BulletItem -> block.text
                is SanitizedMarkdownBlock.Quote -> block.text
                is SanitizedMarkdownBlock.CodeBlock -> block.code
                SanitizedMarkdownBlock.Divider -> "---"
            }
        }

        assertTrue(serialized.contains("Qwen 2.5 Instruct"))
        assertTrue(serialized.contains("https://huggingface.co/Qwen"))
        assertFalse(serialized.contains("<script>"))
        assertFalse(serialized.contains("alert('xss')"))
        assertFalse(serialized.contains("javascript:"))
        assertFalse(serialized.contains("evil.example"))
        assertFalse(serialized.contains("<b>"))
        assertFalse(serialized.contains("license: apache-2.0"))
        assertTrue(doc.blocks.any { it is SanitizedMarkdownBlock.CodeBlock && it.language == "kotlin" })
        assertTrue(doc.blocks.any { it is SanitizedMarkdownBlock.BulletItem })
        assertTrue(doc.blocks.any { it is SanitizedMarkdownBlock.Quote })
    }

    @Test
    fun `bounds oversized input cleanly`() {
        val huge = (1..200).joinToString("\n\n") { "Paragraph number $it with safe content." }
        val doc = sanitizer.sanitize(huge)
        assertTrue(doc.truncated)
        assertEquals(80, doc.blocks.size)
    }
}
