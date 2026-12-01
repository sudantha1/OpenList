package com.openlist.android.ui.gallery

import android.content.Context
import android.graphics.BitmapFactory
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
    val resolution: String = "",
    val directUrl: String = "",
    val provider: String = "",
    val exifEntries: List<Pair<String, String>> = emptyList(),
    val isLoadingExif: Boolean = false
)

@Immutable
data class GalleryUiState(
    val images: List<FileItem> = emptyList(),
    val initialIndex: Int = 0,
    val resolvedUrls: Map<String, String> = emptyMap(),
    val directUrls: Map<String, String> = emptyMap(),
    val isLoadingList: Boolean = true,
    val isSharing: Boolean = false,
    val infoSheet: ImageInfoData? = null
)

sealed interface GalleryEvent {
    data class ShowMessage(val message: String) : GalleryEvent
    data class CopyTextToClipboard(val label: String, val text: String) : GalleryEvent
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

    private val _events = MutableSharedFlow<GalleryEvent>(extraBufferCapacity = 6)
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
                    .distinctBy { it.name }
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
                preloadAround(startIdx)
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
            val fallbackDirect = fileRepository.buildDirectLinkForItem(target)
            val directLink = detail?.directUrl?.ifBlank { fallbackDirect } ?: fallbackDirect
            val fullUrl = detail?.rawUrl?.ifBlank { directLink } ?: directLink
            if (detail != null) {
                detailCache[target.path] = detail
            }
            if (fullUrl.isNotBlank()) {
                _uiState.update { cur ->
                    cur.copy(
                        resolvedUrls = cur.resolvedUrls + (target.path to fullUrl),
                        directUrls = cur.directUrls + (target.path to directLink)
                    )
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

    fun copyDirectLink(item: FileItem) {
        viewModelScope.launch {
            val knownDirect = _uiState.value.directUrls[item.path]
                ?: detailCache[item.path]?.directUrl
                ?: fileRepository.getFileDetail(item.path).getOrNull()?.also {
                    detailCache[item.path] = it
                }?.directUrl
            val finalLink = knownDirect?.ifBlank { fileRepository.buildDirectLinkForItem(item) }
                ?: fileRepository.buildDirectLinkForItem(item)

            if (finalLink.isNotBlank()) {
                _events.tryEmit(GalleryEvent.CopyTextToClipboard(item.name, finalLink))
                _events.tryEmit(GalleryEvent.ShowMessage("Direct link copied to clipboard"))
            } else {
                _events.tryEmit(GalleryEvent.ShowMessage("Unable to build direct link"))
            }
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
        val directUrl = _uiState.value.directUrls[item.path]
            ?: cachedDetail?.directUrl
            ?: fileRepository.buildDirectLinkForItem(item)
        _uiState.update {
            it.copy(
                infoSheet = ImageInfoData(
                    item = item,
                    directUrl = directUrl,
                    provider = cachedDetail?.provider.orEmpty(),
                    isLoadingExif = true
                )
            )
        }
        viewModelScope.launch {
            val (resolutionText, exifPairs) = withContext(Dispatchers.IO) {
                val downloaded = fileRepository.downloadToTempCache(item.path, cacheSubDir = "exif_inspect")
                    .getOrNull() ?: return@withContext "" to emptyList()
                detailCache[item.path] = downloaded.second
                extractResolutionAndExif(downloaded.first.absolutePath)
            }
            _uiState.update { cur ->
                val currentSheet = cur.infoSheet ?: return@update cur
                if (currentSheet.item.path != item.path) return@update cur
                cur.copy(
                    infoSheet = currentSheet.copy(
                        resolution = resolutionText,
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

    private fun extractResolutionAndExif(localPath: String): Pair<String, List<Pair<String, String>>> {
        var width = 0
        var height = 0
        val entries = mutableListOf<Pair<String, String>>()

        runCatching {
            val exif = ExifInterface(localPath)
            width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
            height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)

            val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
            val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
            if (make.isNotEmpty() || model.isNotEmpty()) {
                entries.add("Camera" to "$make $model".trim())
            }
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.takeIf { it.isNotBlank() }?.let {
                entries.add("Captured" to it)
            }
            exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.takeIf { it.isNotBlank() }?.let {
                entries.add("Aperture" to "f/$it")
            }
            exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.takeIf { it.isNotBlank() }?.let {
                entries.add("Exposure" to "${it}s")
            }
            exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.takeIf { it.isNotBlank() }?.let {
                entries.add("ISO" to it)
            }
            exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.takeIf { it.isNotBlank() }?.let {
                entries.add("Focal Length" to "$it mm")
            }
            exif.getAttribute(ExifInterface.TAG_COLOR_SPACE)?.takeIf { it.isNotBlank() }?.let {
                entries.add("Color Space" to if (it == "1") "sRGB" else it)
            }
        }

        if (width <= 0 || height <= 0) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(localPath, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    width = opts.outWidth
                    height = opts.outHeight
                }
            }
        }

        val resolution = if (width > 0 && height > 0) "$width × $height px" else "Unknown"
        return resolution to entries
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
