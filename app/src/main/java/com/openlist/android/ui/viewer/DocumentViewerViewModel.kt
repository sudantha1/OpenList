package com.openlist.android.ui.viewer

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.domain.model.FileItem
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.nio.charset.StandardCharsets

@Immutable
data class DocumentLine(
    val name: String,
    val numberLabel: String,
    val text: String
) {
    val path: String
        get() = name
}

@Immutable
data class DocumentViewerUiState(
    val fileName: String = "",
    val filePath: String = "",
    val rawContent: String = "",
    val formattedJsonContent: String? = null,
    val lines: List<DocumentLine> = emptyList(),
    val isMarkdownFile: Boolean = false,
    val isJsonFile: Boolean = false,
    val renderMarkdown: Boolean = false,
    val prettyPrintJson: Boolean = false,
    val wordWrap: Boolean = true,
    val showLineNumbers: Boolean = true,
    val fontSizeSp: Int = 13,
    val isTruncated: Boolean = false,
    val totalBytes: Long = 0L,
    val formattedTotalBytes: String = "",
    val isLoading: Boolean = true,
    val isEditing: Boolean = false,
    val editContent: String = "",
    val originalEditBaseline: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val displayedText: String
        get() = if (isJsonFile && prettyPrintJson && formattedJsonContent != null) {
            formattedJsonContent
        } else {
            rawContent
        }

    val hasUnsavedChanges: Boolean
        get() = isEditing && editContent != originalEditBaseline
}

sealed interface DocumentViewerEvent {
    data class ShowMessage(val message: String) : DocumentViewerEvent
}

