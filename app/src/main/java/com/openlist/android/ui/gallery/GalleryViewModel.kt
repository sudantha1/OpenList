package com.openlist.android.ui.gallery

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.domain.model.FileCategory
import com.openlist.android.domain.model.FileDetail
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.SortConfig
import com.openlist.android.service.TransferManager
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class ImageInfoData(
    val item: FileItem,
    val provider: String = "",
    val exifEntries: List<Pair<String, String>> = emptyList(),
    val isLoadingExif: Boolean = false
)

@Immutable
data class GalleryUiState(
    val images: List<FileItem> = emptyList(),
    val initialIndex: Int = 0,
    val resolvedUrls: Map<String, String> = emptyMap(),
    val isLoadingList: Boolean = true,
    val isSharing: Boolean = false,
    val infoSheet: ImageInfoData? = null
)

sealed interface GalleryEvent {
    data class ShowMessage(val message: String) : GalleryEvent
    data class ShareImageUri(val uri: Uri, val mimeType: String, val fileName: String) : GalleryEvent
}

class GalleryViewModel(
    private val directoryPath: String,
    private val initialFilePath: String,
    private val sortConfig: SortConfig,
    private val fileRepository: FileRepository,
    private val transferManager: TransferManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(GalleryUiState())
    val uiState: StateFlow<GalleryUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<GalleryEvent>(extraBufferCapacity = 4)
    val events = _events.asSharedFlow()

    private val detailCache = mutableMapOf<String, FileDetail>()

    init {
        loadDirectoryImages()
    }

    private fun loadDirectoryImages() {
        viewModelScope.launch {
            val cached = fileRepository.getCachedDirectory(directoryPath)
            val sourceItems = cached?.items ?: fileRepository.listDirectory(
                path = directoryPath,
                page = 1,
                perPage = 200
            ).getOrNull()?.items.orEmpty()

            val sortedImages = withContext(Dispatchers.Default) {
                FileUtils.sortItems(sourceItems, sortConfig)
                    .filter { it.category == FileCategory.IMAGE }
            }

            val finalImages = if (sortedImages.isNotEmpty()) {
                sortedImages
            } else {
                val singleDetail = fileRepository.getFileDetail(initialFilePath).getOrNull()
                if (singleDetail != null) {
                    detailCache[singleDetail.item.path] = singleDetail
                    listOf(singleDetail.item)
                } else {
                    emptyList()
                }
            }

            val startIdx = withContext(Dispatchers.Default) {
                finalImages.indexOfFirst { it.path == initialFilePath }.coerceAtLeast(0)
            }
            _uiState.update {
                it.copy(
                    images = finalImages,
                    initialIndex = startIdx,
                    isLoadingList = false
                )
            }
            if (finalImages.isNotEmpty()) {
                preloadImageUrl(startIdx)
            }
        }
    }

    fun preloadAround(pageIndex: Int) {
        preloadImageUrl(pageIndex)
        preloadImageUrl(pageIndex - 1)
        preloadImageUrl(pageIndex + 1)
    }

    private fun preloadImageUrl(index: Int) {
        val images = _uiState.value.images
        if (index !in images.indices) return
        val target = images[index]
        if (_uiState.value.resolvedUrls.containsKey(target.path)) return

        viewModelScope.launch {
            val detail = detailCache[target.path] ?: fileRepository.getFileDetail(target.path).getOrNull()
            val fullUrl = detail?.rawUrl?.ifBlank { fileRepository.buildDirectLinkForItem(target) }
                ?: fileRepository.buildDirectLinkForItem(target)
            if (detail != null) {
                detailCache[target.path] = detail
            }
            if (fullUrl.isNotBlank()) {
                _uiState.update { cur ->
                    cur.copy(resolvedUrls = cur.resolvedUrls + (target.path to fullUrl))
                }
            }
        }
    }

    fun saveImageToDevice(item: FileItem) {
        viewModelScope.launch {
            val pwd = fileRepository.getSessionPassword(directoryPath)
            transferManager.enqueueDownloads(listOf(item), folderPassword = pwd)
            _events.tryEmit(GalleryEvent.ShowMessage("Saving '${item.name}' to Downloads/OpenList"))
        }
    }

    fun shareImage(context: Context, item: FileItem) {
        if (_uiState.value.isSharing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSharing = true) }
            fileRepository.downloadToTempCache(item.path, cacheSubDir = "shared_images").fold(
                onSuccess = { (file, _) ->
                    val shareUri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    val mime = FileUtils.mimeTypeFor(item.name, FileCategory.IMAGE)
                    _uiState.update { it.copy(isSharing = false) }
                    _events.tryEmit(GalleryEvent.ShareImageUri(shareUri, mime, item.name))
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSharing = false) }
                    _events.tryEmit(GalleryEvent.ShowMessage(err.message ?: "Unable to share image"))
                }
            )
        }
    }

    fun openExifInfo(item: FileItem) {
        val cachedDetail = detailCache[item.path]
        _uiState.update {
            it.copy(
                infoSheet = ImageInfoData(
                    item = item,
                    provider = cachedDetail?.provider.orEmpty(),
                    isLoadingExif = true
                )
            )
        }
        viewModelScope.launch {
            val exifPairs = withContext(Dispatchers.IO) {
                val downloaded = fileRepository.downloadToTempCache(item.path, cacheSubDir = "exif_inspect")
                    .getOrNull() ?: return@withContext emptyList()
                detailCache[item.path] = downloaded.second
                extractExifAttributes(downloaded.first.absolutePath)
            }
            _uiState.update { cur ->
                val currentSheet = cur.infoSheet ?: return@update cur
                if (currentSheet.item.path != item.path) return@update cur
                cur.copy(
                    infoSheet = currentSheet.copy(
                        provider = detailCache[item.path]?.provider ?: currentSheet.provider,
                        exifEntries = exifPairs,
                        isLoadingExif = false
                    )
                )
            }
        }
    }

    fun closeExifInfo() {
        _uiState.update { it.copy(infoSheet = null) }
    }

    private fun extractExifAttributes(filePath: String): List<Pair<String, String>> {
        return try {
            val exif = ExifInterface(filePath)
            buildList {
                val width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                val height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
                if (width > 0 && height > 0) {
                    add("Dimensions" to "$width × $height px")
                }
                val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                if (make.isNotEmpty() || model.isNotEmpty()) {
                    add("Camera" to "$make $model".trim())
                }
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.takeIf { it.isNotBlank() }?.let {
                    add("Captured" to it)
                }
                exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.takeIf { it.isNotBlank() }?.let {
                    add("Aperture" to "f/$it")
                }
                exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.takeIf { it.isNotBlank() }?.let {
                    add("Exposure" to "${it}s")
                }
                exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.takeIf { it.isNotBlank() }?.let {
                    add("ISO" to it)
                }
                exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.takeIf { it.isNotBlank() }?.let {
                    add("Focal Length" to "$it mm")
                }
                exif.getAttribute(ExifInterface.TAG_COLOR_SPACE)?.takeIf { it.isNotBlank() }?.let {
                    add("Color Space" to if (it == "1") "sRGB" else it)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        fun factory(
            directoryPath: String,
            initialFilePath: String,
            sortConfig: SortConfig,
            fileRepository: FileRepository,
            transferManager: TransferManager
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return GalleryViewModel(
                    directoryPath = directoryPath,
                    initialFilePath = initialFilePath,
                    sortConfig = sortConfig,
                    fileRepository = fileRepository,
                    transferManager = transferManager
                ) as T
            }
        }
    }
}
