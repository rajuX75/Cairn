package com.cairn.domain.usecase

import com.cairn.domain.error.AppResult
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.EnqueueDownloadRequest
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.StorageBreakdown
import com.cairn.domain.repository.DownloadRepository
import com.cairn.domain.repository.LibraryRepository
import com.cairn.domain.repository.StorageRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveDownloadsUseCase @Inject constructor(private val repository: DownloadRepository) {
    operator fun invoke(): Flow<List<DownloadGroupSummary>> = repository.observeDownloads()
}

class EnqueueModelDownloadUseCase @Inject constructor(private val repository: DownloadRepository) {
    suspend operator fun invoke(request: EnqueueDownloadRequest): AppResult<DownloadGroupSummary> =
        repository.enqueueGroupDownload(request)
}

class PauseDownloadUseCase @Inject constructor(private val repository: DownloadRepository) {
    suspend operator fun invoke(groupId: String): AppResult<Unit> = repository.pauseGroup(groupId)
}

class ResumeDownloadUseCase @Inject constructor(private val repository: DownloadRepository) {
    suspend operator fun invoke(groupId: String): AppResult<Unit> = repository.resumeGroup(groupId)
}

class RetryDownloadUseCase @Inject constructor(private val repository: DownloadRepository) {
    suspend operator fun invoke(groupId: String): AppResult<Unit> = repository.retryGroup(groupId)
}

class CancelDownloadUseCase @Inject constructor(private val repository: DownloadRepository) {
    suspend operator fun invoke(groupId: String): AppResult<Unit> = repository.cancelGroup(groupId)
}

class ClearTerminalDownloadsUseCase @Inject constructor(private val repository: DownloadRepository) {
    suspend operator fun invoke(): AppResult<Int> = repository.clearTerminalDownloads()
}

class ObserveInstalledModelsUseCase @Inject constructor(private val repository: LibraryRepository) {
    operator fun invoke(): Flow<List<InstalledModel>> = repository.observeInstalledModels()
}

class SetDefaultModelUseCase @Inject constructor(private val repository: LibraryRepository) {
    suspend operator fun invoke(installedModelId: String): AppResult<Unit> =
        repository.setDefaultModel(installedModelId)
}

class VerifyInstalledModelUseCase @Inject constructor(private val repository: LibraryRepository) {
    suspend operator fun invoke(installedModelId: String): AppResult<InstalledModel> =
        repository.verifyInstalledModel(installedModelId)
}

class DeleteInstalledModelUseCase @Inject constructor(private val repository: LibraryRepository) {
    suspend operator fun invoke(installedModelId: String): AppResult<Unit> =
        repository.deleteInstalledModel(installedModelId)
}

class RedownloadInstalledModelUseCase @Inject constructor(private val repository: LibraryRepository) {
    suspend operator fun invoke(installedModelId: String): AppResult<DownloadGroupSummary> =
        repository.redownloadInstalledModel(installedModelId)
}

class ImportLocalGgufUseCase @Inject constructor(private val repository: LibraryRepository) {
    suspend operator fun invoke(
        uriString: String,
        displayName: String? = null,
        reportedSizeBytes: Long? = null,
    ): AppResult<InstalledModel> = repository.importLocalGguf(
        uriString = uriString,
        displayName = displayName,
        reportedSizeBytes = reportedSizeBytes,
    )
}

class ObserveStorageBreakdownUseCase @Inject constructor(private val repository: StorageRepository) {
    operator fun invoke(): Flow<StorageBreakdown> = repository.observeStorageBreakdown()
}

class RefreshStorageBreakdownUseCase @Inject constructor(private val repository: StorageRepository) {
    suspend operator fun invoke(): AppResult<StorageBreakdown> = repository.refreshStorageBreakdown()
}

class CleanOrphanedStorageUseCase @Inject constructor(private val repository: StorageRepository) {
    suspend operator fun invoke(): AppResult<Long> = repository.cleanOrphanedPartFiles()
}
