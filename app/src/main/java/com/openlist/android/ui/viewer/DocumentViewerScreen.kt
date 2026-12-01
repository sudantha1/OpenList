package com.openlist.android.ui.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Preview
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.material.icons.outlined.TextIncrease
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openlist.android.ui.components.MarkdownContent
import com.openlist.android.ui.theme.OpenListDesign
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    viewModel: DocumentViewerViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showDiscardDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is DocumentViewerEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    BackHandler(enabled = state.isEditing) {
        if (state.hasUnsavedChanges) {
            showDiscardDialog = true
        } else {
            viewModel.cancelEditMode()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (state.isEditing) {
                        IconButton(
                            onClick = {
                                if (state.hasUnsavedChanges) {
                                    showDiscardDialog = true
                                } else {
                                    viewModel.cancelEditMode()
                                }
                            }
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancel editing")
                        }
                    } else {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                title = {
                    Column {
                        Text(
                            text = if (state.hasUnsavedChanges) "* ${state.fileName}" else state.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitleText = when {
                            state.isSaving -> "Saving to server…"
                            state.isEditing -> "Edit Mode${if (state.hasUnsavedChanges) " • Unsaved changes" else ""}"
                            else -> state.formattedTotalBytes
                        }
                        if (subtitleText.isNotBlank()) {
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.isEditing) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                },
                actions = {
                    if (state.isEditing) {
                        IconButton(onClick = viewModel::toggleWordWrap) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.WrapText,
                                contentDescription = "Toggle word wrap",
                                tint = if (state.wordWrap) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        IconButton(onClick = viewModel::toggleLineNumbers) {
                            Icon(
                                imageVector = Icons.Outlined.FormatListNumbered,
                                contentDescription = "Toggle line numbers",
                                tint = if (state.showLineNumbers) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        IconButton(onClick = { viewModel.adjustFontSize(-1) }) {
                            Icon(Icons.Outlined.TextDecrease, contentDescription = "Decrease font size")
                        }
                        IconButton(onClick = { viewModel.adjustFontSize(1) }) {
                            Icon(Icons.Outlined.TextIncrease, contentDescription = "Increase font size")
                        }
                        Button(
                            onClick = viewModel::saveEditedDocument,
                            enabled = !state.isSaving,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            if (state.isSaving) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Save,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                        }
                    } else {
                        // Edit Button in Viewer Mode
                        IconButton(
                            onClick = viewModel::enterEditMode,
                            enabled = !state.isLoading && state.errorMessage == null
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Edit text/code file",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (state.isMarkdownFile) {
                            IconButton(onClick = viewModel::toggleMarkdownRender) {
                                Icon(
                                    imageVector = if (state.renderMarkdown) {
                                        Icons.Outlined.Code
                                    } else {
                                        Icons.Outlined.Preview
                                    },
                                    contentDescription = "Toggle Markdown/Raw"
                                )
                            }
                        }
                        if (state.isJsonFile && state.formattedJsonContent != null) {
                            IconButton(onClick = viewModel::togglePrettyJson) {
                                Icon(
                                    imageVector = Icons.Outlined.DataObject,
                                    contentDescription = "Format JSON",
                                    tint = if (state.prettyPrintJson) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }
                        if (!state.renderMarkdown) {
                            IconButton(onClick = viewModel::toggleWordWrap) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.WrapText,
                                    contentDescription = "Toggle word wrap",
                                    tint = if (state.wordWrap) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            IconButton(onClick = viewModel::toggleLineNumbers) {
                                Icon(
                                    imageVector = Icons.Outlined.FormatListNumbered,
                                    contentDescription = "Toggle line numbers",
                                    tint = if (state.showLineNumbers) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText(state.fileName, state.displayedText))
                                scope.launch {
                                    snackbarHostState.showSnackbar("Copied document text")
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy text")
                        }
                        IconButton(
                            onClick = {
                                viewModel.downloadFullFile {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            "Downloading '${state.fileName}' to Downloads/OpenList"
                                        )
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = "Download")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        when {
            state.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            !state.errorMessage.isNullOrBlank() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(state.errorMessage.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = viewModel::loadDocument, modifier = Modifier.padding(top = 12.dp)) {
                        Text("Retry")
                    }
                }
            }
            state.isEditing -> {
                MonospaceCodeEditor(
                    text = state.editContent,
                    onTextChange = viewModel::updateEditContent,
                    fontSizeSp = state.fontSizeSp,
                    wordWrap = state.wordWrap,
                    showLineNumbers = state.showLineNumbers,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .imePadding()
                )
            }
            state.renderMarkdown -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    MarkdownContent(markdown = state.rawContent)
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (state.isTruncated) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Showing first 512 KB for smooth performance. Tap Edit (up to 4 MB) or Download.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                        HorizontalDivider(color = OpenListDesign.hairlineColor)
                    }

                    val horizontalMod = if (!state.wordWrap) {
                        Modifier.horizontalScroll(rememberScrollState())
                    } else {
                        Modifier
                    }

                    SelectionContainer(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.fillMaxSize().then(horizontalMod)) {
                            LazyColumn(
                                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 12.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(state.lines, key = { it.path }) { lineItem ->
                                    Row(verticalAlignment = Alignment.Top) {
                                        if (state.showLineNumbers) {
                                            Text(
                                                text = lineItem.numberLabel,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = state.fontSizeSp.sp,
                                                lineHeight = (state.fontSizeSp + 5).sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                                textAlign = TextAlign.End
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                        }
                                        Text(
                                            text = lineItem.text,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = state.fontSizeSp.sp,
                                            lineHeight = (state.fontSizeSp + 5).sp,
                                            softWrap = state.wordWrap,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Discard Unsaved Changes?") },
            text = { Text("Your edits to '${state.fileName}' have not been saved to the server.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        viewModel.cancelEditMode()
                    }
                ) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Keep Editing")
                }
            }
        )
    }
}

@Composable
private fun MonospaceCodeEditor(
    text: String,
    onTextChange: (String) -> Unit,
    fontSizeSp: Int,
    wordWrap: Boolean,
    showLineNumbers: Boolean,
    modifier: Modifier = Modifier
) {
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()
    val lineHeightSp = (fontSizeSp + 6).sp

    val lineNumbersText = remember(text, showLineNumbers) {
        if (!showLineNumbers) {
            ""
        } else {
            val count = text.count { it == '\n' } + 1
            val digits = count.toString().length.coerceAtLeast(2)
            (1..count).joinToString("\n") { it.toString().padStart(digits, ' ') }
        }
    }

    Row(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(verticalScroll)
            .padding(vertical = 12.dp)
    ) {
        if (showLineNumbers && !wordWrap) {
            Text(
                text = lineNumbersText,
                fontFamily = FontFamily.Monospace,
                fontSize = fontSizeSp.sp,
                lineHeight = lineHeightSp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                textAlign = TextAlign.End,
                modifier = Modifier
                    .padding(start = 12.dp, end = 10.dp)
            )
        } else if (showLineNumbers) {
            Text(
                text = lineNumbersText,
                fontFamily = FontFamily.Monospace,
                fontSize = fontSizeSp.sp,
                lineHeight = lineHeightSp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                textAlign = TextAlign.End,
                modifier = Modifier
                    .padding(start = 12.dp, end = 10.dp)
            )
        }

        val editorHorizontalMod = if (!wordWrap) {
            Modifier.horizontalScroll(horizontalScroll)
        } else {
            Modifier
        }

        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = fontSizeSp.sp,
                lineHeight = lineHeightSp,
                color = MaterialTheme.colorScheme.onBackground
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .weight(1f)
                .then(editorHorizontalMod)
                .padding(
                    start = if (showLineNumbers) 2.dp else 14.dp,
                    end = 14.dp,
                    bottom = 64.dp
                )
        )
    }
}
