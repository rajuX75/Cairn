package com.cairn.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

@Serializable
data class HubModelSummaryDto(
    val id: String? = null,
    val modelId: String? = null,
    val author: String? = null,
    val sha: String? = null,
    val downloads: Long = 0L,
    val likes: Long = 0L,
    val lastModified: String? = null,
    val gated: JsonElement? = null,
    @SerialName("pipeline_tag") val pipelineTag: String? = null,
    val tags: List<String> = emptyList(),
    val gguf: JsonObject? = null,
    val safetensors: JsonObject? = null,
    val cardData: JsonObject? = null,
    val siblings: List<HubSiblingDto> = emptyList(),
) {
    val resolvedRepoId: String
        get() = (id ?: modelId).orEmpty().trim()

    val isGated: Boolean
        get() {
            val primitive = gated as? JsonPrimitive ?: return false
            val boolVal = primitive.booleanOrNull
            if (boolVal != null) return boolVal
            val strVal = primitive.contentOrNull?.lowercase() ?: return false
            return strVal == "auto" || strVal == "manual" || strVal == "true"
        }

    val declaredLicense: String?
        get() {
            val fromCard = (cardData?.get("license") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            if (fromCard != null) return fromCard
            return tags.firstOrNull { it.startsWith("license:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.takeIf { it.isNotBlank() }
        }

    val ggufArchitecture: String?
        get() = (gguf?.get("architecture") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    val ggufContextLength: Int?
        get() = (gguf?.get("context_length") as? JsonPrimitive)?.intOrNull

    val ggufTotalParams: Long?
        get() = (gguf?.get("total") as? JsonPrimitive)?.longOrNull
            ?: (safetensors?.get("total") as? JsonPrimitive)?.longOrNull
}

@Serializable
data class HubSiblingDto(val rfilename: String? = null, val size: Long? = null, val lfs: HubLfsDto? = null)

@Serializable
data class HubTreeEntryDto(
    val type: String? = null,
    val path: String? = null,
    val size: Long? = null,
    val oid: String? = null,
    val lfs: HubLfsDto? = null,
) {
    val effectiveSize: Long
        get() = lfs?.size ?: size ?: 0L

    val effectiveSha256: String?
        get() = lfs?.oid ?: lfs?.sha256
}

@Serializable
data class HubLfsDto(val oid: String? = null, val sha256: String? = null, val size: Long? = null)

@Serializable
data class HubWhoAmIDto(val name: String? = null, val fullname: String? = null)
