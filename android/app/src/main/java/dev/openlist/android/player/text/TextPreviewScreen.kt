package dev.openlist.android.player.text

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TextPreviewDialog(
    fileName: String,
    content: String?,
    isLoading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var wrapLines by remember { mutableStateOf(true) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close")
                        }
                    },
                    actions = {
                        IconButton(onClick = { wrapLines = !wrapLines }) {
                            Icon(Icons.Rounded.WrapText, contentDescription = "Toggle Wrap")
                        }
                        if (!content.isNullOrEmpty()) {
                            IconButton(onClick = { clipboard.setText(AnnotatedString(content)) }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy")
                            }
                        }
                    },
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isLoading -> CircularProgressIndicator()
                    error != null -> Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
                    else -> {
                        val vScroll = rememberScrollState()
                        val hScroll = rememberScrollState()
                        SelectionContainer {
                            Text(
                                text = content.orEmpty(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(vScroll)
                                    .then(if (wrapLines) Modifier else Modifier.horizontalScroll(hScroll))
                                    .padding(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
