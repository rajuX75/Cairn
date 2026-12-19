package com.cairn.domain.catalog

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GgufHeaderMetadataParserTest {

    private val parser = GgufHeaderMetadataParser()

    @Test
    fun `parses valid GGUF v3 header metadata`() {
        val bytes = buildSyntheticGguf(
            version = 3,
            entries = listOf(
                KvEntry.Str("general.architecture", "qwen2"),
                KvEntry.U32("qwen2.context_length", 32768),
                KvEntry.U32("qwen2.block_count", 28),
                KvEntry.U32("qwen2.attention.head_count", 16),
                KvEntry.U32("qwen2.attention.head_count_kv", 2),
                KvEntry.U32("qwen2.embedding_length", 2048),
                KvEntry.U32("general.file_type", 15),
            ),
        )

        val info = parser.parse(bytes)
        assertNotNull(info)
        assertEquals(3, info?.formatVersion)
        assertEquals("qwen2", info?.architecture)
        assertEquals(32768, info?.contextLength)
        assertEquals(28, info?.blockCount)
        assertEquals(16, info?.headCount)
        assertEquals(2, info?.headCountKv)
        assertEquals(2048, info?.embeddingLength)
        assertEquals(15, info?.fileType)
    }

    @Test
    fun `safely rejects malformed magic, unsupported versions, and truncated prefixes`() {
        assertNull(parser.parse(ByteArray(4)))
        assertNull(parser.parse("NOTG000000000000000000000000".toByteArray()))

        val badVersion = buildSyntheticGguf(version = 99, entries = emptyList())
        assertNull(parser.parse(badVersion))

        // Partial prefix truncated midway through a key-value pair still returns partial parsed fields cleanly
        val full = buildSyntheticGguf(
            version = 3,
            entries = listOf(
                KvEntry.Str("general.architecture", "llama"),
                KvEntry.U32("llama.context_length", 8192),
            ),
        )
        val truncated = full.copyOf(full.size - 6)
        val partial = parser.parse(truncated)
        assertNotNull(partial)
        assertEquals("llama", partial?.architecture)
        assertNull(partial?.contextLength)
    }

    private sealed interface KvEntry {
        data class Str(val key: String, val value: String) : KvEntry
        data class U32(val key: String, val value: Int) : KvEntry
    }

    private fun buildSyntheticGguf(version: Int, entries: List<KvEntry>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("GGUF".toByteArray(Charsets.US_ASCII))
        out.write(intLe(version))
        out.write(longLe(0L)) // tensor count
        out.write(longLe(entries.size.toLong()))

        for (entry in entries) {
            when (entry) {
                is KvEntry.Str -> {
                    writeString(out, entry.key)
                    out.write(intLe(8))
                    writeString(out, entry.value)
                }
                is KvEntry.U32 -> {
                    writeString(out, entry.key)
                    out.write(intLe(4))
                    out.write(intLe(entry.value))
                }
            }
        }
        return out.toByteArray()
    }

    private fun writeString(out: ByteArrayOutputStream, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        out.write(longLe(bytes.size.toLong()))
        out.write(bytes)
    }

    private fun intLe(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    private fun longLe(v: Long): ByteArray = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()
}
