package com.openlist.android.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.openlist.android.OpenListApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

class TransferWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? OpenListApp ?: return Result.success()
        val manager = app.container.transferManager
        manager.dispatchQueuedTasks()

        while (!isStopped) {
            val summary = manager.activeSummaryFlow.first()
            if (summary.activeCount <= 0) break
            delay(1_000L)
        }
        return Result.success()
    }
}
