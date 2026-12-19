package com.cairn.domain.catalog

import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.ModelFileItem
import java.util.Locale
import javax.inject.Inject

data class RawRepoFile(val path: String, val sizeBytes: Long, val sha256: String?)

data class GroupedRepoFiles(val groups: List<GgufFileGroup>, val excludedCount: Int)

/**
 * Validates untrusted repository paths from Hugging Face, excludes auxiliary/non-GGUF files,
 * extracts quantization tags, and groups split GGUF shards (`-00001-of-00004.gguf`) into atomic
 * downloadable [GgufFileGroup] entries.
 */
class GgufFileGrouper @Inject constructor() {

    fun groupFiles(repoId: String, revision: String, rawFiles: List<RawRepoFile>): GroupedRepoFiles {
        var excludedCount = 0
        val buckets = linkedMapOf<String, MutableList<ParsedShard>>()

        for (raw in rawFiles) {
            if (!isSafeRepoPath(raw.path) || !isModelGgufPath(raw.path)) {
                excludedCount++
            } else {
                val parsed = parseGgufPath(repoId = repoId, revision = revision, raw = raw)
                buckets.getOrPut(parsed.groupKey) { mutableListOf() }.add(parsed)
            }
        }

        val groups = buckets.entries.map { (groupKey, shards) ->
            val sortedShards = shards.sortedWith(compareBy<ParsedShard>({ it.shardIndex }, { it.item.path }))
            val expectedCount = sortedShards.maxOf { it.shardCount }
            val distinctIndices = sortedShards.map { it.shardIndex }.toSet()
            val isComplete = expectedCount >= 1 &&
                sortedShards.size == expectedCount &&
                (1..expectedCount).all { it in distinctIndices }

            val first = sortedShards.first()
            GgufFileGroup(
                groupId = "$repoId@$revision::$groupKey",
                displayName = first.displayName,
                quantization = first.quantization,
                totalSizeBytes = sortedShards.sumOf { it.item.sizeBytes.coerceAtLeast(0L) },
                shardCount = expectedCount,
                isComplete = isComplete,
                files = sortedShards.map { shard ->
                    shard.item.copy(
                        shardCount = expectedCount,
                        groupId = "$repoId@$revision::$groupKey",
                    )
                },
            )
        }.sortedWith(
            compareBy<GgufFileGroup>(
                { !it.isComplete },
                { it.totalSizeBytes },
                { it.displayName.lowercase(Locale.US) },
            ),
        )

        return GroupedRepoFiles(groups = groups, excludedCount = excludedCount)
    }

    fun isSafeRepoPath(path: String): Boolean {
        if (path.isBlank() || path.length > MAX_PATH_LENGTH) return false
        if (path.startsWith("/") || path.startsWith("\\")) return false
        if (path.contains('\\')) return false
        if (path.any { it.code < 0x20 || it.code == 0x7F }) return false
        val segments = path.split('/')
        return segments.none { it.isEmpty() || it == "." || it == ".." }
    }

    fun extractQuantization(fileName: String): String? {
        val match = QUANTIZATION_REGEX.find(fileName) ?: return null
        return match.groupValues[1].uppercase(Locale.US)
    }

    private fun isModelGgufPath(path: String): Boolean {
        val lower = path.lowercase(Locale.US)
        if (!lower.endsWith(".gguf")) return false
        val fileName = lower.substringAfterLast('/')
        if (EXCLUDED_NAME_TOKENS.any { token -> fileName.contains(token) }) return false
        if (AUXILIARY_HEAD_REGEX.containsMatchIn(lower)) return false
        return true
    }

    private fun parseGgufPath(repoId: String, revision: String, raw: RawRepoFile): ParsedShard {
        val normalizedPath = raw.path.trim()
        val shardMatch = SHARD_SUFFIX_REGEX.find(normalizedPath)
        val (basePath, shardIndex, shardCount) = if (shardMatch != null) {
            val base = normalizedPath.removeRange(shardMatch.range) + ".gguf"
            val idx = shardMatch.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
            val total = shardMatch.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 1
            Triple(base, idx, total)
        } else {
            Triple(normalizedPath, 1, 1)
        }

        val fileName = basePath.substringAfterLast('/')
        val quantization = extractQuantization(fileName)
        val groupKey = basePath.lowercase(Locale.US)
        val item = ModelFileItem(
            id = "$repoId@$revision:$normalizedPath",
            path = normalizedPath,
            revision = revision,
            sizeBytes = raw.sizeBytes.coerceAtLeast(0L),
            sha256 = raw.sha256?.takeIf { it.isNotBlank() },
            quantization = quantization,
            shardIndex = shardIndex,
            shardCount = shardCount,
            format = "gguf",
            groupId = "$repoId@$revision::$groupKey",
        )
        return ParsedShard(
            groupKey = groupKey,
            displayName = fileName,
            quantization = quantization,
            shardIndex = shardIndex,
            shardCount = shardCount,
            item = item,
        )
    }

    private data class ParsedShard(
        val groupKey: String,
        val displayName: String,
        val quantization: String?,
        val shardIndex: Int,
        val shardCount: Int,
        val item: ModelFileItem,
    )

    companion object {
        private const val MAX_PATH_LENGTH = 512

        private val SHARD_SUFFIX_REGEX = Regex("""-(\d{5})-of-(\d{5})\.gguf$""", RegexOption.IGNORE_CASE)

        private val QUANTIZATION_REGEX = Regex(
            "(?:^|[._-])(" +
                "IQ[1-4]_(?:XXS|XS|S|M|NL|BN)" +
                "|Q[2-8]_(?:K_(?:XXS|XS|S|M|L|XL)|K|0|1)" +
                "|TQ[12]_0" +
                "|MXFP4(?:_MOE)?" +
                "|BF16|FP16|F16|F32" +
                ")(?:[._-]|\\.gguf|$)",
            RegexOption.IGNORE_CASE,
        )

        private val AUXILIARY_HEAD_REGEX = Regex(
            """(?:^|[/._-])(mtp|eagle|medusa|dflash)(?:[/._-]|\.gguf|$)""",
            RegexOption.IGNORE_CASE,
        )

        private val EXCLUDED_NAME_TOKENS = listOf(
            "mmproj",
            "projector",
            "vision_proj",
            "lora",
            "adapter",
            "imatrix",
            "control_vector",
            "control-vector",
            "draft_vocab",
            "vocab-only",
            "vocab_only",
        )
    }
}
