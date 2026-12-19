package com.cairn.data.downloads

import com.cairn.core.database.entity.DownloadEntity
import com.cairn.core.database.entity.InstalledModelEntity
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.DownloadTask
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.ModelInferenceConfig
import kotlinx.serialization.json.Json

internal fun DownloadEntity.toDomainTask(): DownloadTask {
    val parsedState = runCatching { DownloadState.valueOf(state) }.getOrDefault(DownloadState.QUEUED)
    return DownloadTask(
        id = id,
        modelFileId = modelFileId,
        repoId = repoId,
        groupId = fileGroupId.ifBlank { id },
        displayName = displayName.ifBlank { filePath.substringAfterLast('/') },
        filePath = filePath,
        revision = revision,
        quantization = quantization,
        shardIndex = shardIndex,
        shardCount = shardCount,
        state = parsedState,
        bytesDownloaded = bytesDownloaded,
        bytesTotal = bytesTotal,
        speedBytesPerSec = speedBps,
        rangeSupported = rangeSupported,
        requiresWifi = requiresWifi,
        retryCount = retryCount,
        sha256Expected = sha256Expected,
        tempPath = tempPath,
        errorCode = errorCode,
        errorDetail = errorDetail,
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt,
    )
}

internal fun List<DownloadEntity>.toGroupSummaries(): List<DownloadGroupSummary> {
    if (isEmpty()) return emptyList()
    return groupBy { it.fileGroupId.ifBlank { it.id } }
        .values
        .map { shards -> mapGroupEntitiesToSummary(shards) }
        .sortedByDescending { it.updatedAtMillis }
}

internal fun mapGroupEntitiesToSummary(entities: List<DownloadEntity>): DownloadGroupSummary {
    val ordered = entities.sortedBy { it.shardIndex }
    val tasks = ordered.map { it.toDomainTask() }
    val first = tasks.first()
    val aggregateState = resolveAggregateState(tasks)
    val bytesDownloaded = tasks.sumOf { it.bytesDownloaded }
    val bytesTotal = tasks.sumOf { it.bytesTotal }
    val activeSpeed = tasks
        .filter { it.state == DownloadState.DOWNLOADING }
        .sumOf { it.speedBytesPerSec }
    val etaSeconds = if (aggregateState == DownloadState.DOWNLOADING &&
        activeSpeed > 0L &&
        bytesTotal > bytesDownloaded
    ) {
        ((bytesTotal - bytesDownloaded) / activeSpeed).coerceAtLeast(1L)
    } else {
        null
    }
    val failedTask = tasks.firstOrNull { it.state == DownloadState.FAILED }
    return DownloadGroupSummary(
        groupId = first.groupId,
        repoId = first.repoId,
        displayName = first.displayName,
        quantization = first.quantization,
        revision = first.revision,
        shardCount = first.shardCount.coerceAtLeast(tasks.size),
        completedShards = tasks.count { it.state == DownloadState.COMPLETED },
        aggregateState = aggregateState,
        bytesDownloaded = bytesDownloaded,
        bytesTotal = bytesTotal,
        speedBytesPerSec = activeSpeed,
        etaSeconds = etaSeconds,
        allRangeSupported = tasks.all { it.rangeSupported },
        requiresWifi = tasks.any { it.requiresWifi },
        errorCode = failedTask?.errorCode,
        errorDetail = failedTask?.errorDetail,
        tasks = tasks,
        updatedAtMillis = tasks.maxOf { it.updatedAtMillis },
    )
}

private fun resolveAggregateState(tasks: List<DownloadTask>): DownloadState = when {
    tasks.any { it.state == DownloadState.DOWNLOADING } -> DownloadState.DOWNLOADING
    tasks.any { it.state == DownloadState.VERIFYING } -> DownloadState.VERIFYING
    tasks.any { it.state == DownloadState.PREPARING } -> DownloadState.PREPARING
    tasks.any { it.state == DownloadState.QUEUED } -> DownloadState.QUEUED
    tasks.all { it.state == DownloadState.COMPLETED } -> DownloadState.COMPLETED
    tasks.any { it.state == DownloadState.FAILED } -> DownloadState.FAILED
    tasks.any { it.state == DownloadState.PAUSED } -> DownloadState.PAUSED
    tasks.any { it.state == DownloadState.CANCELLED } -> DownloadState.CANCELLED
    else -> DownloadState.QUEUED
}

internal fun InstalledModelEntity.toDomainModel(json: Json): InstalledModel {
    val parsedPaths = runCatching {
        json.decodeFromString<List<String>>(shardPathsJson)
    }.getOrDefault(emptyList()).ifEmpty {
        if (localPath.isNotBlank()) listOf(localPath) else emptyList()
    }
    val parsedStatus = runCatching {
        InstalledModelStatus.valueOf(status)
    }.getOrDefault(InstalledModelStatus.NEEDS_VERIFICATION)

    val parsedConfig = inferenceConfigJson?.let { raw ->
        runCatching { json.decodeFromString<ModelInferenceConfig>(raw) }.getOrNull()
    }

    return InstalledModel(
        id = id,
        modelId = modelId,
        repoId = repoId.ifBlank { modelId },
        fileGroupId = fileGroupId,
        displayName = displayName.ifBlank { localPath.substringAfterLast('/') },
        quantization = quantization,
        revision = revision,
        localPath = localPath,
        shardPaths = parsedPaths,
        shardCount = shardCount.coerceAtLeast(parsedPaths.size.coerceAtLeast(1)),
        totalSizeBytes = totalSizeBytes,
        installedAtMillis = installedAt,
        verifiedAtMillis = verifiedAt,
        status = parsedStatus,
        isDefault = isDefault,
        sha256Verified = sha256Verified,
        isLocalImport = isLocalImport,
        license = license,
        inferenceConfig = parsedConfig,
    )
}
