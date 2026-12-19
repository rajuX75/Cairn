package com.cairn.domain.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GgufFileGrouperTest {

    private val grouper = GgufFileGrouper()

    @Test
    fun `groups single files and multi-part shards while excluding auxiliary and malicious paths`() {
        val rawFiles = listOf(
            RawRepoFile("model-Q4_K_M.gguf", 2_000_000_000L, "sha-q4"),
            RawRepoFile("Q8_0/model-Q8_0-00001-of-00002.gguf", 1_500_000_000L, "sha-s1"),
            RawRepoFile("Q8_0/model-Q8_0-00002-of-00002.gguf", 1_400_000_000L, "sha-s2"),
            RawRepoFile("broken/model-Q6_K-00001-of-00003.gguf", 1_000_000_000L, "sha-b1"),
            RawRepoFile("mmproj-model-f16.gguf", 600_000_000L, "sha-mmproj"),
            RawRepoFile("imatrix.gguf", 2_000_000L, "sha-imatrix"),
            RawRepoFile("lora-adapter-q4_k_m.gguf", 50_000_000L, "sha-lora"),
            RawRepoFile("README.md", 12_000L, null),
            RawRepoFile("../escape-Q4_K_M.gguf", 100L, null),
            RawRepoFile("/etc/passwd.gguf", 100L, null),
            RawRepoFile("bad\u0000file.gguf", 100L, null),
        )

        val result = grouper.groupFiles(repoId = "org/model", revision = "abc123", rawFiles = rawFiles)

        assertEquals(7, result.excludedCount)
        assertEquals(3, result.groups.size)

        val q4 = result.groups.first { it.quantization == "Q4_K_M" }
        assertTrue(q4.isComplete)
        assertEquals(1, q4.shardCount)
        assertEquals(2_000_000_000L, q4.totalSizeBytes)

        val q8 = result.groups.first { it.quantization == "Q8_0" }
        assertTrue(q8.isComplete)
        assertEquals(2, q8.shardCount)
        assertEquals(2_900_000_000L, q8.totalSizeBytes)
        assertEquals(listOf(1, 2), q8.files.map { it.shardIndex })

        val incomplete = result.groups.first { it.quantization == "Q6_K" }
        assertFalse(incomplete.isComplete)
        assertEquals(3, incomplete.shardCount)
    }

    @Test
    fun `extracts common and modern quantization tags`() {
        assertEquals("Q4_K_M", grouper.extractQuantization("Qwen2.5-3B-Instruct-Q4_K_M.gguf"))
        assertEquals("IQ4_XS", grouper.extractQuantization("gemma-3-4b.IQ4_XS.gguf"))
        assertEquals("Q5_K_S", grouper.extractQuantization("llama-3.2-q5_k_s.gguf"))
        assertEquals("BF16", grouper.extractQuantization("tiny-bf16.gguf"))
    }

    @Test
    fun `excludes MTP and speculative draft files while keeping MPT models`() {
        val rawFiles = listOf(
            RawRepoFile("mtp-q2_0.gguf", 850_000_000L, "sha-mtp"),
            RawRepoFile("model-mtp-f16.gguf", 500_000_000L, "sha-mtp2"),
            RawRepoFile("eagle-head-q4_k_m.gguf", 300_000_000L, "sha-eagle"),
            RawRepoFile("mpt-7b-Q4_K_M.gguf", 4_100_000_000L, "sha-mpt"),
        )

        val result = grouper.groupFiles(repoId = "org/model", revision = "rev1", rawFiles = rawFiles)

        assertEquals(3, result.excludedCount)
        assertEquals(1, result.groups.size)
        assertEquals("mpt-7b-Q4_K_M.gguf", result.groups.first().displayName)
    }
}
