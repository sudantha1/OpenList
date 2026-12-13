package dev.openlist.android.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.openlist.android.data.model.ShareItem
import dev.openlist.android.data.model.TaskInfo
import dev.openlist.android.data.model.TaskQueueType
import dev.openlist.android.data.network.OpenListApiClient
import dev.openlist.android.ui.theme.BrandCyan
import dev.openlist.android.ui.theme.BrandEmerald
import dev.openlist.android.ui.theme.BrandRose
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TasksAndSharesScreen(
    apiClient: OpenListApiClient,
    onSnackbar: (String) -> Unit,
) {
    var topSection by remember { mutableIntStateOf(0) } // 0 = Tasks, 1 = Shares

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (topSection == 0) "Task Queues" else "My Shares", fontWeight = FontWeight.Bold) },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                SegmentedButton(selected = topSection == 0, onClick = { topSection = 0 }, shape = SegmentedButtonDefaults.itemShape(0, 2)) {
                    Text("Tasks")
                }
                SegmentedButton(selected = topSection == 1, onClick = { topSection = 1 }, shape = SegmentedButtonDefaults.itemShape(1, 2)) {
                    Text("Shares")
                }
            }

            if (topSection == 0) {
                TasksTabContent(apiClient = apiClient, onSnackbar = onSnackbar)
            } else {
                SharesTabContent(apiClient = apiClient, onSnackbar = onSnackbar)
            }
        }
    }
}

@Composable
private fun TasksTabContent(apiClient: OpenListApiClient, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var selectedQueue by remember { mutableStateOf(TaskQueueType.OFFLINE_DOWNLOAD) }
    var showDone by remember { mutableStateOf(false) }
    var tasks by remember { mutableStateOf<List<TaskInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    suspend fun fetchTasks() {
        tasks = apiClient.listTasks(selectedQueue, done = showDone)
        loading = false
    }

    // Auto-poll live tasks every 3 seconds when viewing undone queue
    LaunchedEffect(selectedQueue, showDone, apiClient.serverId) {
        loading = true
        while (true) {
            fetchTasks()
            delay(if (showDone) 10_000L else 3_000L)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(TaskQueueType.entries) { q ->
                FilterChip(selected = selectedQueue == q, onClick = { selectedQueue = q }, label = { Text(q.label) })
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !showDone, onClick = { showDone = false }, label = { Text("Active") })
                FilterChip(selected = showDone, onClick = { showDone = true }, label = { Text("Completed") })
            }
            if (showDone && tasks.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (selectedQueue.allowRetry) {
                        TextButton(onClick = {
                            scope.launch {
                                runCatching { apiClient.retryFailedTasks(selectedQueue) }
                                    .onSuccess { onSnackbar("Retrying failed tasks"); fetchTasks() }
                            }
                        }) { Text("Retry Failed") }
                    }
                    TextButton(onClick = {
                        scope.launch {
                            runCatching { apiClient.clearDoneTasks(selectedQueue) }
                                .onSuccess { onSnackbar("Cleared completed tasks"); fetchTasks() }
                        }
                    }) { Text("Clear Done") }
                }
            }
        }

        if (loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (tasks.isEmpty() && !loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No tasks in ${selectedQueue.label}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(tasks, key = { it.id }) { task ->
                    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    task.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                AssistChip(onClick = {}, label = { Text(task.stateLabel) })
                            }
                            if (task.status.isNotBlank()) {
                                Text(task.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val pct = (task.progress / 100.0).toFloat().coerceIn(0f, 1f)
                            LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth(), color = BrandCyan)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${"%.1f".format(task.progress)}% • ${task.creator}", style = MaterialTheme.typography.labelSmall)
                                Row {
                                    if (!showDone) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                runCatching { apiClient.cancelTask(selectedQueue, task.id) }
                                                    .onSuccess { fetchTasks() }
                                            }
                                        }) { Text("Cancel", color = BrandRose) }
                                    } else {
                                        if (selectedQueue.allowRetry && task.state != 2) {
                                            TextButton(onClick = {
                                                scope.launch {
                                                    runCatching { apiClient.retryTask(selectedQueue, task.id) }
                                                        .onSuccess { fetchTasks() }
                                                }
                                            }) { Text("Retry") }
                                        }
                                        TextButton(onClick = {
                                            scope.launch {
                                                runCatching { apiClient.deleteTask(selectedQueue, task.id) }
                                                    .onSuccess { fetchTasks() }
                                            }
                                        }) { Text("Delete", color = BrandRose) }
                                    }
                                }
                            }
                            if (task.error.isNotBlank()) {
                                Text(task.error, color = BrandRose, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SharesTabContent(apiClient: OpenListApiClient, onSnackbar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var shares by remember { mutableStateOf<List<ShareItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    fun loadShares() {
        scope.launch {
            loading = true
            runCatching { apiClient.listShares() }
                .onSuccess { shares = it.content.orEmpty() }
                .onFailure { onSnackbar("Shares error: ${it.message}") }
            loading = false
        }
    }

    LaunchedEffect(apiClient.serverId) { loadShares() }

    if (loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    if (shares.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No active shares. Create one from any file or folder!", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(shares, key = { it.id }) { share ->
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                share.remark.ifBlank { share.files.firstOrNull() ?: share.id },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "ID: ${share.id} • Views: ${share.accessed}${if (share.maxAccessed > 0) "/${share.maxAccessed}" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = !share.disabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    runCatching { apiClient.setShareEnabled(share.id, enabled) }
                                        .onSuccess { loadShares() }
                                }
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = {
                            val url = apiClient.buildShareUrl(share.id)
                            clipboard.setText(AnnotatedString(url))
                            onSnackbar("Copied $url")
                        }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Link")
                        }
                        OutlinedButton(onClick = {
                            scope.launch {
                                runCatching { apiClient.deleteShare(share.id) }
                                    .onSuccess { onSnackbar("Deleted share"); loadShares() }
                            }
                        }) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = BrandRose, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", color = BrandRose)
                        }
                    }
                }
            }
        }
    }
}
