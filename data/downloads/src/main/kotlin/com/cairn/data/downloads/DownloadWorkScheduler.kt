package com.cairn.data.downloads

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

interface DownloadWorkScheduler {
    fun enqueueGroup(groupId: String, requiresWifi: Boolean)
    fun cancelGroup(groupId: String)
}

@Singleton
class WorkManagerDownloadWorkScheduler @Inject constructor(private val workManager: WorkManager) :
    DownloadWorkScheduler {

    override fun enqueueGroup(groupId: String, requiresWifi: Boolean) {
        val networkType = if (requiresWifi) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadForegroundWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(DownloadForegroundWorker.KEY_GROUP_ID to groupId))
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BACKOFF_SECONDS,
                TimeUnit.SECONDS,
            )
            .addTag(DownloadForegroundWorker.TAG_DOWNLOAD)
            .build()

        workManager.enqueueUniqueWork(
            DownloadForegroundWorker.uniqueWorkName(groupId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun cancelGroup(groupId: String) {
        workManager.cancelUniqueWork(DownloadForegroundWorker.uniqueWorkName(groupId))
    }

    companion object {
        private const val BACKOFF_SECONDS = 30L
    }
}
