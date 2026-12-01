package com.openlist.android.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.openlist.android.MainActivity
import com.openlist.android.OpenListApp
import com.openlist.android.R
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class TransferForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as OpenListApp
        val transferManager = app.container.transferManager

        if (intent?.action == ACTION_CANCEL_ALL) {
            transferManager.cancelAllActive()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val initialNotification = buildTransferNotification(
            ActiveTransferSummary(
                activeCount = 1,
                primaryFileName = "Preparing transfer…",
                overallProgressPercent = 0,
                totalSpeedBytesPerSec = 0L
            )
        )
        startForegroundCompat(initialNotification)
        transferManager.dispatchQueuedTasks()

        if (monitorJob?.isActive != true) {
            monitorJob = serviceScope.launch {
                var lastNotificationMs = 0L
                transferManager.activeSummaryFlow.collectLatest { summary ->
                    if (summary.activeCount <= 0) {
                        delay(750L)
                        stopForegroundCompat()
                        stopSelf()
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastNotificationMs >= 480L) {
                            val notification = buildTransferNotification(summary)
                            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                            nm.notify(NOTIFICATION_ID, notification)
                            lastNotificationMs = now
                        }
                    }
                }
            }
        }

        return START_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun buildTransferNotification(summary: ActiveTransferSummary): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TRANSFERS, !summary.isUpload)
            putExtra(EXTRA_OPEN_UPLOAD_SHEET, summary.isUpload)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, TransferForegroundService::class.java).apply {
            action = ACTION_CANCEL_ALL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            101,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val direction = if (summary.isUpload) "Uploading" else "Downloading"
        val currentNum = (summary.batchCompletedCount + 1).coerceAtMost(summary.batchTotalCount.coerceAtLeast(1))
        val title = when {
            summary.isUpload && summary.batchTotalCount > 1 ->
                "Uploading $currentNum of ${summary.batchTotalCount} • ${summary.primaryFileName}"
            summary.activeCount > 1 ->
                "$direction ${summary.primaryFileName} (+${summary.activeCount - 1} more)"
            else ->
                "$direction ${summary.primaryFileName}"
        }

        val speedLabel = FileUtils.formatSpeed(summary.totalSpeedBytesPerSec)
        val subtitle = buildString {
            append("${summary.overallProgressPercent}%")
            if (summary.formattedBytesProgress.isNotBlank()) {
                append(" • ${summary.formattedBytesProgress}")
            }
            if (summary.totalSpeedBytesPerSec > 0L) {
                append(" • $speedLabel")
            }
            if (summary.formattedEta.isNotBlank()) {
                append(" • ${summary.formattedEta}")
            }
        }

        return NotificationCompat.Builder(this, OpenListApp.CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_notification_transfer)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setSubText("OpenList")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(
                100,
                summary.overallProgressPercent,
                summary.overallProgressPercent == 0 && summary.totalSpeedBytesPerSec == 0L
            )
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Cancel All", cancelPendingIntent)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 4201
        const val ACTION_CANCEL_ALL = "com.openlist.android.action.CANCEL_ALL_TRANSFERS"
        const val EXTRA_OPEN_TRANSFERS = "extra_open_transfers"
        const val EXTRA_OPEN_UPLOAD_SHEET = "extra_open_upload_sheet"

        fun createStartIntent(context: Context): Intent =
            Intent(context, TransferForegroundService::class.java)
    }
}
