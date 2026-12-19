package com.cairn.data.downloads

import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.dao.DownloadDao
import com.cairn.core.database.dao.InstalledModelDao
import com.cairn.core.database.dao.ModelDao
import com.cairn.core.database.entity.DownloadEntity
import com.cairn.core.database.entity.InstalledModelEntity
import com.cairn.core.database.entity.ModelEntity
import com.cairn.core.database.entity.ModelFileEntity
import com.cairn.core.storage.CairnStorageManager
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.EnqueueDownloadRequest
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.repository.DownloadRepository
import com.cairn.domain.repository.LibraryRepository
import com.cairn.domain.repository.ModelCatalogRepository
import com.cairn.domain.repository.SettingsRepository
import java.io.File
import java.util.UUID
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
class LibraryRepositoryImpl @Inject constructor(
    private val installedModelDao: InstalledModelDao,
    private val modelDao: ModelDao,
    private val downloadDao: DownloadDao,
    private val modelCatalogRepository: ModelCatalogRepository,
    private val downloadRepository: DownloadRepository,
    private val settingsRepository: SettingsRepository,
    private val storageManager: CairnStorageManager,
    private val workScheduler: DownloadWorkScheduler,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : LibraryRepository {

    override fun observeInstalledModels(): Flow<List<InstalledModel>> =
        installedModelDao.observeInstalled().map { entities ->
            entities.map { it.toDomainModel(json) }
        }

    override suspend fun setDefaultModel(installedModelId: String): AppResult<Unit> = withContext(ioDispatcher) {
        val target = installedModelDao.getById(installedModelId)
            ?: return@withContext AppResult.Failure(AppError.Unknown("Installed model not found."))
        installedModelDao.setDefaultModel(target.id)
        AppResult.Success(Unit)
    }

    override suspend fun verifyInstalledModel(installedModelId: String): AppResult<InstalledModel> =
        withContext(ioDispatcher) {
            val entity = installedModelDao.getById(installedModelId)
                ?: return@withContext AppResult.Failure(AppError.Unknown("Installed model not found."))
            val domain = entity.toDomainModel(json)
            val shardFiles = domain.shardPaths.map(::File)
            if (shardFiles.isEmpty() || shardFiles.any { !it.exists() || !it.isFile }) {
                installedModelDao.updateVerification(
                    id = entity.id,
                    status = InstalledModelStatus.MISSING_FILES.name,
                    verifiedAt = entity.verifiedAt,
                    sha256Verified = false,
                )
                return@withContext AppResult.Failure(
                    AppError.InvalidModelFile(
                        reason = "One or more model shard files are missing from device storage.",
                        technicalDetail = entity.localPath,
                    ),
                )
            }

            val failureError = checkShardIntegrity(entity, shardFiles)
            val now = System.currentTimeMillis()
            if (failureError != null) {
                val failStatus = InstalledModelStatus.CORRUPT
                installedModelDao.updateVerification(
                    id = entity.id,
                    status = failStatus.name,
                    verifiedAt = entity.verifiedAt,
                    sha256Verified = false,
                )
                return@withContext AppResult.Failure(failureError)
            }

            val hasExpectedHashes = !entity.isLocalImport &&
                expectedShasForGroup(entity).let { shas ->
                    shas.size == shardFiles.size && shas.all { !it.isNullOrBlank() }
                }
            installedModelDao.updateVerification(
                id = entity.id,
                status = InstalledModelStatus.READY.name,
                verifiedAt = now,
                sha256Verified = hasExpectedHashes,
            )
            val refreshed = installedModelDao.getById(entity.id) ?: entity
            AppResult.Success(refreshed.toDomainModel(json))
        }

    override suspend fun deleteInstalledModel(installedModelId: String): AppResult<Unit> = withContext(ioDispatcher) {
        val entity = installedModelDao.getById(installedModelId)
            ?: return@withContext AppResult.Failure(AppError.Unknown("Installed model not found."))
        val paths = entity.toDomainModel(json).shardPaths
        storageManager.deleteManagedFiles(paths)
        installedModelDao.deleteById(entity.id)
        if (!entity.isLocalImport) {
            downloadDao.deleteByGroupId(entity.fileGroupId)
        } else {
            modelDao.getById(entity.modelId)?.let { /* keep or clean up unused synthetic model */ }
        }
        if (entity.isDefault) {
            val remaining = installedModelDao.getAllInstalled()
            remaining.firstOrNull()?.let { next ->
                installedModelDao.setDefaultModel(next.id)
            }
        }
        AppResult.Success(Unit)
    }

    override suspend fun redownloadInstalledModel(installedModelId: String): AppResult<DownloadGroupSummary> =
        withContext(ioDispatcher) {
            val entity = installedModelDao.getById(installedModelId)
                ?: return@withContext AppResult.Failure(AppError.Unknown("Installed model not found."))
            if (entity.isLocalImport) {
                return@withContext AppResult.Failure(
                    AppError.InvalidModelFile("Locally imported GGUF files cannot be re-downloaded from Hugging Face."),
                )
            }

            val cachedFiles = modelDao.getFilesForModel(entity.modelId)
                .filter { it.fileGroupId == entity.fileGroupId }
                .sortedBy { it.shardIndex }

            storageManager.deleteManagedFiles(entity.toDomainModel(json).shardPaths)
            installedModelDao.deleteById(entity.id)
            downloadDao.deleteByGroupId(entity.fileGroupId)

            if (cachedFiles.isNotEmpty()) {
                return@withContext enqueueFromCachedFiles(entity, cachedFiles)
            }

            when (val detailResult = modelCatalogRepository.getModelDetail(entity.repoId, forceRefresh = true)) {
                is AppResult.Failure -> detailResult
                is AppResult.Success -> {
                    val detail = detailResult.data
                    val targetGroup = detail.fileGroups.firstOrNull { it.groupId == entity.fileGroupId }
                        ?: return@withContext AppResult.Failure(
                            AppError.InvalidModelFile("Original file group is no longer listed in the repository."),
                        )
                    downloadRepository.enqueueGroupDownload(
                        EnqueueDownloadRequest(
                            detail = detail,
                            group = targetGroup,
                            licenseAcknowledged = true,
                            lowCompatAcknowledged = true,
                        ),
                    )
                }
            }
        }

    override suspend fun importLocalGguf(
        uriString: String,
        displayName: String?,
        reportedSizeBytes: Long?,
    ): AppResult<InstalledModel> = withContext(ioDispatcher) {
        when (val importResult = storageManager.importLocalGguf(uriString, displayName, reportedSizeBytes)) {
            is AppResult.Failure -> importResult
            is AppResult.Success -> {
                val imported = importResult.data
                val now = System.currentTimeMillis()
                val localId = "local_${UUID.randomUUID()}"
                modelDao.upsert(
                    ModelEntity(
                        id = localId,
                        repoId = "local/$localId",
                        author = "Local file",
                        name = imported.displayName,
                        license = null,
                        gated = false,
                        pipelineTag = "text-generation",
                        architecture = imported.headerInfo.architecture,
                        paramCount = null,
                        contextLength = imported.headerInfo.contextLength,
                        lastSynced = now,
                    ),
                )
                val existing = installedModelDao.getAllInstalled()
                val entity = InstalledModelEntity(
                    id = "inst::$localId",
                    modelId = localId,
                    fileGroupId = localId,
                    localPath = imported.localPath,
                    installedAt = now,
                    verifiedAt = now,
                    status = InstalledModelStatus.READY.name,
                    isDefault = existing.none { it.isDefault },
                    repoId = LOCAL_IMPORT_REPO_ID,
                    displayName = imported.displayName,
                    quantization = imported.quantization,
                    revision = "local",
                    shardCount = 1,
                    shardPathsJson = json.encodeToString(listOf(imported.localPath)),
                    totalSizeBytes = imported.sizeBytes,
                    sha256Verified = false,
                    isLocalImport = true,
                    license = null,
                )
                installedModelDao.upsert(entity)
                AppResult.Success(entity.toDomainModel(json))
            }
        }
    }

    private suspend fun enqueueFromCachedFiles(
        entity: InstalledModelEntity,
        cachedFiles: List<ModelFileEntity>,
    ): AppResult<DownloadGroupSummary> {
        val totalBytes = cachedFiles.sumOf { it.sizeBytes }
        if (!storageManager.hasEnoughSpaceForDownload(totalBytes)) {
            return AppResult.Failure(
                AppError.InsufficientStorage(
                    requiredBytes = storageManager.requiredBytesWithSafetyMargin(totalBytes),
                    availableBytes = storageManager.getFreeStorageBytes(),
                    technicalDetail = "Free storage insufficient to re-download ${entity.displayName}.",
                ),
            )
        }
        val requiresWifi = settingsRepository.observeSettings().first().wifiOnlyDownloads
        val now = System.currentTimeMillis()
        val workName = DownloadForegroundWorker.uniqueWorkName(entity.fileGroupId)
        val entities = cachedFiles.map { file ->
            val downloadId = "${entity.fileGroupId}::${file.shardIndex}"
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
                repoId = entity.repoId,
                fileGroupId = entity.fileGroupId,
                displayName = entity.displayName,
                filePath = file.path,
                revision = file.revision,
                sha256Expected = file.sha256,
                quantization = file.quantization ?: entity.quantization,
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
        downloadDao.upsertAll(entities)
        workScheduler.enqueueGroup(entity.fileGroupId, requiresWifi)
        return AppResult.Success(mapGroupEntitiesToSummary(entities))
    }

    private suspend fun checkShardIntegrity(entity: InstalledModelEntity, shardFiles: List<File>): AppError? {
        val expectedShas = if (entity.isLocalImport) emptyList() else expectedShasForGroup(entity)
        shardFiles.forEachIndexed { index, file ->
            val validHeader = if (index == 0) {
                storageManager.verifyGgufHeader(file) != null
            } else {
                storageManager.hasGgufMagic(file)
            }
            if (!validHeader) {
                return AppError.Corrupt(
                    technicalDetail = "Invalid GGUF header in ${file.name}",
                )
            }
            val expectedSha = expectedShas.getOrNull(index)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            if (expectedSha != null) {
                val actualSha = storageManager.computeSha256(file).lowercase()
                if (actualSha != expectedSha) {
                    return AppError.Corrupt(
                        expectedHash = expectedSha,
                        actualHash = actualSha,
                        technicalDetail = "SHA-256 mismatch for ${file.name}",
                    )
                }
            }
        }
        return null
    }

    private suspend fun expectedShasForGroup(entity: InstalledModelEntity): List<String?> {
        val fromDownloads = downloadDao.getByGroupId(entity.fileGroupId)
            .sortedBy { it.shardIndex }
            .map { it.sha256Expected }
        if (fromDownloads.isNotEmpty()) return fromDownloads
        return modelDao.getFilesForModel(entity.modelId)
            .filter { it.fileGroupId == entity.fileGroupId }
            .sortedBy { it.shardIndex }
            .map { it.sha256 }
    }

    companion object {
        private const val LOCAL_IMPORT_REPO_ID = "local/import"
    }
}
