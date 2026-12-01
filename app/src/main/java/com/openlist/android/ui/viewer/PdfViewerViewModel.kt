package com.openlist.android.ui.viewer

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.service.TransferManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class PdfViewerUiState(
    val fileName: String = "",
    val filePath: String = "",
    val downloadProgress: Float = 0f,
    val pageCount: Int = 0,
    val pageAspectRatios: List<Float> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null
)

class PdfViewerViewModel(
    private val filePath: String,
    private val fileRepository: FileRepository,
    private val transferManager: TransferManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PdfViewerUiState(
            fileName = filePath.substringAfterLast('/'),
            filePath = filePath
        )
    )
    val uiState: StateFlow<PdfViewerUiState> = _uiState.asStateFlow()

    private val renderMutex = Mutex()
    private var fileDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private var localPdfFile: File? = null

    private val pageCache = object : LruCache<String, Bitmap>(28 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.byteCount / 1024
        }
    }

    init {
        loadPdf()
    }

    fun loadPdf() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, downloadProgress = 0f, errorMessage = null) }
            val result = fileRepository.downloadToTempCache(
                filePath = filePath,
                cacheSubDir = "pdf_cache",
                onProgress = { progress ->
                    _uiState.update { it.copy(downloadProgress = progress) }
                }
            )

            result.fold(
                onSuccess = { (file, _) ->
                    localPdfFile = file
                    openPdfRenderer(file)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Failed to download PDF"
                        )
                    }
                }
            )
        }
    }

    private suspend fun openPdfRenderer(file: File) = withContext(Dispatchers.IO) {
        try {
            renderMutex.withLock {
                closeRendererLocked()
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                fileDescriptor = pfd
                pdfRenderer = renderer

                val count = renderer.pageCount
                val ratios = MutableList(count) { 0.707f }
                for (i in 0 until minOf(count, 40)) {
                    renderer.openPage(i).use { page ->
                        if (page.height > 0) {
                            ratios[i] = page.width.toFloat() / page.height.toFloat()
                        }
                    }
                }

                _uiState.update {
                    it.copy(
                        pageCount = count,
                        pageAspectRatios = ratios,
                        isLoading = false,
                        errorMessage = null
                    )
                }
            }
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = e.message ?: "Invalid or encrypted PDF document"
                )
            }
        }
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val safeWidth = targetWidthPx.coerceIn(480, 2400)
        val cacheKey = "${pageIndex}_$safeWidth"
        pageCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        renderMutex.withLock {
            pageCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withLock it }
            val renderer = pdfRenderer ?: return@withLock null
            if (pageIndex !in 0 until renderer.pageCount) return@withLock null

            renderer.openPage(pageIndex).use { page ->
                val ratio = if (page.width > 0) {
                    page.height.toFloat() / page.width.toFloat()
                } else {
                    1.414f
                }
                val heightPx = (safeWidth * ratio).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(safeWidth, heightPx, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                pageCache.put(cacheKey, bitmap)
                bitmap
            }
        }
    }

    fun getLocalPdfFile(): File? = localPdfFile

    fun savePdfToDownloads(onQueued: () -> Unit) {
        viewModelScope.launch {
            val detail = fileRepository.getFileDetail(filePath).getOrNull() ?: return@launch
            val pwd = fileRepository.getSessionPassword(detail.item.parentPath)
            transferManager.enqueueDownloads(listOf(detail.item), folderPassword = pwd)
            onQueued()
        }
    }

    private fun closeRendererLocked() {
        pageCache.evictAll()
        runCatching { pdfRenderer?.close() }
        pdfRenderer = null
        runCatching { fileDescriptor?.close() }
        fileDescriptor = null
    }

    override fun onCleared() {
        viewModelScope.launch(Dispatchers.IO) {
            renderMutex.withLock {
                closeRendererLocked()
            }
        }
        super.onCleared()
    }

    companion object {
        fun factory(
            filePath: String,
            fileRepository: FileRepository,
            transferManager: TransferManager
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PdfViewerViewModel(filePath, fileRepository, transferManager) as T
            }
        }
    }
}
