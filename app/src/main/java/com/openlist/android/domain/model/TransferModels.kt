package com.openlist.android.domain.model

import androidx.compose.runtime.Immutable

enum class TransferType {
    UPLOAD,
    DOWNLOAD
}

enum class TransferStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELED
}

@Immutable
data class TransferTask(
    val id: String,
    val serverId: String,
    val type: TransferType,
    val fileName: String,
    val remotePath: String,
    val localUriOrPath: String,
    val savedUri: String = "",
    val mimeType: String = "application/octet-stream",
    val totalBytes: Long = 0L,
    val transferredBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: TransferStatus = TransferStatus.QUEUED,
    val errorMessage: String = "",
    val folderPassword: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val formattedProgressText: String = "0 B"
) {
    val name: String
        get() = id

    val progressFraction: Float
        get() = if (totalBytes > 0L) {
            (transferredBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            if (status == TransferStatus.COMPLETED) 1f else 0f
        }

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
}

@Immutable
data class OfflineTask(
    val id: String,
    val name: String,
    val creator: String,
    val state: Int,
    val statusText: String,
    val progress: Double,
    val totalBytes: Long,
    val error: String,
    val isDone: Boolean,
    val formattedTotalBytes: String = "",
    val formattedStatusText: String = ""
) {
    val stateLabel: String
        get() = when (state) {
            0 -> "Pending"
            1 -> "Running"
            2 -> "Succeeded"
            3 -> "Canceling"
            4 -> "Canceled"
            5 -> "Errored"
            6 -> "Failing"
            7 -> "Failed"
            8 -> "Waiting Retry"
            9 -> "Retrying"
            else -> if (isDone) "Completed" else "Active"
        }
}
