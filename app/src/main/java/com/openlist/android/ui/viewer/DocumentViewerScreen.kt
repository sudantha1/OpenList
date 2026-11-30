package com.openlist.android.ui.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Preview
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.material.icons.outlined.TextIncrease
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openlist.android.ui.components.MarkdownContent
import com.openlist.android.util.FileUtils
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

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = state.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.totalBytes > 0L) {
                            Text(
                                text = FileUtils.formatBytes(state.totalBytes) +
                                    if (state.isTruncated) " (First 512 KB preview)" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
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
                        IconButton(onClick = { viewModel.adjustFontSize(-1) }) {
                            Icon(Icons.Outlined.TextDecrease, contentDescription = "Decrease font size")
                        }
                        IconButton(onClick = { viewModel.adjustFontSize(1) }) {
                            Icon(Icons.Outlined.TextIncrease, contentDescription = "Increase font size")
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
                                    snackbarHostState.showSnackbar("Downloading '${state.fileName}' to Downloads/OpenList")
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = "Download")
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
                val lines = remember(state.displayedText) {
                    state.displayedText.replace("\r\n", "\n").lines()
                }
                val lineDigits = lines.size.toString().length.coerceAtLeast(2)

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
                                text = "Showing first 512 KB for smooth performance. Tap Download to save full file.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                        HorizontalDivider()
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
                                itemsIndexed(lines) { index, line ->
                                    Row(verticalAlignment = Alignment.Top) {
                                        if (state.showLineNumbers) {
                                            Text(
                                                text = (index + 1).toString().padStart(lineDigits, ' '),
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = state.fontSizeSp.sp,
                                                lineHeight = (state.fontSizeSp + 5).sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                                textAlign = TextAlign.End
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                        }
                                        Text(
                                            text = line.ifEmpty { " " },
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
}
