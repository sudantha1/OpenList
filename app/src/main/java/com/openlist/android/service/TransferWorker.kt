package com.openlist.android.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.openlist.android.OpenListApp
import kotlinx.coroutines.flow.first

class TransferWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? OpenListApp ?: return Result.success()
        val manager = app.container.transferManager
        manager.dispatchQueuedTasks()
        manager.activeSummaryFlow.first { isStopped || it.activeCount <= 0 }
        return Result.success()
    }
}
