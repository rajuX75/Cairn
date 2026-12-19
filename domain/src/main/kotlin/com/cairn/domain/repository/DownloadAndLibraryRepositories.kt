package com.cairn.domain.repository

import com.cairn.domain.error.AppResult
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.EnqueueDownloadRequest
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.StorageBreakdown
import kotlinx.coroutines.flow.Flow

interface DownloadRepository {
    fun observeDownloads(): Flow<List<DownloadGroupSummary>>
    suspend fun enqueueGroupDownload(request: EnqueueDownloadRequest): AppResult<DownloadGroupSummary>
    suspend fun pauseGroup(groupId: String): AppResult<Unit>
    suspend fun resumeGroup(groupId: String): AppResult<Unit>
    suspend fun retryGroup(groupId: String): AppResult<Unit>
    suspend fun cancelGroup(groupId: String): AppResult<Unit>
    suspend fun clearTerminalDownloads(): AppResult<Int>
}

interface LibraryRepository {
    fun observeInstalledModels(): Flow<List<InstalledModel>>
    suspend fun setDefaultModel(installedModelId: String): AppResult<Unit>
    suspend fun verifyInstalledModel(installedModelId: String): AppResult<InstalledModel>
    suspend fun deleteInstalledModel(installedModelId: String): AppResult<Unit>
    suspend fun redownloadInstalledModel(installedModelId: String): AppResult<DownloadGroupSummary>
    suspend fun importLocalGguf(
        uriString: String,
        displayName: String? = null,
        reportedSizeBytes: Long? = null,
    ): AppResult<InstalledModel>
}

interface StorageRepository {
    fun observeStorageBreakdown(): Flow<StorageBreakdown>
    suspend fun refreshStorageBreakdown(): AppResult<StorageBreakdown>
    suspend fun cleanOrphanedPartFiles(): AppResult<Long>
    suspend fun clearDownloadCache(): AppResult<Long>
}