class DocumentViewerViewModel(
    private val filePath: String,
    private val fileRepository: FileRepository,
    private val transferManager: TransferManager
) : ViewModel() {

    private val prettyJson = Json { prettyPrint = true }

    private val _uiState = MutableStateFlow(
        DocumentViewerUiState(
            fileName = filePath.substringAfterLast('/'),
            filePath = filePath
        )
    )
    val uiState: StateFlow<DocumentViewerUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<DocumentViewerEvent>(extraBufferCapacity = 4)
    val events = _events.asSharedFlow()

    init {
        loadDocument()
    }

    fun loadDocument() {
        val ext = filePath.substringAfterLast('.', "").lowercase()
        val isMd = ext in setOf("md", "markdown", "mdx")
        val isJson = ext == "json"

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isEditing = false,
                    errorMessage = null,
                    isMarkdownFile = isMd,
                    isJsonFile = isJson,
                    renderMarkdown = isMd,
                    wordWrap = isMd
                )
            }

            fileRepository.fetchTextPreview(filePath).fold(
                onSuccess = { preview ->
                    val (formattedJson, builtLines, formattedSize) = withContext(Dispatchers.Default) {
                        val jsonStr = if (isJson && !preview.isTruncated) {
                            runCatching {
                                val elem = prettyJson.parseToJsonElement(preview.content)
                                prettyJson.encodeToString(JsonElement.serializer(), elem)
                            }.getOrNull()
                        } else {
                            null
                        }
                        val activeText = jsonStr ?: preview.content
                        val lineItems = buildDocumentLines(activeText)
                        val sizeText = if (preview.totalBytes > 0L) {
                            FileUtils.formatBytes(preview.totalBytes) +
                                if (preview.isTruncated) " (First 512 KB preview)" else ""
                        } else {
                            ""
                        }
                        Triple(jsonStr, lineItems, sizeText)
                    }
                    _uiState.update {
                        it.copy(
                            rawContent = preview.content,
                            formattedJsonContent = formattedJson,
                            lines = builtLines,
                            prettyPrintJson = formattedJson != null,
                            isTruncated = preview.isTruncated,
                            totalBytes = preview.totalBytes,
                            formattedTotalBytes = formattedSize,
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to load document preview"
                        )
                    }
                }
            )
        }
    }

    fun enterEditMode() {
        val cur = _uiState.value
        if (cur.isLoading || cur.isSaving) return

        if (!cur.isTruncated) {
            val initialText = cur.displayedText
            _uiState.update {
                it.copy(
                    isEditing = true,
                    renderMarkdown = false,
                    editContent = initialText,
                    originalEditBaseline = initialText
                )
            }
            return
        }

        // Load full UTF-8 document up to MAX_TEXT_EDIT_BYTES so truncated preview never clobbers tail bytes
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            fileRepository.fetchTextPreview(
                filePath = filePath,
                maxBytes = FileRepository.MAX_TEXT_EDIT_BYTES
            ).fold(
                onSuccess = { fullPreview ->
                    if (fullPreview.isTruncated) {
                        _uiState.update { it.copy(isLoading = false) }
                        _events.tryEmit(
                            DocumentViewerEvent.ShowMessage(
                                "File exceeds 4 MB safe in-memory editor limit; download to edit locally"
                            )
                        )
                    } else {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                rawContent = fullPreview.content,
                                isTruncated = false,
                                isEditing = true,
                                renderMarkdown = false,
                                editContent = fullPreview.content,
                                originalEditBaseline = fullPreview.content
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isLoading = false) }
                    _events.tryEmit(
                        DocumentViewerEvent.ShowMessage(err.message ?: "Unable to load full file for editing")
                    )
                }
            )
        }
    }

    fun updateEditContent(newText: String) {
        _uiState.update { it.copy(editContent = newText) }
    }

    fun cancelEditMode() {
        _uiState.update {
            it.copy(
                isEditing = false,
                editContent = "",
                originalEditBaseline = ""
            )
        }
    }

    fun saveEditedDocument() {
        val cur = _uiState.value
        if (!cur.isEditing || cur.isSaving) return
        val contentToSave = cur.editContent

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            fileRepository.saveTextFile(filePath, contentToSave).fold(
                onSuccess = {
                    val (formattedJson, builtLines, newSizeStr) = withContext(Dispatchers.Default) {
                        val newByteLen = contentToSave.toByteArray(StandardCharsets.UTF_8).size.toLong()
                        val jsonStr = if (cur.isJsonFile) {
                            runCatching {
                                val elem = prettyJson.parseToJsonElement(contentToSave)
                                prettyJson.encodeToString(JsonElement.serializer(), elem)
                            }.getOrNull()
                        } else {
                            null
                        }
                        val activeText = if (cur.isJsonFile && cur.prettyPrintJson && jsonStr != null) {
                            jsonStr
                        } else {
                            contentToSave
                        }
                        Triple(jsonStr, buildDocumentLines(activeText), FileUtils.formatBytes(newByteLen))
                    }

                    _uiState.update {
                        it.copy(
                            rawContent = contentToSave,
                            formattedJsonContent = formattedJson,
                            lines = builtLines,
                            totalBytes = contentToSave.toByteArray(StandardCharsets.UTF_8).size.toLong(),
                            formattedTotalBytes = newSizeStr,
                            isTruncated = false,
                            isEditing = false,
                            isSaving = false,
                            editContent = "",
                            originalEditBaseline = ""
                        )
                    }
                    _events.tryEmit(
                        DocumentViewerEvent.ShowMessage("Saved '${cur.fileName}' to OpenList server")
                    )
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSaving = false) }
                    _events.tryEmit(
                        DocumentViewerEvent.ShowMessage(err.message ?: "Failed to save file to server")
                    )
                }
            )
        }
    }

    fun toggleMarkdownRender() {
        _uiState.update { it.copy(renderMarkdown = !it.renderMarkdown) }
    }

    fun togglePrettyJson() {
        viewModelScope.launch {
            val current = _uiState.value
            val nextPretty = !current.prettyPrintJson
            val targetText = if (current.isJsonFile && nextPretty && current.formattedJsonContent != null) {
                current.formattedJsonContent
            } else {
                current.rawContent
            }
            val nextLines = withContext(Dispatchers.Default) {
                buildDocumentLines(targetText)
            }
            _uiState.update {
                it.copy(prettyPrintJson = nextPretty, lines = nextLines)
            }
        }
    }

    fun toggleWordWrap() {
        _uiState.update { it.copy(wordWrap = !it.wordWrap) }
    }

    fun toggleLineNumbers() {
        _uiState.update { it.copy(showLineNumbers = !it.showLineNumbers) }
    }

    fun adjustFontSize(delta: Int) {
        _uiState.update { it.copy(fontSizeSp = (it.fontSizeSp + delta).coerceIn(10, 24)) }
    }

    fun downloadFullFile(onQueued: () -> Unit) {
        viewModelScope.launch {
            val detail = fileRepository.getFileDetail(filePath).getOrNull() ?: return@launch
            val item: FileItem = detail.item
            val pwd = fileRepository.getSessionPassword(item.parentPath)
            transferManager.enqueueDownloads(listOf(item), folderPassword = pwd)
            onQueued()
        }
    }

    private fun buildDocumentLines(text: String): List<DocumentLine> {
        val rawLines = text.replace("\r\n", "\n").lines()
        val digits = rawLines.size.toString().length.coerceAtLeast(2)
        return rawLines.mapIndexed { idx, line ->
            val num = idx + 1
            DocumentLine(
                name = "line_$num",
                numberLabel = num.toString().padStart(digits, ' '),
                text = line.ifEmpty { " " }
            )
        }
    }

    companion object {
        fun factory(
            filePath: String,
            fileRepository: FileRepository,
            transferManager: TransferManager
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DocumentViewerViewModel(filePath, fileRepository, transferManager) as T
            }
        }
    }
}
