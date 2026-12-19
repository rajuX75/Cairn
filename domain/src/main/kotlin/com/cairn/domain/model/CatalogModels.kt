package com.cairn.domain.model

import kotlinx.serialization.Serializable

/**
 * Redacted wrapper for passing a user-supplied Hugging Face token across domain boundaries
 * without ever exposing its raw value in logs, exceptions, or string interpolation.
 */
class SensitiveToken(private val raw: String) {
    fun value(): String = raw

    override fun toString(): String = "<redacted>"

    override fun equals(other: Any?): Boolean = other is SensitiveToken && other.raw == raw

    override fun hashCode(): Int = raw.hashCode()
}

@Serializable
enum class ModelSort(val apiParam: String, val apiDirection: String) {
    TRENDING(apiParam = "trendingScore", apiDirection = "-1"),
    DOWNLOADS(apiParam = "downloads", apiDirection = "-1"),
    LIKES(apiParam = "likes", apiDirection = "-1"),
    RECENT(apiParam = "lastModified", apiDirection = "-1"),
}

@Serializable
enum class ParameterSizeFilter {
    ANY,
    UNDER_2B,
    FROM_2B_TO_4B,
    FROM_4B_TO_8B,
    OVER_8B,
}

@Serializable
enum class CompatibilityFilter {
    ALL,
    COMPATIBLE_ONLY,
    EXCELLENT_OR_GOOD,
}

data class ModelSearchQuery(
    val search: String = "",
    val sort: ModelSort = ModelSort.DOWNLOADS,
    val parameterSize: ParameterSizeFilter = ParameterSizeFilter.ANY,
    val compatibility: CompatibilityFilter = CompatibilityFilter.ALL,
    val limit: Int = 25,
    val cursorUrl: String? = null,
)

@Serializable
data class GgufHeaderInfo(
    val formatVersion: Int,
    val architecture: String? = null,
    val contextLength: Int? = null,
    val blockCount: Int? = null,
    val headCount: Int? = null,
    val headCountKv: Int? = null,
    val embeddingLength: Int? = null,
    val fileType: Int? = null,
    val chatTemplate: String? = null,
)

@Serializable
data class ModelFileItem(
    val id: String,
    val path: String,
    val revision: String,
    val sizeBytes: Long,
    val sha256: String?,
    val quantization: String?,
    val shardIndex: Int,
    val shardCount: Int,
    val format: String = "gguf",
    val groupId: String,
)

@Serializable
data class CompatibilityAssessment(
    val label: CompatibilityLabel,
    val estimatedRamBytes: Long,
    val estimatedKvCacheBytes: Long,
    val requiredStorageBytes: Long,
    val targetContextLength: Int,
    val reasons: List<String>,
    val warnings: List<String> = emptyList(),
    val isEstimate: Boolean = true,
)

@Serializable
data class GgufFileGroup(
    val groupId: String,
    val displayName: String,
    val quantization: String?,
    val totalSizeBytes: Long,
    val shardCount: Int,
    val isComplete: Boolean,
    val files: List<ModelFileItem>,
    val compatibility: CompatibilityAssessment? = null,
    val headerInfo: GgufHeaderInfo? = null,
    val isRecommended: Boolean = false,
)

@Serializable
enum class LicenseCategory {
    PERMISSIVE,
    RESTRICTED_COMMUNITY,
    NON_COMMERCIAL,
    UNKNOWN,
}

@Serializable
data class LicenseNotice(
    val identifier: String?,
    val displayName: String,
    val category: LicenseCategory,
    val summary: String,
)

@Serializable
data class ModelSummary(
    val repoId: String,
    val author: String,
    val name: String,
    val downloads: Long,
    val likes: Long,
    val lastModified: String?,
    val gated: Boolean,
    val license: String?,
    val pipelineTag: String?,
    val tags: List<String>,
    val estimatedParamCount: Long?,
    val bestCompatibility: CompatibilityLabel? = null,
    val recommendedQuantization: String? = null,
    val recommendedSizeBytes: Long? = null,
)

data class PagedModels(
    val items: List<ModelSummary>,
    val nextCursorUrl: String?,
    val fromCache: Boolean,
    val syncedAtMillis: Long?,
)

sealed interface SanitizedMarkdownBlock {
    data class Heading(val level: Int, val text: String) : SanitizedMarkdownBlock
    data class Paragraph(val text: String) : SanitizedMarkdownBlock
    data class BulletItem(val text: String) : SanitizedMarkdownBlock
    data class CodeBlock(val language: String?, val code: String) : SanitizedMarkdownBlock
    data class Quote(val text: String) : SanitizedMarkdownBlock
    data object Divider : SanitizedMarkdownBlock
}

data class ModelDetail(
    val summary: ModelSummary,
    val defaultRevision: String,
    val architecture: String?,
    val contextLength: Int?,
    val licenseNotice: LicenseNotice,
    val fileGroups: List<GgufFileGroup>,
    val excludedFileCount: Int,
    val recommendedGroupId: String?,
    val readmeBlocks: List<SanitizedMarkdownBlock>,
    val readmeTruncated: Boolean,
    val gatedAccessRequired: Boolean,
    val fromCache: Boolean,
    val syncedAtMillis: Long?,
)

@Serializable
data class TokenStatus(val isConfigured: Boolean, val username: String? = null, val verifiedAtMillis: Long? = null)
