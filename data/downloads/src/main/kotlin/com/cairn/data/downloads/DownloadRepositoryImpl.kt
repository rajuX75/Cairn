package com.cairn.data.downloads

import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.dao.DownloadDao
import com.cairn.core.database.dao.InstalledModelDao
import com.cairn.core.database.dao.ModelDao
import com.cairn.core.database.entity.DownloadEntity
import com.cairn.core.database.entity.ModelEntity
import com.cairn.core.database.entity.ModelFileEntity
import com.cairn.core.storage.CairnStorageManager
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.EnqueueDownloadRequest
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.repository.DownloadRepository
import com.cairn.domain.repository.SettingsRepository
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
class DownloadRepositoryImpl @Inject constructor(
    private val downloadDao: DownloadDao,
    private val installedModelDao: InstalledModelDao,
    private val modelDao: ModelDao,
    private val settingsRepository: SettingsRepository,
    private val storageManager: CairnStorageManager,
    private val workScheduler: DownloadWorkScheduler,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : DownloadRepository {

    override fun observeDownloads(): Flow<List<DownloadGroupSummary>> =
        downloadDao.observeAll().map { entities -> entities.toGroupSummaries() }

    override suspend fun enqueueGroupDownload(request: EnqueueDownloadRequest): AppResult<DownloadGroupSummary> =
        withContext(ioDispatcher) {
            val validationError = validateEnqueueRequest(request)
            if (validationError != null) {
                return@withContext AppResult.Failure(validationError)
            }

            val group = request.group
            val existingTasks = downloadDao.getByGroupId(group.groupId)
            val duplicateError = checkDuplicates(group.groupId, group.displayName, existingTasks)
            if (duplicateError != null) {
                return@withContext AppResult.Failure(duplicateError)
            }

            if (!storageManager.hasEnoughSpaceForDownload(group.totalSizeBytes)) {
                return@withContext AppResult.Failure(
                    AppError.InsufficientStorage(
                        requiredBytes = storageManager.requiredBytesWithSafetyMargin(group.totalSizeBytes),
                        availableBytes = storageManager.getFreeStorageBytes(),
                        technicalDetail = "Free storage insufficient for ${group.displayName} (1.1x safety margin).",
                    ),
                )
            }

            if (existingTasks.isNotEmpty()) {
                cleanupPreviousTerminalGroup(existingTasks, group.groupId)
            }

            val requiresWifi = request.wifiOnlyOverride
                ?: settingsRepository.observeSettings().first().wifiOnlyDownloads
            val entities = persistCatalogAndCreateDownloads(request, requiresWifi)
            workScheduler.enqueueGroup(group.groupId, requiresWifi)
            AppResult.Success(mapGroupEntitiesToSummary(entities))
        }

    override suspend fun pauseGroup(groupId: String): AppResult<Unit> = withContext(ioDispatcher) {
        val shards = downloadDao.getByGroupId(groupId)
        if (shards.isEmpty()) {
            return@withContext AppResult.Failure(AppError.Unknown("Download group not found."))
        }
        val now = System.currentTimeMillis()
        shards.forEach { shard ->
            val currentState = runCatching { DownloadState.valueOf(shard.state) }.getOrNull()
            if (currentState != null && currentState.isActive) {
                val persistedLength = shard.tempPath?.let { path ->
                    val file = File(path)
                    if (file.exists() && file.isFile) file.length().coerceAtLeast(0L) else shard.bytesDownloaded
                } ?: shard.bytesDownloaded
                downloadDao.updateProgress(
                    id = shard.id,
                    state = DownloadState.PAUSED.name,
                    bytesDownloaded = persistedLength,
                    bytesTotal = shard.bytesTotal,
                    etag = shard.etag,
                    tempPath = shard.tempPath,
                    speedBps = 0L,
                    rangeSupported = shard.rangeSupported,
                    errorCode = null,
                    errorDetail = null,
                    updatedAt = now,
                )
            }
        }
        workScheduler.cancelGroup(groupId)
        AppResult.Success(Unit)
    }

    override suspend fun resumeGroup(groupId: String): AppResult<Unit> = withContext(ioDispatcher) {
        val shards = downloadDao.getByGroupId(groupId)
        if (shards.isEmpty()) {
            return@withContext AppResult.Failure(AppError.Unknown("Download group not found."))
        }
        val pendingShards = shards.filter { it.state != DownloadState.COMPLETED.name }
        if (pendingShards.isEmpty()) {
            return@withContext AppResult.Success(Unit)
        }

        val totalRemainingBytes = pendingShards.sumOf { shard ->
            val onDisk = shard.tempPath?.let { storageManager.fileSizeBytes(it) } ?: 0L
            (shard.bytesTotal - onDisk).coerceAtLeast(0L)
        }
        if (!storageManager.hasEnoughSpaceForDownload(totalRemainingBytes, alreadyDownloadedBytes = 0L)) {
            return@withContext AppResult.Failure(
                AppError.InsufficientStorage(
                    requiredBytes = storageManager.requiredBytesWithSafetyMargin(totalRemainingBytes),
                    availableBytes = storageManager.getFreeStorageBytes(),
                    technicalDetail = "Free storage insufficient to resume download.",
                ),
            )
        }

        val requiresWifi = settingsRepository.observeSettings().first().wifiOnlyDownloads
        val now = System.currentTimeMillis()
        val updated = shards.map { shard ->
            if (shard.state == DownloadState.COMPLETED.name) {
                shard
            } else {
                val partPath = shard.tempPath ?: storageManager.partFileForDownload(shard.id).absolutePath
                val onDisk = storageManager.fileSizeBytes(partPath)
                shard.copy(
                    state = DownloadState.QUEUED.name,
                    bytesDownloaded = onDisk,
                    tempPath = partPath,
                    speedBps = 0L,
                    requiresWifi = requiresWifi,
                    errorCode = null,
                    errorDetail = null,
                    updatedAt = now,
                )
            }
        }
        downloadDao.upsertAll(updated)
        workScheduler.enqueueGroup(groupId, requiresWifi)
        AppResult.Success(Unit)
    }

    override suspend fun retryGroup(groupId: String): AppResult<Unit> = resumeGroup(groupId)

    override suspend fun cancelGroup(groupId: String): AppResult<Unit> = withContext(ioDispatcher) {
        val shards = downloadDao.getByGroupId(groupId)
        if (shards.isEmpty()) {
            return@withContext AppResult.Failure(AppError.Unknown("Download group not found."))
        }
        val now = System.currentTimeMillis()
        shards.forEach { shard ->
            if (shard.state != DownloadState.COMPLETED.name) {
                downloadDao.updateProgress(
                    id = shard.id,
                    state = DownloadState.CANCELLED.name,
                    bytesDownloaded = 0L,
                    bytesTotal = shard.bytesTotal,
                    etag = shard.etag,
                    tempPath = null,
                    speedBps = 0L,
                    rangeSupported = shard.rangeSupported,
                    errorCode = null,
                    errorDetail = null,
                    updatedAt = now,
                )
            }
        }
        workScheduler.cancelGroup(groupId)
        val nonCompleted = shards.filter { it.state != DownloadState.COMPLETED.name }
        val partPaths = nonCompleted.mapNotNull { it.tempPath } +
            nonCompleted.map { storageManager.partFileForDownload(it.id).absolutePath }
        storageManager.deleteManagedFiles(partPaths.distinct())
        AppResult.Success(Unit)
    }

    override suspend fun clearTerminalDownloads(): AppResult<Int> = withContext(ioDispatcher) {
        val all = downloadDao.getAll()
        val terminal = all.filter { entity ->
            entity.state == DownloadState.COMPLETED.name ||
                entity.state == DownloadState.FAILED.name ||
                entity.state == DownloadState.CANCELLED.name
        }
        val partCleanupPaths = terminal
            .filter { it.state != DownloadState.COMPLETED.name }
            .mapNotNull { it.tempPath }
            .filter { it.endsWith(".part") }
        storageManager.deleteManagedFiles(partCleanupPaths)
        downloadDao.deleteTerminal()
        AppResult.Success(terminal.size)
    }

    private fun validateEnqueueRequest(request: EnqueueDownloadRequest): AppError? {
        val group = request.group
        return when {
            group.files.isEmpty() || !group.isComplete -> AppError.InvalidModelFile(
                reason = "File group is incomplete or missing GGUF shards.",
                technicalDetail = group.displayName,
            )
            group.compatibility?.label == CompatibilityLabel.UNSUPPORTED -> AppError.UnsupportedArchitecture(
                architecture = request.detail.architecture ?: "arm64-v8a",
                technicalDetail = group.compatibility?.reasons?.firstOrNull(),
            )
            else -> null
        }
    }

    private suspend fun checkDuplicates(
        groupId: String,
        displayName: String,
        existingTasks: List<DownloadEntity>,
    ): AppError? {
        val hasActiveOrPaused = existingTasks.any { entity ->
            val state = runCatching { DownloadState.valueOf(entity.state) }.getOrNull()
            state != null && (state.isActive || state == DownloadState.PAUSED)
        }
        if (hasActiveOrPaused) {
            return AppError.DuplicateDownload(displayName)
        }
        val installed = installedModelDao.getByGroupId(groupId)
        if (installed != null && installed.status == InstalledModelStatus.READY.name) {
            return AppError.DuplicateDownload(displayName)
        }
        return null
    }

    private suspend fun cleanupPreviousTerminalGroup(existingTasks: List<DownloadEntity>, groupId: String) {
        val pathsToDelete = existingTasks
            .filter { it.state != DownloadState.COMPLETED.name }
            .mapNotNull { it.tempPath }
            .filter { it.endsWith(".part") }
        storageManager.deleteManagedFiles(pathsToDelete)
        downloadDao.deleteByGroupId(groupId)
    }

    private suspend fun persistCatalogAndCreateDownloads(
        request: EnqueueDownloadRequest,
        requiresWifi: Boolean,
    ): List<DownloadEntity> {
        val detail = request.detail
        val group = request.group
        val now = System.currentTimeMillis()
        val existingModel = modelDao.getByRepoId(detail.summary.repoId)
        val modelEntity = existingModel ?: ModelEntity(
            id = detail.summary.repoId,
            repoId = detail.summary.repoId,
            author = detail.summary.author,
            name = detail.summary.name,
            license = detail.summary.license,
            gated = detail.summary.gated,
            pipelineTag = detail.summary.pipelineTag,
            architecture = detail.architecture,
            paramCount = detail.summary.estimatedParamCount,
            contextLength = detail.contextLength,
            lastSynced = detail.syncedAtMillis ?: now,
            downloads = detail.summary.downloads,
            likes = detail.summary.likes,
            tagsJson = json.encodeToString(detail.summary.tags),
            readmeMarkdown = null,
            defaultRevision = detail.defaultRevision,
            etag = null,
            lastModified = detail.summary.lastModified,
        )
        modelDao.upsert(modelEntity)

        val fileEntities = group.files.map { file ->
            ModelFileEntity(
                id = file.id,
                modelId = modelEntity.id,
                revision = file.revision,
                path = file.path,
                sizeBytes = file.sizeBytes,
                sha256 = file.sha256,
                quantization = file.quantization,
                shardIndex = file.shardIndex,
                shardCount = file.shardCount,
                format = file.format,
                compatLabel = group.compatibility?.label?.name,
                fileGroupId = group.groupId,
                compatReason = group.compatibility?.reasons?.firstOrNull(),
            )
        }
        modelDao.upsertFiles(fileEntities)

        val workName = DownloadForegroundWorker.uniqueWorkName(group.groupId)
        val downloadEntities = group.files.sortedBy { it.shardIndex }.map { file ->
            val downloadId = "${group.groupId}::${file.shardIndex}"
            DownloadEntity(
                id = downloadId,
                modelFileId = file.id,
                state = DownloadState.QUEUED.name,
                bytesDownloaded = 0L,
                bytesTotal = file.sizeBytes,
                etag = null,
                tempPath = storageManager.partFileForDownload(downloadId).absolutePath,
                errorCode = null,
                createdAt = now,
                updatedAt = now,
                repoId = detail.summary.repoId,
                fileGroupId = group.groupId,
                displayName = group.displayName,
                filePath = file.path,
                revision = file.revision,
                sha256Expected = file.sha256,
                quantization = file.quantization,
                shardIndex = file.shardIndex,
                shardCount = file.shardCount,
                speedBps = 0L,
                rangeSupported = true,
                requiresWifi = requiresWifi,
                retryCount = 0,
                errorDetail = null,
                workId = workName,
            )
        }
        downloadDao.upsertAll(downloadEntities)
        return downloadEntities
    }
}
