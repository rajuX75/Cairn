package com.cairn.data.downloads

import android.os.SystemClock
import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.dao.DownloadDao
import com.cairn.core.database.dao.InstalledModelDao
import com.cairn.core.database.dao.ModelDao
import com.cairn.core.database.entity.DownloadEntity
import com.cairn.core.database.entity.InstalledModelEntity
import com.cairn.core.network.hub.HubApi
import com.cairn.core.network.hub.HubDownloadWriter
import com.cairn.core.storage.CairnStorageManager
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.InstalledModelStatus
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class GroupExecutionOutcome {
    COMPLETED,
    STOPPED_PAUSED_OR_CANCELLED,
    RETRY_LATER,
    FAILED,
}

interface DownloadTransferNotifier {
    suspend fun onPreparing(displayTitle: String)
    suspend fun onProgress(displayTitle: String, downloadedBytes: Long, totalBytes: Long, progressPercent: Int)
    suspend fun onVerifying(displayTitle: String)
}

@Singleton
class DownloadExecutionEngine @Inject constructor(
    private val downloadDao: DownloadDao,
    private val installedModelDao: InstalledModelDao,
    private val modelDao: ModelDao,
    private val hubApi: HubApi,
    private val storageManager: CairnStorageManager,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {

    suspend fun executeGroup(
        groupId: String,
        runAttemptCount: Int = 0,
        shouldStop: () -> Boolean = { false },
        notifier: DownloadTransferNotifier? = null,
    ): GroupExecutionOutcome = withContext(ioDispatcher) {
        val tasks = downloadDao.getByGroupId(groupId)
        if (tasks.isEmpty()) return@withContext GroupExecutionOutcome.COMPLETED

        val displayTitle = tasks.first().displayName.ifBlank { tasks.first().repoId }
        notifier?.onPreparing(displayTitle)

        val outcome = executeShardSequence(
            groupId = groupId,
            orderedTasks = tasks.sortedBy { it.shardIndex },
            displayTitle = displayTitle,
            runAttemptCount = runAttemptCount,
            shouldStop = shouldStop,
            notifier = notifier,
        )
        if (outcome == GroupExecutionOutcome.COMPLETED) {
            finalizeInstalledGroupIfComplete(groupId)
        }
        outcome
    }

    private suspend fun executeShardSequence(
        groupId: String,
        orderedTasks: List<DownloadEntity>,
        displayTitle: String,
        runAttemptCount: Int,
        shouldStop: () -> Boolean,
        notifier: DownloadTransferNotifier?,
    ): GroupExecutionOutcome {
        for (task in orderedTasks) {
            val stopOrOutcome = executeNextPendingShard(
                groupId = groupId,
                task = task,
                displayTitle = displayTitle,
                runAttemptCount = runAttemptCount,
                shouldStop = shouldStop,
                notifier = notifier,
            )
            if (stopOrOutcome != null) return stopOrOutcome
        }
        return GroupExecutionOutcome.COMPLETED
    }

    private suspend fun executeNextPendingShard(
        groupId: String,
        task: DownloadEntity,
        displayTitle: String,
        runAttemptCount: Int,
        shouldStop: () -> Boolean,
        notifier: DownloadTransferNotifier?,
    ): GroupExecutionOutcome? {
        if (shouldStop()) return handleWorkerStopped(downloadDao.getByGroupId(groupId))
        val latest = downloadDao.getById(task.id) ?: return null
        if (latest.state == DownloadState.COMPLETED.name) return null
        if (latest.state == DownloadState.PAUSED.name || latest.state == DownloadState.CANCELLED.name) {
            return GroupExecutionOutcome.STOPPED_PAUSED_OR_CANCELLED
        }

        val stepOutcome = processSingleShard(
            initialTask = latest,
            allShards = downloadDao.getByGroupId(groupId),
            displayTitle = displayTitle,
            runAttemptCount = runAttemptCount,
            notifier = notifier,
        )
        return when (stepOutcome) {
            ShardStepOutcome.COMPLETED -> null
            ShardStepOutcome.STOPPED_OR_PAUSED -> handleWorkerStopped(downloadDao.getByGroupId(groupId))
            ShardStepOutcome.RETRYABLE_FAILURE -> GroupExecutionOutcome.RETRY_LATER
            ShardStepOutcome.PERMANENT_FAILURE -> GroupExecutionOutcome.FAILED
        }
    }

    private suspend fun processSingleShard(
        initialTask: DownloadEntity,
        allShards: List<DownloadEntity>,
        displayTitle: String,
        runAttemptCount: Int,
        notifier: DownloadTransferNotifier?,
    ): ShardStepOutcome {
        val partFile = initialTask.tempPath?.takeIf { it.isNotBlank() }?.let(::File)
            ?: storageManager.partFileForDownload(initialTask.id)
        partFile.parentFile?.mkdirs()

        val existingBytes = if (partFile.exists() && partFile.isFile) partFile.length().coerceAtLeast(0L) else 0L
        if (!storageManager.hasEnoughSpaceForDownload(initialTask.bytesTotal, existingBytes)) {
            val needed = storageManager.requiredBytesWithSafetyMargin(initialTask.bytesTotal, existingBytes)
            markTaskFailed(
                task = initialTask,
                error = AppError.InsufficientStorage(
                    requiredBytes = needed,
                    availableBytes = storageManager.getFreeStorageBytes(),
                ),
                bytesDownloaded = existingBytes,
                tempPath = partFile.absolutePath,
            )
            return ShardStepOutcome.PERMANENT_FAILURE
        }

        updateState(initialTask, DownloadState.PREPARING, existingBytes, partFile.absolutePath, speedBps = 0L)
        return runTransferAndVerify(
            initialTask = initialTask,
            allShards = allShards,
            partFile = partFile,
            existingBytes = existingBytes,
            displayTitle = displayTitle,
            runAttemptCount = runAttemptCount,
            notifier = notifier,
        )
    }

    private suspend fun runTransferAndVerify(
        initialTask: DownloadEntity,
        allShards: List<DownloadEntity>,
        partFile: File,
        existingBytes: Long,
        displayTitle: String,
        runAttemptCount: Int,
        notifier: DownloadTransferNotifier?,
    ): ShardStepOutcome {
        val state = ShardStreamState(
            currentDownloaded = existingBytes,
            currentTotal = initialTask.bytesTotal,
            currentEtag = initialTask.etag,
            currentRangeSupported = initialTask.rangeSupported,
        )
        val writer = createStreamWriter(initialTask, allShards, partFile, displayTitle, state, notifier)

        val transferResult = try {
            hubApi.downloadFile(
                repoId = initialTask.repoId,
                revision = initialTask.revision,
                filePath = initialTask.filePath,
                rangeStartBytes = existingBytes,
                ifMatchEtag = initialTask.etag,
                writer = writer,
            )
        } catch (ce: CancellationException) {
            preservePartialStateOnCancel(initialTask, partFile, state)
            throw ce
        } finally {
            state.closeSafely()
        }

        return when (transferResult) {
            is AppResult.Success -> {
                val postDb = downloadDao.getById(initialTask.id)
                if (postDb?.state == DownloadState.CANCELLED.name) {
                    partFile.delete()
                    ShardStepOutcome.STOPPED_OR_PAUSED
                } else if (postDb?.state == DownloadState.PAUSED.name) {
                    ShardStepOutcome.STOPPED_OR_PAUSED
                } else {
                    verifyAndFinalizeShard(
                        task = initialTask,
                        partFile = partFile,
                        totalBytes = transferResult.data.totalBytes.coerceAtLeast(partFile.length()),
                        etag = transferResult.data.etag ?: state.currentEtag,
                        rangeSupported = transferResult.data.rangeSupported,
                        displayTitle = displayTitle,
                        notifier = notifier,
                    )
                }
            }
            is AppResult.Failure -> handleTransferFailure(initialTask, partFile, transferResult.error, runAttemptCount)
        }
    }

    private fun createStreamWriter(
        initialTask: DownloadEntity,
        allShards: List<DownloadEntity>,
        partFile: File,
        displayTitle: String,
        state: ShardStreamState,
        notifier: DownloadTransferNotifier?,
    ): HubDownloadWriter = object : HubDownloadWriter {
        override suspend fun prepare(
            append: Boolean,
            expectedTotalBytes: Long,
            etag: String?,
            rangeSupported: Boolean,
        ) {
            state.closeSafely()
            if (!append) {
                state.currentDownloaded = 0L
            }
            if (expectedTotalBytes > 0L) {
                state.currentTotal = expectedTotalBytes
            }
            state.currentEtag = etag
            state.currentRangeSupported = rangeSupported
            state.outputStream = BufferedOutputStream(FileOutputStream(partFile, append), FILE_BUFFER_BYTES)
            state.lastProgressEmitAt = SystemClock.elapsedRealtime()
            state.bytesSinceLastTick = 0L
            downloadDao.updateProgress(
                id = initialTask.id,
                state = DownloadState.DOWNLOADING.name,
                bytesDownloaded = state.currentDownloaded,
                bytesTotal = state.currentTotal,
                etag = state.currentEtag,
                tempPath = partFile.absolutePath,
                speedBps = 0L,
                rangeSupported = state.currentRangeSupported,
                errorCode = null,
                errorDetail = null,
                updatedAt = System.currentTimeMillis(),
            )
        }

        override suspend fun writeChunk(buffer: ByteArray, length: Int) {
            val out = state.outputStream ?: throw IOException("Download stream not initialized")
            out.write(buffer, 0, length)
            state.currentDownloaded += length
            state.bytesSinceLastTick += length

            val nowElapsed = SystemClock.elapsedRealtime()
            val elapsedDelta = nowElapsed - state.lastProgressEmitAt
            if (elapsedDelta >= PROGRESS_UPDATE_INTERVAL_MS || state.currentDownloaded >= state.currentTotal) {
                out.flush()
                val speedBps = if (elapsedDelta > 0L) (state.bytesSinceLastTick * 1000L) / elapsedDelta else 0L
                state.lastProgressEmitAt = nowElapsed
                state.bytesSinceLastTick = 0L
                downloadDao.updateProgress(
                    id = initialTask.id,
                    state = DownloadState.DOWNLOADING.name,
                    bytesDownloaded = state.currentDownloaded,
                    bytesTotal = state.currentTotal,
                    etag = state.currentEtag,
                    tempPath = partFile.absolutePath,
                    speedBps = speedBps,
                    rangeSupported = state.currentRangeSupported,
                    errorCode = null,
                    errorDetail = null,
                    updatedAt = System.currentTimeMillis(),
                )
                notifyGroupProgress(
                    displayTitle = displayTitle,
                    shards = allShards,
                    activeShardId = initialTask.id,
                    activeDownloaded = state.currentDownloaded,
                    activeTotal = state.currentTotal,
                    notifier = notifier,
                )
            }
        }
    }

    private suspend fun preservePartialStateOnCancel(
        initialTask: DownloadEntity,
        partFile: File,
        state: ShardStreamState,
    ) {
        withContext(NonCancellable) {
            state.closeSafely()
            val dbNow = downloadDao.getById(initialTask.id)
            if (dbNow?.state == DownloadState.CANCELLED.name) {
                partFile.delete()
                return@withContext
            }
            val persistedLength = if (partFile.exists()) {
                partFile.length().coerceAtLeast(
                    0L,
                )
            } else {
                state.currentDownloaded
            }
            val preservedState = if (dbNow?.state == DownloadState.PAUSED.name) {
                DownloadState.PAUSED.name
            } else {
                DownloadState.QUEUED.name
            }
            downloadDao.updateProgress(
                id = initialTask.id,
                state = preservedState,
                bytesDownloaded = persistedLength,
                bytesTotal = state.currentTotal,
                etag = state.currentEtag,
                tempPath = partFile.absolutePath,
                speedBps = 0L,
                rangeSupported = state.currentRangeSupported,
                errorCode = null,
                errorDetail = null,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    private suspend fun handleTransferFailure(
        initialTask: DownloadEntity,
        partFile: File,
        error: AppError,
        runAttemptCount: Int,
    ): ShardStepOutcome {
        val dbNow = downloadDao.getById(initialTask.id)
        if (dbNow?.state == DownloadState.CANCELLED.name) {
            partFile.delete()
            return ShardStepOutcome.STOPPED_OR_PAUSED
        }
        if (dbNow?.state == DownloadState.PAUSED.name) {
            val persisted = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else dbNow.bytesDownloaded
            updateState(dbNow, DownloadState.PAUSED, persisted, partFile.absolutePath, speedBps = 0L)
            return ShardStepOutcome.STOPPED_OR_PAUSED
        }
        val persisted = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
        if (error is AppError.Corrupt) {
            partFile.delete()
        }
        markTaskFailed(
            task = initialTask,
            error = error,
            bytesDownloaded = if (error is AppError.Corrupt) 0L else persisted,
            tempPath = if (error is AppError.Corrupt) null else partFile.absolutePath,
        )
        return if (isRetryableError(error) && runAttemptCount < MAX_AUTO_RETRIES) {
            ShardStepOutcome.RETRYABLE_FAILURE
        } else {
            ShardStepOutcome.PERMANENT_FAILURE
        }
    }

    private suspend fun verifyAndFinalizeShard(
        task: DownloadEntity,
        partFile: File,
        totalBytes: Long,
        etag: String?,
        rangeSupported: Boolean,
        displayTitle: String,
        notifier: DownloadTransferNotifier?,
    ): ShardStepOutcome {
        downloadDao.updateProgress(
            id = task.id,
            state = DownloadState.VERIFYING.name,
            bytesDownloaded = totalBytes,
            bytesTotal = totalBytes,
            etag = etag,
            tempPath = partFile.absolutePath,
            speedBps = 0L,
            rangeSupported = rangeSupported,
            errorCode = null,
            errorDetail = null,
            updatedAt = System.currentTimeMillis(),
        )
        notifier?.onVerifying(displayTitle)

        val expectedSha = task.sha256Expected?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (expectedSha != null) {
            val actualSha = storageManager.computeSha256(partFile).lowercase()
            if (actualSha != expectedSha) {
                partFile.delete()
                markTaskFailed(
                    task = task,
                    error = AppError.Corrupt(
                        expectedHash = expectedSha,
                        actualHash = actualSha,
                        technicalDetail = "SHA-256 mismatch for ${task.filePath}",
                    ),
                    bytesDownloaded = 0L,
                    tempPath = null,
                )
                return ShardStepOutcome.PERMANENT_FAILURE
            }
        }

        val validGguf = if (task.shardIndex <= 1) {
            storageManager.verifyGgufHeader(partFile) != null
        } else {
            storageManager.hasGgufMagic(partFile)
        }
        if (!validGguf) {
            partFile.delete()
            markTaskFailed(
                task = task,
                error = AppError.InvalidModelFile(
                    reason = "Downloaded file failed GGUF header validation.",
                    technicalDetail = task.filePath,
                ),
                bytesDownloaded = 0L,
                tempPath = null,
            )
            return ShardStepOutcome.PERMANENT_FAILURE
        }

        val finalFile = storageManager.finalFileForModel(
            repoId = task.repoId,
            revision = task.revision,
            relativePath = task.filePath,
        )
        if (finalFile == null || !storageManager.movePartToFinal(partFile, finalFile)) {
            markTaskFailed(
                task = task,
                error = AppError.Unknown("Could not move verified file into model library."),
                bytesDownloaded = partFile.length().coerceAtLeast(0L),
                tempPath = partFile.absolutePath,
            )
            return ShardStepOutcome.PERMANENT_FAILURE
        }

        val finalLength = finalFile.length().coerceAtLeast(totalBytes)
        downloadDao.updateProgress(
            id = task.id,
            state = DownloadState.COMPLETED.name,
            bytesDownloaded = finalLength,
            bytesTotal = finalLength,
            etag = etag,
            tempPath = finalFile.absolutePath,
            speedBps = 0L,
            rangeSupported = rangeSupported,
            errorCode = null,
            errorDetail = null,
            updatedAt = System.currentTimeMillis(),
        )
        return ShardStepOutcome.COMPLETED
    }

    private suspend fun finalizeInstalledGroupIfComplete(groupId: String) {
        val shards = downloadDao.getByGroupId(groupId).sortedBy { it.shardIndex }
        if (shards.isEmpty() || shards.any { it.state != DownloadState.COMPLETED.name }) return

        val orderedPaths = shards.mapNotNull { it.tempPath?.takeIf { path -> path.isNotBlank() } }
        if (orderedPaths.size != shards.size) return

        val first = shards.first()
        val modelEntity = modelDao.getByRepoId(first.repoId)
        val existingInstalled = installedModelDao.getAllInstalled()
        val makeDefault = existingInstalled.none { it.isDefault }
        val allHaveExpectedHash = shards.all { !it.sha256Expected.isNullOrBlank() }
        val now = System.currentTimeMillis()
        val totalBytes = orderedPaths.sumOf { storageManager.fileSizeBytes(it) }

        installedModelDao.upsert(
            InstalledModelEntity(
                id = "inst::$groupId",
                modelId = modelEntity?.id ?: first.repoId,
                fileGroupId = groupId,
                localPath = orderedPaths.first(),
                installedAt = now,
                verifiedAt = if (allHaveExpectedHash) now else null,
                status = InstalledModelStatus.READY.name,
                isDefault = makeDefault,
                repoId = first.repoId,
                displayName = first.displayName.ifBlank { modelEntity?.name ?: first.repoId },
                quantization = first.quantization,
                revision = first.revision,
                shardCount = first.shardCount.coerceAtLeast(orderedPaths.size),
                shardPathsJson = json.encodeToString(orderedPaths),
                totalSizeBytes = totalBytes,
                sha256Verified = allHaveExpectedHash,
                isLocalImport = false,
                license = modelEntity?.license,
            ),
        )
    }

    private suspend fun updateState(
        task: DownloadEntity,
        state: DownloadState,
        bytesDownloaded: Long,
        tempPath: String?,
        speedBps: Long,
    ) {
        downloadDao.updateProgress(
            id = task.id,
            state = state.name,
            bytesDownloaded = bytesDownloaded,
            bytesTotal = task.bytesTotal,
            etag = task.etag,
            tempPath = tempPath,
            speedBps = speedBps,
            rangeSupported = task.rangeSupported,
            errorCode = null,
            errorDetail = null,
            updatedAt = System.currentTimeMillis(),
        )
    }

    private fun handleWorkerStopped(shards: List<DownloadEntity>): GroupExecutionOutcome {
        val pausedOrCancelled = shards.any {
            it.state == DownloadState.PAUSED.name || it.state == DownloadState.CANCELLED.name
        }
        return if (pausedOrCancelled) {
            GroupExecutionOutcome.STOPPED_PAUSED_OR_CANCELLED
        } else {
            GroupExecutionOutcome.RETRY_LATER
        }
    }

    private suspend fun markTaskFailed(
        task: DownloadEntity,
        error: AppError,
        bytesDownloaded: Long,
        tempPath: String?,
    ) {
        downloadDao.updateProgress(
            id = task.id,
            state = DownloadState.FAILED.name,
            bytesDownloaded = bytesDownloaded,
            bytesTotal = task.bytesTotal,
            etag = task.etag,
            tempPath = tempPath,
            speedBps = 0L,
            rangeSupported = task.rangeSupported,
            errorCode = error.code,
            errorDetail = error.technicalDetail,
            updatedAt = System.currentTimeMillis(),
        )
    }

    private suspend fun notifyGroupProgress(
        displayTitle: String,
        shards: List<DownloadEntity>,
        activeShardId: String,
        activeDownloaded: Long,
        activeTotal: Long,
        notifier: DownloadTransferNotifier?,
    ) {
        if (notifier == null) return
        val aggDownloaded = shards.sumOf { shard ->
            if (shard.id == activeShardId) activeDownloaded else shard.bytesDownloaded
        }
        val aggTotal = shards.sumOf { shard ->
            if (shard.id == activeShardId && activeTotal > 0L) activeTotal else shard.bytesTotal
        }
        val pct = if (aggTotal > 0L) ((aggDownloaded * 100L) / aggTotal).toInt().coerceIn(0, 100) else 0
        notifier.onProgress(displayTitle, aggDownloaded, aggTotal, pct)
    }

    private fun isRetryableError(error: AppError): Boolean = when (error) {
        is AppError.NetworkError, is AppError.RateLimited -> true
        else -> false
    }

    private class ShardStreamState(
        var currentDownloaded: Long,
        var currentTotal: Long,
        var currentEtag: String?,
        var currentRangeSupported: Boolean,
        var outputStream: BufferedOutputStream? = null,
        var lastProgressEmitAt: Long = 0L,
        var bytesSinceLastTick: Long = 0L,
    ) {
        fun closeSafely() {
            outputStream?.runCatching {
                flush()
                close()
            }
            outputStream = null
        }
    }

    private enum class ShardStepOutcome {
        COMPLETED,
        STOPPED_OR_PAUSED,
        RETRYABLE_FAILURE,
        PERMANENT_FAILURE,
    }

    companion object {
        private const val FILE_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_UPDATE_INTERVAL_MS = 350L
        private const val MAX_AUTO_RETRIES = 3
    }
}
