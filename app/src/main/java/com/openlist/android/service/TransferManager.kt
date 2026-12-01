package com.openlist.android.service

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.openlist.android.data.local.datastore.PreferencesManager
import com.openlist.android.data.local.db.TransferDao
import com.openlist.android.data.local.db.TransferTaskEntity
import com.openlist.android.data.remote.OpenListApiService
import com.openlist.android.data.remote.ProgressRequestBody
import com.openlist.android.data.remote.dto.FsGetRequest
import com.openlist.android.data.remote.interceptor.ActiveSessionHolder
import com.openlist.android.domain.model.BatchUploadUiState
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.ServerProfile
import com.openlist.android.domain.model.TransferStatus
import com.openlist.android.domain.model.TransferTask
import com.openlist.android.domain.model.TransferType
import com.openlist.android.domain.model.UploadPopupMode
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ActiveTransferSummary(
    val activeCount: Int = 0,
    val batchCompletedCount: Int = 0,
    val batchTotalCount: Int = 0,
    val primaryFileName: String = "",
    val overallProgressPercent: Int = 0,
    val totalSpeedBytesPerSec: Long = 0L,
    val formattedBytesProgress: String = "",
    val formattedEta: String = "",
    val isUpload: Boolean = false
)

class TransferManager(
    private val context: Context,
    private val transferDao: TransferDao,
    private val preferencesManager: PreferencesManager,
    private val sessionHolder: ActiveSessionHolder,
    private val apiService: OpenListApiService,
    private val transferHttpClient: OkHttpClient,
    private val scope: CoroutineScope
) {

    private val concurrencySemaphore = Semaphore(permits = MAX_CONCURRENT_TRANSFERS)
    private val runningJobs = ConcurrentHashMap<String, Job>()
    private val canceledOrPausedFlags = ConcurrentHashMap<String, TransferStatus>()

    private val _uploadPopupMode = MutableStateFlow(UploadPopupMode.HIDDEN)
    private val _batchUploadIds = MutableStateFlow<LinkedHashSet<String>>(linkedSetOf())

    private val _uploadCompletedDirs = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val uploadCompletedDirs: SharedFlow<String> = _uploadCompletedDirs.asSharedFlow()

    val transfersFlow: StateFlow<List<TransferTask>> = transferDao.observeAllTransfers()
        .map { entities -> entities.map { it.toDomain() } }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeTransferCountFlow: StateFlow<Int> = transfersFlow
        .map { tasks ->
            tasks.count { it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), 0)

    val batchUploadStateFlow: StateFlow<BatchUploadUiState> = combine(
        transfersFlow,
        _batchUploadIds,
        _uploadPopupMode
    ) { allTasks, trackedIds, popupMode ->
        computeBatchUploadUiState(allTasks, trackedIds, popupMode)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), BatchUploadUiState())

    val activeSummaryFlow: Flow<ActiveTransferSummary> = combine(
        transfersFlow,
        _batchUploadIds
    ) { tasks, trackedUploadIds ->
        val active = tasks.filter {
            it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED
        }
        if (active.isEmpty()) {
            ActiveTransferSummary(activeCount = 0)
        } else {
            val activeUploads = active.filter { it.type == TransferType.UPLOAD }
            if (activeUploads.isNotEmpty()) {
                val batchTasks = if (trackedUploadIds.isNotEmpty()) {
                    val byId = tasks.associateBy { it.id }
                    trackedUploadIds.mapNotNull { byId[it] }
                        .filter { it.type == TransferType.UPLOAD && it.status != TransferStatus.CANCELED }
                        .ifEmpty { activeUploads }
                } else {
                    activeUploads
                }
                val runningUploads = batchTasks.filter { it.status == TransferStatus.RUNNING }
                val primary = runningUploads.firstOrNull() ?: activeUploads.first()
                val completedCount = batchTasks.count { it.status == TransferStatus.COMPLETED }
                val totalCount = batchTasks.size.coerceAtLeast(activeUploads.size)
                val knownTotal = batchTasks.sumOf { it.totalBytes.coerceAtLeast(0L) }
                val knownTransferred = batchTasks.sumOf {
                    if (it.status == TransferStatus.COMPLETED && it.totalBytes > 0L) {
                        it.totalBytes
                    } else {
                        it.transferredBytes.coerceAtLeast(0L)
                    }
                }
                val totalSpeed = runningUploads.sumOf { it.speedBytesPerSec }
                val percent = if (knownTotal > 0L) {
                    ((knownTransferred.toDouble() / knownTotal.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                } else {
                    primary.progressPercent
                }
                val remainingBytes = (knownTotal - knownTransferred).coerceAtLeast(0L)
                ActiveTransferSummary(
                    activeCount = activeUploads.size,
                    batchCompletedCount = completedCount,
                    batchTotalCount = totalCount,
                    primaryFileName = primary.fileName,
                    overallProgressPercent = percent,
                    totalSpeedBytesPerSec = totalSpeed,
                    formattedBytesProgress = if (knownTotal > 0L) {
                        "${FileUtils.formatBytes(knownTransferred)} / ${FileUtils.formatBytes(knownTotal)}"
                    } else {
                        FileUtils.formatBytes(knownTransferred)
                    },
                    formattedEta = FileUtils.formatEta(remainingBytes, totalSpeed),
                    isUpload = true
                )
            } else {
                val running = active.filter { it.status == TransferStatus.RUNNING }
                val primary = running.firstOrNull() ?: active.first()
                val knownTotal = active.sumOf { it.totalBytes.coerceAtLeast(0L) }
                val knownTransferred = active.sumOf { it.transferredBytes.coerceAtLeast(0L) }
                val totalSpeed = running.sumOf { it.speedBytesPerSec }
                val percent = if (knownTotal > 0L) {
                    ((knownTransferred.toDouble() / knownTotal.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                } else {
                    primary.progressPercent
                }
                val remainingBytes = (knownTotal - knownTransferred).coerceAtLeast(0L)
                ActiveTransferSummary(
                    activeCount = active.size,
                    batchCompletedCount = 0,
                    batchTotalCount = active.size,
                    primaryFileName = primary.fileName,
                    overallProgressPercent = percent,
                    totalSpeedBytesPerSec = totalSpeed,
                    formattedBytesProgress = if (knownTotal > 0L) {
                        "${FileUtils.formatBytes(knownTransferred)} / ${FileUtils.formatBytes(knownTotal)}"
                    } else {
                        FileUtils.formatBytes(knownTransferred)
                    },
                    formattedEta = FileUtils.formatEta(remainingBytes, totalSpeed),
                    isUpload = false
                )
            }
        }
    }.flowOn(Dispatchers.Default)

    init {
        scope.launch(Dispatchers.IO) {
            transferDao.markInterruptedRunningTasksPaused()
        }
    }

    fun expandUploadPopup() {
        _uploadPopupMode.value = UploadPopupMode.EXPANDED
    }

    fun minimizeUploadPopup() {
        val currentIds = _batchUploadIds.value
        val hasActive = transfersFlow.value.any {
            it.type == TransferType.UPLOAD &&
                (currentIds.isEmpty() || it.id in currentIds) &&
                (it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED)
        }
        _uploadPopupMode.value = if (hasActive) {
            UploadPopupMode.MINIMIZED
        } else {
            UploadPopupMode.HIDDEN
        }
    }

    fun dismissUploadPopup() {
        val currentIds = _batchUploadIds.value
        val hasActive = transfersFlow.value.any {
            it.type == TransferType.UPLOAD &&
                (currentIds.isEmpty() || it.id in currentIds) &&
                (it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED)
        }
        if (hasActive) {
            _uploadPopupMode.value = UploadPopupMode.MINIMIZED
        } else {
            _uploadPopupMode.value = UploadPopupMode.HIDDEN
            _batchUploadIds.value = linkedSetOf()
        }
    }

    suspend fun enqueueUploads(
        uris: List<Uri>,
        remoteDirectory: String,
        folderPassword: String = ""
    ): Int = withContext(Dispatchers.IO) {
        val server = sessionHolder.activeProfile ?: return@withContext 0
        val cleanRemoteDir = FileUtils.normalizePath(remoteDirectory)
        val createdIds = ArrayList<String>(uris.size)

        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val meta = inspectContentUri(uri)
            val remoteFilePath = FileUtils.joinPath(cleanRemoteDir, meta.displayName)
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            val entity = TransferTaskEntity(
                id = id,
                serverId = server.id,
                type = TransferType.UPLOAD.name,
                fileName = meta.displayName,
                remotePath = remoteFilePath,
                localUriOrPath = uri.toString(),
                savedUri = "",
                mimeType = meta.mimeType,
                totalBytes = meta.sizeBytes,
                transferredBytes = 0L,
                speedBytesPerSec = 0L,
                status = TransferStatus.QUEUED.name,
                errorMessage = "",
                folderPassword = folderPassword,
                createdAt = now,
                updatedAt = now
            )
            transferDao.upsert(entity)
            createdIds.add(id)
        }

        if (createdIds.isNotEmpty()) {
            val activeUploadSnapshot = transfersFlow.value.any {
                it.type == TransferType.UPLOAD &&
                    it.id in _batchUploadIds.value &&
                    (it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED)
            }
            _batchUploadIds.update { prev ->
                val next = LinkedHashSet<String>()
                if (activeUploadSnapshot) {
                    next.addAll(prev)
                }
                next.addAll(createdIds)
                next
            }
            _uploadPopupMode.value = UploadPopupMode.EXPANDED
            ensureServiceAndDispatch()
        }
        createdIds.size
    }

    suspend fun enqueueDownloads(
        items: List<FileItem>,
        folderPassword: String = ""
    ): Int = withContext(Dispatchers.IO) {
        val server = sessionHolder.activeProfile ?: return@withContext 0
        val fileItems = items.filterNot { it.isDir }
        if (fileItems.isEmpty()) return@withContext 0

        val now = System.currentTimeMillis()
        for (item in fileItems) {
            val entity = TransferTaskEntity(
                id = UUID.randomUUID().toString(),
                serverId = server.id,
                type = TransferType.DOWNLOAD.name,
                fileName = item.name,
                remotePath = item.path,
                localUriOrPath = "",
                savedUri = "",
                mimeType = FileUtils.mimeTypeFor(item.name, item.category),
                totalBytes = item.size.coerceAtLeast(0L),
                transferredBytes = 0L,
                speedBytesPerSec = 0L,
                status = TransferStatus.QUEUED.name,
                errorMessage = "",
                folderPassword = folderPassword,
                createdAt = now,
                updatedAt = now
            )
            transferDao.upsert(entity)
        }

        ensureServiceAndDispatch()
        fileItems.size
    }

    fun pauseTask(taskId: String) {
        canceledOrPausedFlags[taskId] = TransferStatus.PAUSED
        runningJobs.remove(taskId)?.cancel()
        scope.launch(Dispatchers.IO) {
            transferDao.updateState(id = taskId, status = TransferStatus.PAUSED.name)
        }
    }

    fun resumeOrRetryTask(taskId: String) {
        canceledOrPausedFlags.remove(taskId)
        scope.launch(Dispatchers.IO) {
            val existing = transferDao.getById(taskId) ?: return@launch
            val resetBytes = if (existing.type == TransferType.UPLOAD.name) 0L else existing.transferredBytes
            transferDao.upsert(
                existing.copy(
                    transferredBytes = resetBytes,
                    speedBytesPerSec = 0L,
                    status = TransferStatus.QUEUED.name,
                    errorMessage = "",
                    updatedAt = System.currentTimeMillis()
                )
            )
            if (existing.type == TransferType.UPLOAD.name) {
                _batchUploadIds.update { prev ->
                    LinkedHashSet<String>(prev).apply { add(taskId) }
                }
            }
            ensureServiceAndDispatch()
        }
    }

    fun cancelTask(taskId: String) {
        canceledOrPausedFlags[taskId] = TransferStatus.CANCELED
        runningJobs.remove(taskId)?.cancel()
        scope.launch(Dispatchers.IO) {
            stagingPartFile(taskId).delete()
            transferDao.updateState(id = taskId, status = TransferStatus.CANCELED.name)
        }
    }

    fun cancelAllUploads() {
        val activeUploadIds = transfersFlow.value
            .filter {
                it.type == TransferType.UPLOAD &&
                    (it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED)
            }
            .map { it.id }
        activeUploadIds.forEach { cancelTask(it) }
        _uploadPopupMode.value = UploadPopupMode.HIDDEN
        _batchUploadIds.value = linkedSetOf()
    }

    fun cancelAllActive() {
        val activeIds = transfersFlow.value
            .filter { it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED }
            .map { it.id }
        activeIds.forEach { cancelTask(it) }
        _uploadPopupMode.value = UploadPopupMode.HIDDEN
    }

    fun deleteTask(taskId: String) {
        canceledOrPausedFlags[taskId] = TransferStatus.CANCELED
        runningJobs.remove(taskId)?.cancel()
        scope.launch(Dispatchers.IO) {
            stagingPartFile(taskId).delete()
            transferDao.deleteById(taskId)
        }
    }

    fun clearCompleted() {
        scope.launch(Dispatchers.IO) {
            transferDao.clearCompletedAndCanceled()
        }
    }

    fun dispatchQueuedTasks() {
        scope.launch(Dispatchers.IO) {
            val queued = transferDao.getQueuedTasks()
            for (entity in queued) {
                if (runningJobs.containsKey(entity.id)) continue
                canceledOrPausedFlags.remove(entity.id)
                val job = scope.launch(Dispatchers.IO) {
                    try {
                        concurrencySemaphore.withPermit {
                            val fresh = transferDao.getById(entity.id) ?: return@withPermit
                            if (fresh.status != TransferStatus.QUEUED.name) return@withPermit
                            executeTransfer(fresh)
                        }
                    } finally {
                        runningJobs.remove(entity.id)
                    }
                }
                runningJobs[entity.id] = job
            }
        }
    }

    private fun ensureServiceAndDispatch() {
        runCatching {
            val intent = TransferForegroundService.createStartIntent(context)
            ContextCompat.startForegroundService(context, intent)
        }
        runCatching {
            val request = OneTimeWorkRequestBuilder<TransferWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "openlist_transfer_pump",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
        dispatchQueuedTasks()
    }

    private suspend fun resolveServerForTask(serverId: String): ServerProfile? {
        sessionHolder.activeProfile?.takeIf { it.id == serverId }?.let { return it }
        return preferencesManager.serverProfilesFlow.first().firstOrNull { it.id == serverId }
    }

    private suspend fun executeTransfer(entity: TransferTaskEntity) {
        val server = resolveServerForTask(entity.serverId)
        if (server == null) {
            transferDao.updateState(
                id = entity.id,
                status = TransferStatus.FAILED.name,
                errorMessage = "Server profile no longer exists"
            )
            return
        }

        try {
            transferDao.updateProgress(
                id = entity.id,
                transferredBytes = entity.transferredBytes,
                totalBytes = entity.totalBytes,
                speedBytesPerSec = 0L,
                status = TransferStatus.RUNNING.name,
                updatedAt = System.currentTimeMillis()
            )

            if (entity.type == TransferType.UPLOAD.name) {
                runUpload(entity, server)
            } else {
                runDownload(entity, server)
            }
        } catch (ce: CancellationException) {
            val targetStatus = canceledOrPausedFlags[entity.id] ?: TransferStatus.PAUSED
            transferDao.updateState(id = entity.id, status = targetStatus.name)
            throw ce
        } catch (e: Exception) {
            val explicitState = canceledOrPausedFlags[entity.id]
            if (explicitState != null) {
                transferDao.updateState(id = entity.id, status = explicitState.name)
            } else {
                transferDao.updateState(
                    id = entity.id,
                    status = TransferStatus.FAILED.name,
                    errorMessage = e.message ?: "Transfer failed"
                )
            }
        }
    }

    private suspend fun runUpload(entity: TransferTaskEntity, server: ServerProfile) {
        val uri = Uri.parse(entity.localUriOrPath)
        val encodedPath = FileUtils.encodeUrlPath(entity.remotePath)

        val requestBody = ProgressRequestBody(
            contentLengthBytes = entity.totalBytes,
            mimeType = entity.mimeType,
            openInputStream = { context.contentResolver.openInputStream(uri) },
            isCanceled = { canceledOrPausedFlags.containsKey(entity.id) },
            onProgress = { transferred, total, speed ->
                scope.launch(Dispatchers.IO) {
                    if (!canceledOrPausedFlags.containsKey(entity.id)) {
                        transferDao.updateProgress(
                            id = entity.id,
                            transferredBytes = transferred,
                            totalBytes = total,
                            speedBytesPerSec = speed,
                            status = TransferStatus.RUNNING.name,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                }
            }
        )

        val uploadUrl = "${server.normalizedServerUrl}/api/fs/put"
        val reqBuilder = Request.Builder()
            .url(uploadUrl)
            .put(requestBody)
            .header("File-Path", encodedPath)
            .header("As-Task", "false")
            .header("Overwrite", "true")
            .header("Last-Modified", System.currentTimeMillis().toString())

        if (entity.totalBytes >= 0L) {
            reqBuilder.header("X-File-Size", entity.totalBytes.toString())
        }
        if (!server.isGuest && server.token.isNotBlank()) {
            reqBuilder.header("Authorization", server.token)
        }

        transferHttpClient.newCall(reqBuilder.build()).execute().use { httpResp ->
            if (!httpResp.isSuccessful) {
                throw IOException("Upload HTTP ${httpResp.code}: ${httpResp.message}")
            }
            val bodyText = httpResp.body?.string().orEmpty()
            if (bodyText.contains("\"code\":") && !bodyText.contains("\"code\":200")) {
                throw IOException("Server rejected upload: $bodyText")
            }
        }

        val finalTotal = entity.totalBytes.coerceAtLeast(0L)
        transferDao.updateProgress(
            id = entity.id,
            transferredBytes = finalTotal,
            totalBytes = finalTotal,
            speedBytesPerSec = 0L,
            status = TransferStatus.COMPLETED.name,
            updatedAt = System.currentTimeMillis()
        )
        _uploadCompletedDirs.tryEmit(FileUtils.parentPathOf(entity.remotePath))
    }

    private suspend fun runDownload(entity: TransferTaskEntity, server: ServerProfile) {
        val prevActive = sessionHolder.activeProfile
        if (prevActive?.id != server.id) {
            sessionHolder.updateProfile(server)
        }
        val getResp = apiService.getFile(
            FsGetRequest(path = entity.remotePath, password = entity.folderPassword)
        )
        if (prevActive != null && prevActive.id != server.id) {
            sessionHolder.updateProfile(prevActive)
        }

        if (getResp.code != 200 || getResp.data == null) {
            throw IOException(getResp.message.ifBlank { "Unable to resolve download link (code ${getResp.code})" })
        }

        val directFallback = FileUtils.buildDirectUrl(
            server.normalizedServerUrl,
            entity.remotePath,
            getResp.data.sign
        )
        val rawUrl = FileUtils.resolveUrl(server.normalizedServerUrl, getResp.data.rawUrl)
            .ifBlank { directFallback }

        val partFile = stagingPartFile(entity.id)
        partFile.parentFile?.mkdirs()
        val existingBytes = if (partFile.exists()) partFile.length() else 0L

        val reqBuilder = Request.Builder().url(rawUrl).get()
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        transferHttpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful && response.code != 416) {
                throw IOException("Download HTTP ${response.code}")
            }

            val isPartial = response.code == 206 && existingBytes > 0L
            val startOffset = if (isPartial) existingBytes else 0L
            val body = response.body ?: throw IOException("Empty download stream")
            val contentLen = body.contentLength()
            val totalExpected = when {
                contentLen > 0L && isPartial -> startOffset + contentLen
                contentLen > 0L -> contentLen
                entity.totalBytes > 0L -> entity.totalBytes
                else -> getResp.data.size.coerceAtLeast(0L)
            }

            if (response.code != 416) {
                FileOutputStream(partFile, isPartial).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = startOffset
                        var windowBytes = 0L
                        var lastEmitTimeMs = System.currentTimeMillis()
                        var smoothedSpeed = 0L

                        while (true) {
                            if (canceledOrPausedFlags.containsKey(entity.id)) {
                                throw CancellationException("Download interrupted by user")
                            }
                            val count = input.read(buffer)
                            if (count == -1) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            windowBytes += count

                            val now = System.currentTimeMillis()
                            val elapsed = now - lastEmitTimeMs
                            if (elapsed >= 500L) {
                                val instantSpeed = (windowBytes * 1000L) / elapsed.coerceAtLeast(1L)
                                smoothedSpeed = if (smoothedSpeed <= 0L) {
                                    instantSpeed
                                } else {
                                    (smoothedSpeed * 3L + instantSpeed * 7L) / 10L
                                }
                                transferDao.updateProgress(
                                    id = entity.id,
                                    transferredBytes = downloaded,
                                    totalBytes = totalExpected,
                                    speedBytesPerSec = smoothedSpeed,
                                    status = TransferStatus.RUNNING.name,
                                    updatedAt = now
                                )
                                lastEmitTimeMs = now
                                windowBytes = 0L
                            }
                        }
                        output.flush()
                    }
                }
            }

            val savedDestinationUri = publishToDownloadsOpenList(
                partFile = partFile,
                fileName = entity.fileName,
                mimeType = entity.mimeType
            )
            val finalSize = partFile.length().coerceAtLeast(totalExpected)
            partFile.delete()

            transferDao.updateProgress(
                id = entity.id,
                transferredBytes = finalSize,
                totalBytes = finalSize,
                speedBytesPerSec = 0L,
                status = TransferStatus.COMPLETED.name,
                updatedAt = System.currentTimeMillis()
            )
            transferDao.updateState(
                id = entity.id,
                status = TransferStatus.COMPLETED.name,
                savedUri = savedDestinationUri
            )
        }
    }

    private fun computeBatchUploadUiState(
        allTasks: List<TransferTask>,
        trackedIds: Set<String>,
        requestedMode: UploadPopupMode
    ): BatchUploadUiState {
        val activeUploads = allTasks.filter {
            it.type == TransferType.UPLOAD &&
                (it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED)
        }

        val batchTasks: List<TransferTask> = if (trackedIds.isNotEmpty()) {
            val mapById = allTasks.associateBy { it.id }
            trackedIds.mapNotNull { mapById[it] }.filter { it.type == TransferType.UPLOAD }
        } else {
            activeUploads
        }

        if (batchTasks.isEmpty()) {
            return BatchUploadUiState(mode = UploadPopupMode.HIDDEN)
        }

        val effectiveMode = when {
            requestedMode != UploadPopupMode.HIDDEN -> requestedMode
            activeUploads.isNotEmpty() -> UploadPopupMode.MINIMIZED
            else -> UploadPopupMode.HIDDEN
        }
        if (effectiveMode == UploadPopupMode.HIDDEN) {
            return BatchUploadUiState(mode = UploadPopupMode.HIDDEN)
        }

        val nonCanceled = batchTasks.filter { it.status != TransferStatus.CANCELED }
        val relevantTasks = nonCanceled.ifEmpty { batchTasks }

        val running = relevantTasks.filter { it.status == TransferStatus.RUNNING }
        val queued = relevantTasks.filter { it.status == TransferStatus.QUEUED }
        val completedCount = relevantTasks.count { it.status == TransferStatus.COMPLETED }
        val failedCount = relevantTasks.count { it.status == TransferStatus.FAILED }
        val activeCount = running.size + queued.size
        val totalCount = relevantTasks.size

        val orderedTasks = buildList {
            addAll(running)
            addAll(queued)
            addAll(batchTasks.filter { it.status == TransferStatus.FAILED })
            addAll(batchTasks.filter { it.status == TransferStatus.COMPLETED })
            addAll(batchTasks.filter { it.status == TransferStatus.CANCELED })
        }.distinctBy { it.id }

        val primary = running.firstOrNull() ?: queued.firstOrNull() ?: orderedTasks.firstOrNull()

        val totalBytes = relevantTasks.sumOf { it.totalBytes.coerceAtLeast(0L) }
        val transferredBytes = relevantTasks.sumOf { task ->
            if (task.status == TransferStatus.COMPLETED && task.totalBytes > 0L) {
                task.totalBytes
            } else {
                task.transferredBytes.coerceAtLeast(0L)
            }
        }
        val overallFraction = when {
            totalBytes > 0L -> (transferredBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            totalCount > 0 -> (completedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
        val overallPercent = (overallFraction * 100f).toInt().coerceIn(0, 100)

        val totalSpeed = running.sumOf { it.speedBytesPerSec }
        val remainingBytes = (totalBytes - transferredBytes).coerceAtLeast(0L)
        val formattedSpeed = if (activeCount > 0) FileUtils.formatSpeed(totalSpeed) else ""
        val formattedEta = if (activeCount > 0) FileUtils.formatEta(remainingBytes, totalSpeed) else ""

        val currentFileNumber = (completedCount + 1).coerceAtMost(totalCount.coerceAtLeast(1))
        val batchTitle = when {
            activeCount > 0 && totalCount > 1 -> "Uploading $currentFileNumber of $totalCount files"
            activeCount > 0 -> "Uploading 1 of 1 file"
            failedCount > 0 -> "Completed with $failedCount error(s)"
            else -> "Uploaded $completedCount of $totalCount file(s)"
        }

        val formattedBatchBytes = if (totalBytes > 0L) {
            "${FileUtils.formatBytes(transferredBytes)} / ${FileUtils.formatBytes(totalBytes)}"
        } else {
            FileUtils.formatBytes(transferredBytes)
        }

        val pillLabel = when {
            activeCount > 0 && totalSpeed > 0L -> "Uploading $overallPercent% • $formattedSpeed"
            activeCount > 0 -> "Uploading $overallPercent% • Preparing…"
            failedCount > 0 -> "Upload finished ($failedCount failed)"
            else -> "Upload complete • $completedCount file(s)"
        }

        val pillSubLabel = when {
            activeCount > 0 && formattedEta.isNotBlank() -> "$batchTitle • $formattedEta"
            activeCount > 0 -> "$batchTitle • $formattedBatchBytes"
            else -> formattedBatchBytes
        }

        return BatchUploadUiState(
            mode = effectiveMode,
            tasks = orderedTasks,
            primaryTask = primary,
            totalFilesCount = totalCount,
            completedFilesCount = completedCount,
            activeFilesCount = activeCount,
            failedFilesCount = failedCount,
            overallFraction = overallFraction,
            overallPercent = overallPercent,
            formattedBatchTitle = batchTitle,
            formattedBatchBytes = formattedBatchBytes,
            formattedSpeed = formattedSpeed,
            formattedEta = formattedEta,
            formattedPillLabel = pillLabel,
            formattedPillSubLabel = pillSubLabel
        )
    }

    private fun publishToDownloadsOpenList(
        partFile: File,
        fileName: String,
        mimeType: String
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/OpenList"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val itemUri = resolver.insert(collection, values)
                ?: throw IOException("Unable to create destination entry in Downloads/OpenList")
            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    FileInputStream(partFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IOException("Unable to open Downloads output stream")

                val completeValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(itemUri, completeValues, null, null)
                return itemUri.toString()
            } catch (e: Exception) {
                resolver.delete(itemUri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val publicDownloads = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "OpenList"
            )
            val targetDir = if (publicDownloads.exists() || publicDownloads.mkdirs()) {
                publicDownloads
            } else {
                File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "OpenList").apply {
                    mkdirs()
                }
            }
            val dstFile = uniqueDestinationFile(targetDir, fileName)
            partFile.copyTo(dstFile, overwrite = true)
            return FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                dstFile
            ).toString()
        }
    }

    private fun uniqueDestinationFile(dir: File, rawName: String): File {
        var candidate = File(dir, rawName)
        if (!candidate.exists()) return candidate
        val base = rawName.substringBeforeLast('.', rawName)
        val ext = rawName.substringAfterLast('.', "")
        var idx = 1
        while (candidate.exists()) {
            val numbered = if (ext.isNotEmpty()) "$base ($idx).$ext" else "$base ($idx)"
            candidate = File(dir, numbered)
            idx++
        }
        return candidate
    }

    private fun stagingPartFile(taskId: String): File {
        val base = context.externalCacheDir ?: context.cacheDir
        return File(File(base, "transfer_staging"), "$taskId.part")
    }

    private data class UriMetadata(
        val displayName: String,
        val sizeBytes: Long,
        val mimeType: String
    )

    private fun inspectContentUri(uri: Uri): UriMetadata {
        val resolver = context.contentResolver
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "upload_${System.currentTimeMillis()}"
        var size = -1L

        runCatching {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        if (size < 0L) {
            runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length >= 0L) size = afd.length
                }
            }
        }
        val mime = resolver.getType(uri) ?: FileUtils.mimeTypeFor(name)
        return UriMetadata(
            displayName = name,
            sizeBytes = size,
            mimeType = mime
        )
    }

    private fun TransferTaskEntity.toDomain(): TransferTask {
        val parsedStatus = runCatching { TransferStatus.valueOf(status) }.getOrDefault(TransferStatus.FAILED)
        val parsedType = runCatching { TransferType.valueOf(type) }.getOrDefault(TransferType.DOWNLOAD)
        val safeTotal = totalBytes.coerceAtLeast(0L)
        val safeTransferred = transferredBytes.coerceAtLeast(0L)
        val fraction = if (safeTotal > 0L) {
            (safeTransferred.toDouble() / safeTotal.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            if (parsedStatus == TransferStatus.COMPLETED) 1f else 0f
        }
        val percent = (fraction * 100f).toInt().coerceIn(0, 100)
        val transferredPair = if (safeTotal > 0L) {
            "${FileUtils.formatBytes(safeTransferred)} / ${FileUtils.formatBytes(safeTotal)}"
        } else {
            FileUtils.formatBytes(safeTransferred)
        }
        val speedStr = if (parsedStatus == TransferStatus.RUNNING && speedBytesPerSec > 0L) {
            FileUtils.formatSpeed(speedBytesPerSec)
        } else {
            ""
        }
        val remaining = (safeTotal - safeTransferred).coerceAtLeast(0L)
        val etaStr = if (parsedStatus == TransferStatus.RUNNING && speedBytesPerSec > 0L && remaining > 0L) {
            FileUtils.formatEta(remaining, speedBytesPerSec)
        } else {
            ""
        }
        val progressText = buildString {
            append(transferredPair)
            if (safeTotal > 0L) {
                append(" • $percent%")
            }
            if (speedStr.isNotBlank()) {
                append(" • $speedStr")
            }
            if (etaStr.isNotBlank()) {
                append(" • $etaStr")
            }
        }

        return TransferTask(
            id = id,
            serverId = serverId,
            type = parsedType,
            fileName = fileName,
            remotePath = remotePath,
            localUriOrPath = localUriOrPath,
            savedUri = savedUri,
            mimeType = mimeType,
            totalBytes = totalBytes,
            transferredBytes = transferredBytes,
            speedBytesPerSec = speedBytesPerSec,
            status = parsedStatus,
            errorMessage = errorMessage,
            folderPassword = folderPassword,
            createdAt = createdAt,
            updatedAt = updatedAt,
            formattedProgressText = progressText,
            formattedTransferredPair = transferredPair,
            formattedSpeed = speedStr,
            formattedEta = etaStr
        )
    }

    companion object {
        const val MAX_CONCURRENT_TRANSFERS = 2
    }
}
