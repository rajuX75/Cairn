package com.cairn.data.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.cairn.core.common.ByteFormatter
import com.cairn.core.database.dao.DownloadDao
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

class DownloadForegroundWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WorkerDeps {
        fun downloadDao(): DownloadDao
        fun executionEngine(): DownloadExecutionEngine
    }

    private val deps: WorkerDeps by lazy {
        EntryPointAccessors.fromApplication(applicationContext, WorkerDeps::class.java)
    }

    override suspend fun doWork(): Result {
        val groupId = inputData.getString(KEY_GROUP_ID) ?: return Result.failure()
        val tasks = deps.downloadDao().getByGroupId(groupId)
        if (tasks.isEmpty()) return Result.success()

        val notificationId = (groupId.hashCode() and 0x7FFFFFFF).coerceAtLeast(MIN_NOTIFICATION_ID)
        ensureNotificationChannel()

        val notifier = object : DownloadTransferNotifier {
            override suspend fun onPreparing(displayTitle: String) {
                setForegroundSafe(
                    buildForegroundInfo(
                        notificationId = notificationId,
                        title = applicationContext.getString(R.string.download_notification_title, displayTitle),
                        contentText = applicationContext.getString(R.string.download_notification_preparing),
                        progressPercent = 0,
                        indeterminate = true,
                    ),
                )
            }

            override suspend fun onProgress(
                displayTitle: String,
                downloadedBytes: Long,
                totalBytes: Long,
                progressPercent: Int,
            ) {
                setForegroundSafe(
                    buildForegroundInfo(
                        notificationId = notificationId,
                        title = applicationContext.getString(R.string.download_notification_title, displayTitle),
                        contentText = applicationContext.getString(
                            R.string.download_notification_progress,
                            ByteFormatter.formatBytes(downloadedBytes),
                            ByteFormatter.formatBytes(totalBytes.coerceAtLeast(downloadedBytes)),
                            progressPercent,
                        ),
                        progressPercent = progressPercent,
                        indeterminate = totalBytes <= 0L,
                    ),
                )
            }

            override suspend fun onVerifying(displayTitle: String) {
                setForegroundSafe(
                    buildForegroundInfo(
                        notificationId = notificationId,
                        title = applicationContext.getString(R.string.download_notification_title, displayTitle),
                        contentText = applicationContext.getString(
                            R.string.download_notification_verifying,
                            displayTitle,
                        ),
                        progressPercent = 100,
                        indeterminate = true,
                    ),
                )
            }
        }

        return when (
            deps.executionEngine().executeGroup(
                groupId = groupId,
                runAttemptCount = runAttemptCount,
                shouldStop = { isStopped },
                notifier = notifier,
            )
        ) {
            GroupExecutionOutcome.COMPLETED,
            GroupExecutionOutcome.STOPPED_PAUSED_OR_CANCELLED,
            -> Result.success()
            GroupExecutionOutcome.RETRY_LATER -> Result.retry()
            GroupExecutionOutcome.FAILED -> Result.failure()
        }
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.download_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = applicationContext.getString(R.string.download_channel_description)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundInfo(
        notificationId: Int,
        title: String,
        contentText: String,
        progressPercent: Int,
        indeterminate: Boolean,
    ): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent, indeterminate)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private suspend fun setForegroundSafe(foregroundInfo: ForegroundInfo) {
        try {
            setForeground(foregroundInfo)
        } catch (_: IllegalStateException) {
            // OS background restriction or quota exceeded: WorkManager continues within quota limits.
        } catch (_: SecurityException) {
            // Notification permission missing/restricted: transfer continues safely without crashing.
        }
    }

    companion object {
        const val KEY_GROUP_ID = "group_id"
        const val TAG_DOWNLOAD = "cairn_model_download"
        private const val CHANNEL_ID = "cairn_downloads"
        private const val MIN_NOTIFICATION_ID = 1001

        fun uniqueWorkName(groupId: String): String = "download_group_$groupId"
    }
}
