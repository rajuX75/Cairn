package com.cairn.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class DownloadState {
    QUEUED,
    PREPARING,
    DOWNLOADING,
    PAUSED,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELLED,
    ;

    val isActive: Boolean
        get() = this == QUEUED || this == PREPARING || this == DOWNLOADING || this == VERIFYING

    val isResumableState: Boolean
        get() = this == PAUSED || this == FAILED

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED
}

@Serializable
data class DownloadTask(
    val id: String,
    val modelFileId: String,
    val repoId: String,
    val groupId: String,
    val displayName: String,
    val filePath: String,
    val revision: String,
    val quantization: String? = null,
    val shardIndex: Int = 1,
    val shardCount: Int = 1,
    val state: DownloadState,
    val bytesDownloaded: Long,
    val bytesTotal: Long,
    val speedBytesPerSec: Long = 0L,
    val rangeSupported: Boolean = true,
    val requiresWifi: Boolean = true,
    val retryCount: Int = 0,
    val sha256Expected: String? = null,
    val tempPath: String? = null,
    val errorCode: String? = null,
    val errorDetail: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
) {
    val progressFraction: Float
        get() = if (bytesTotal > 0L) {
            (bytesDownloaded.toDouble() / bytesTotal.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

    val etaSeconds: Long?
        get() = if (state == DownloadState.DOWNLOADING && speedBytesPerSec > 0L && bytesTotal > bytesDownloaded) {
            ((bytesTotal - bytesDownloaded) / speedBytesPerSec).coerceAtLeast(1L)
        } else {
            null
        }
}

data class DownloadGroupSummary(
    val groupId: String,
    val repoId: String,
    val displayName: String,
    val quantization: String?,
    val revision: String,
    val shardCount: Int,
    val completedShards: Int,
    val aggregateState: DownloadState,
    val bytesDownloaded: Long,
    val bytesTotal: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long?,
    val allRangeSupported: Boolean,
    val requiresWifi: Boolean,
    val errorCode: String?,
    val errorDetail: String?,
    val tasks: List<DownloadTask>,
    val updatedAtMillis: Long,
) {
    val progressFraction: Float
        get() = if (bytesTotal > 0L) {
            (bytesDownloaded.toDouble() / bytesTotal.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
}

@Serializable
enum class InstalledModelStatus {
    READY,
    NEEDS_VERIFICATION,
    CORRUPT,
    MISSING_FILES,
}

@Serializable
data class InstalledModel(
    val id: String,
    val modelId: String,
    val repoId: String,
    val fileGroupId: String,
    val displayName: String,
    val quantization: String? = null,
    val revision: String? = null,
    val localPath: String,
    val shardPaths: List<String> = emptyList(),
    val shardCount: Int = 1,
    val totalSizeBytes: Long,
    val installedAtMillis: Long,
    val verifiedAtMillis: Long? = null,
    val status: InstalledModelStatus,
    val isDefault: Boolean = false,
    val sha256Verified: Boolean = false,
    val isLocalImport: Boolean = false,
    val license: String? = null,
    val inferenceConfig: ModelInferenceConfig? = null,
)

data class StorageModelEntry(
    val installedModelId: String,
    val displayName: String,
    val quantization: String?,
    val sizeBytes: Long,
    val isLocalImport: Boolean,
)

data class StorageBreakdown(
    val totalDeviceBytes: Long,
    val freeDeviceBytes: Long,
    val installedModelsBytes: Long,
    val activeDownloadCacheBytes: Long,
    val orphanedPartBytes: Long,
    val orphanedPartFilesCount: Int,
    val installedModels: List<StorageModelEntry>,
)

data class EnqueueDownloadRequest(
    val detail: ModelDetail,
    val group: GgufFileGroup,
    val wifiOnlyOverride: Boolean? = null,
    val licenseAcknowledged: Boolean = false,
    val lowCompatAcknowledged: Boolean = false,
)
