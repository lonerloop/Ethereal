package com.music.etherealv2.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.music.etherealv2.R

class DownloadRecoveryWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!Downloads.hasPersistedJobs()) return Result.success()

        if (Downloads.serviceDrainingHere()) return Result.success()
        return runCatching {
            setForeground(foregroundInfo())
            ContextCompat.startForegroundService(
                applicationContext,
                Intent(applicationContext, DownloadService::class.java),
            )
            Result.success()
        }.getOrElse {
            android.util.Log.w("DownloadRecovery", "recovery start failed: ${it.message}", it)
            Result.retry()
        }
    }

    private fun foregroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Download recovery",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Resuming downloads interrupted by a restart"
                setShowBadge(false)
            },
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle("Resuming downloads")
            .setContentText("Checking the interrupted queue")
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private companion object {
        const val CHANNEL_ID = "download-recovery"
        const val NOTIFICATION_ID = 0x8176
    }
}
