package com.cairn.data.downloads

import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.dao.DownloadDao
import com.cairn.core.database.dao.InstalledModelDao
import com.cairn.core.database.entity.DownloadEntity
import com.cairn.core.database.entity.InstalledModelEntity
import com.cairn.core.storage.CairnStorageManager
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.StorageBreakdown
import com.cairn.domain.model.StorageModelEntry
import com.cairn.domain.repository.StorageRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

@Singleton
class StorageRepositoryImpl @Inject constructor(
    private val installedModelDao: InstalledModelDao,
    private val downloadDao: DownloadDao,
    private val storageManager: CairnStorageManager,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : StorageRepository {

    private val refreshTick = MutableStateFlow(0L)

    override fun observeStorageBreakdown(): Flow<StorageBreakdown> = combine(
        installedModelDao.observeInstalled(),
        downloadDao.observeAll(),
        refreshTick,
    ) { installed, downloads, _ ->
        computeBreakdown(installed, downloads)
    }.flowOn(ioDispatcher)

    override suspend fun refreshStorageBreakdown(): AppResult<StorageBreakdown> = withContext(ioDispatcher) {
        val installed = installedModelDao.getAllInstalled()
        val downloads = downloadDao.getAll()
        refreshTick.value += 1L
        AppResult.Success(computeBreakdown(installed, downloads))
    }

    override suspend fun cleanOrphanedPartFiles(): AppResult<Long> = withContext(ioDispatcher) {
        val downloads = downloadDao.getAll()
        val activeKnownPaths = activeKnownTempPaths(downloads)
        val orphans = storageManager.scanOrphanedPartFiles(activeKnownPaths)
        val reclaimed = storageManager.deleteManagedFiles(orphans.map { it.absolutePath })
        refreshTick.value += 1L
        AppResult.Success(reclaimed)
    }

    override suspend fun clearDownloadCache(): AppResult<Long> = withContext(ioDispatcher) {
        val downloads = downloadDao.getAll()
        val activeKnownPaths = downloads
            .filter { entity ->
                val state = runCatching { DownloadState.valueOf(entity.state) }.getOrNull()
                state == DownloadState.DOWNLOADING ||
                    state == DownloadState.PREPARING ||
                    state == DownloadState.VERIFYING ||
                    state == DownloadState.QUEUED ||
                    state == DownloadState.PAUSED
            }
            .mapNotNull { it.tempPath }
            .toSet()

        val staleParts = storageManager.scanOrphanedPartFiles(activeKnownPaths)
        val reclaimed = storageManager.deleteManagedFiles(staleParts.map { it.absolutePath })
        downloadDao.deleteTerminal()
        refreshTick.value += 1L
        AppResult.Success(reclaimed)
    }

    private fun computeBreakdown(
        installed: List<InstalledModelEntity>,
        downloads: List<DownloadEntity>,
    ): StorageBreakdown {
        val modelEntries = installed.map { entity ->
            val domain = entity.toDomainModel(json)
            val diskBytes = domain.shardPaths.sumOf { storageManager.fileSizeBytes(it) }
            val effectiveSize = if (diskBytes > 0L) diskBytes else entity.totalSizeBytes
            StorageModelEntry(
                installedModelId = entity.id,
                displayName = domain.displayName,
                quantization = entity.quantization,
                sizeBytes = effectiveSize,
                isLocalImport = entity.isLocalImport,
            )
        }
        val activePaths = activeKnownTempPaths(downloads)
        val activeCacheBytes = activePaths.sumOf { storageManager.fileSizeBytes(it) }
        val orphans = storageManager.scanOrphanedPartFiles(activePaths)
        val orphanBytes = orphans.sumOf { it.length().coerceAtLeast(0L) }

        return StorageBreakdown(
            totalDeviceBytes = storageManager.getTotalStorageBytes(),
            freeDeviceBytes = storageManager.getFreeStorageBytes(),
            installedModelsBytes = modelEntries.sumOf { it.sizeBytes },
            activeDownloadCacheBytes = activeCacheBytes,
            orphanedPartBytes = orphanBytes,
            orphanedPartFilesCount = orphans.size,
            installedModels = modelEntries,
        )
    }

    private fun activeKnownTempPaths(downloads: List<DownloadEntity>): Set<String> = downloads
        .filter { entity ->
            val state = runCatching { DownloadState.valueOf(entity.state) }.getOrNull()
            state != null && (state.isActive || state == DownloadState.PAUSED)
        }
        .mapNotNull { it.tempPath }
        .toSet()
}
