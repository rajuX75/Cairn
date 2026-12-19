package com.cairn.core.network.hub

import com.cairn.core.common.Redacted
import com.cairn.core.network.dto.HubModelSummaryDto
import com.cairn.core.network.dto.HubTreeEntryDto
import com.cairn.core.network.dto.HubWhoAmIDto
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ModelSort

data class HubPageResponse(val models: List<HubModelSummaryDto>, val nextCursorUrl: String?, val etag: String?)

data class HubModelDetailResponse(val model: HubModelSummaryDto?, val etag: String?, val notModified: Boolean = false)

data class HubFileDownloadOutcome(
    val totalBytes: Long,
    val resumedFromOffset: Boolean,
    val rangeSupported: Boolean,
    val etag: String?,
)

interface HubDownloadWriter {
    suspend fun prepare(append: Boolean, expectedTotalBytes: Long, etag: String?, rangeSupported: Boolean)
    suspend fun writeChunk(buffer: ByteArray, length: Int)
}

interface HubApi {
    suspend fun searchGgufModels(
        search: String,
        sort: ModelSort,
        limit: Int,
        cursorUrl: String? = null,
    ): AppResult<HubPageResponse>

    suspend fun getModelDetail(repoId: String, ifNoneMatch: String? = null): AppResult<HubModelDetailResponse>

    suspend fun getRepoTree(repoId: String, revision: String): AppResult<List<HubTreeEntryDto>>

    suspend fun getReadmeMarkdown(repoId: String, revision: String): AppResult<String?>

    suspend fun fetchGgufHeaderRange(
        repoId: String,
        revision: String,
        filePath: String,
        maxBytes: Int = DEFAULT_GGUF_HEADER_RANGE_BYTES,
    ): AppResult<ByteArray>

    suspend fun downloadFile(
        repoId: String,
        revision: String,
        filePath: String,
        rangeStartBytes: Long,
        ifMatchEtag: String?,
        writer: HubDownloadWriter,
    ): AppResult<HubFileDownloadOutcome>

    suspend fun whoAmI(token: Redacted<String>): AppResult<HubWhoAmIDto>

    companion object {
        const val DEFAULT_GGUF_HEADER_RANGE_BYTES = 65_536
    }
}
