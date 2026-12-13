package dev.openlist.android.player.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import dev.openlist.android.ui.theme.BrandCyan
import dev.openlist.android.ui.theme.BrandIndigo
import dev.openlist.android.util.FormatUtils

@Composable
fun MusicMiniPlayerBar(
    state: MusicPlayerUiState,
    controller: MusicPlayerController,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack ?: return
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        onClick = { controller.setExpanded(true) },
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.linearGradient(listOf(BrandIndigo, BrandCyan))),
                    contentAlignment = Alignment.Center,
                ) {
                    if (track.artworkUrl.isNotBlank()) {
                        AsyncImage(
                            model = track.artworkUrl,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White)
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist.ifBlank { "OpenList Audio" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = { controller.previous() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous")
                }
                FilledIconButton(
                    onClick = { controller.togglePlayPause() },
                    modifier = Modifier.size(40.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = BrandIndigo),
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = Color.White,
                    )
                }
                IconButton(onClick = { controller.next() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next")
                }
                IconButton(onClick = { controller.stopAndDismiss() }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(18.dp))
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.5.dp),
                color = BrandCyan,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
fun FullScreenMusicPlayerOverlay(
    state: MusicPlayerUiState,
    controller: MusicPlayerController,
) {
    val track = state.currentTrack
    AnimatedVisibility(
        visible = state.isExpanded && track != null,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it }),
    ) {
        if (track == null) return@AnimatedVisibility
        var showQueue by remember { mutableStateOf(false) }
        var showTimerDialog by remember { mutableStateOf(false) }

        val infiniteTransition = rememberInfiniteTransition(label = "disc")
        val rotation by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "discRotation",
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0E1733), Color(0xFF070B16), Color(0xFF040710)),
                    ),
                )
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = { controller.setExpanded(false) }) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Collapse", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("NOW PLAYING", style = MaterialTheme.typography.labelSmall, color = BrandCyan)
                        Text(
                            text = "${state.currentIndex + 1} of ${state.queue.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f),
                        )
                    }
                    IconButton(onClick = { showQueue = !showQueue }) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Queue", tint = Color.White)
                    }
                }

                Spacer(Modifier.height(24.dp))

                // Album Art / Animated Disc
                Box(
                    modifier = Modifier
                        .size(260.dp)
                        .clip(CircleShape)
                        .background(Brush.sweepGradient(listOf(BrandIndigo, BrandCyan, Color(0xFF312E81), BrandIndigo)))
                        .padding(6.dp)
                        .clip(CircleShape)
                        .rotate(if (state.isPlaying) rotation else 0f),
                    contentAlignment = Alignment.Center,
                ) {
                    if (track.artworkUrl.isNotBlank()) {
                        AsyncImage(
                            model = track.artworkUrl,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Brush.radialGradient(listOf(Color(0xFF1E2D6B), Color(0xFF0B1026)))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Album, contentDescription = null, tint = BrandCyan, modifier = Modifier.size(110.dp))
                        }
                    }
                }

                Spacer(Modifier.height(28.dp))

                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" • "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(24.dp))

                // Seekbar
                var draggingPos by remember { mutableStateOf<Float?>(null) }
                val dur = state.durationMs.coerceAtLeast(1L).toFloat()
                Slider(
                    value = draggingPos ?: state.positionMs.toFloat().coerceIn(0f, dur),
                    onValueChange = { draggingPos = it },
                    onValueChangeFinished = {
                        draggingPos?.let { controller.seekTo(it.toLong()) }
                        draggingPos = null
                    },
                    valueRange = 0f..dur,
                    colors = SliderDefaults.colors(
                        thumbColor = BrandCyan,
                        activeTrackColor = BrandCyan,
                        inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                    ),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        FormatUtils.formatDuration((draggingPos?.toLong() ?: state.positionMs)),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                    Text(
                        FormatUtils.formatDuration(state.durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }

                Spacer(Modifier.height(16.dp))

                // Main Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { controller.toggleShuffle() }) {
                        Icon(
                            Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (state.shuffleEnabled) BrandCyan else Color.White.copy(alpha = 0.55f),
                        )
                    }
                    IconButton(onClick = { controller.previous() }, modifier = Modifier.size(54.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Prev", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(
                        onClick = { controller.togglePlayPause() },
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(BrandIndigo, BrandCyan))),
                    ) {
                        if (state.isBuffering) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
                        } else {
                            Icon(
                                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = Color.White,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                    }
                    IconButton(onClick = { controller.next() }, modifier = Modifier.size(54.dp)) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = { controller.cycleRepeatMode() }) {
                        val (icon, tint) = when (state.repeatMode) {
                            Player.REPEAT_MODE_ONE -> Icons.Rounded.RepeatOne to BrandCyan
                            Player.REPEAT_MODE_ALL -> Icons.Rounded.Repeat to BrandCyan
                            else -> Icons.Rounded.Repeat to Color.White.copy(alpha = 0.55f)
                        }
                        Icon(icon, contentDescription = "Repeat", tint = tint)
                    }
                }

                Spacer(Modifier.height(18.dp))

                // Extra Controls Row (Speed + Sleep Timer)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AssistChip(
                        onClick = {
                            val next = when {
                                state.playbackSpeed < 1.0f -> 1.0f
                                state.playbackSpeed < 1.25f -> 1.25f
                                state.playbackSpeed < 1.5f -> 1.5f
                                state.playbackSpeed < 2.0f -> 2.0f
                                else -> 0.75f
                            }
                            controller.setPlaybackSpeed(next)
                        },
                        label = { Text("${state.playbackSpeed}x", color = Color.White) },
                        leadingIcon = { Icon(Icons.Rounded.Speed, contentDescription = null, tint = BrandCyan, modifier = Modifier.size(16.dp)) },
                    )
                    Spacer(Modifier.width(12.dp))
                    AssistChip(
                        onClick = { showTimerDialog = true },
                        label = {
                            Text(
                                if (state.sleepTimerRemainingSec > 0) "${state.sleepTimerRemainingSec / 60}m left" else "Sleep Timer",
                                color = Color.White,
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = BrandCyan, modifier = Modifier.size(16.dp)) },
                    )
                }
            }

            if (showQueue) {
                ModalBottomSheet(
                    onDismissRequest = { showQueue = false },
                    containerColor = Color(0xFF10172A),
                    contentColor = Color.White,
                ) {
                    Text(
                        "Up Next (${state.queue.size})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                        itemsIndexed(state.queue) { idx, item ->
                            val active = idx == state.currentIndex
                            ListItem(
                                headlineContent = {
                                    Text(
                                        item.title,
                                        color = if (active) BrandCyan else Color.White,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                supportingContent = { Text(item.artist, color = Color.Gray) },
                                leadingContent = {
                                    Icon(
                                        if (active) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = if (active) BrandCyan else Color.Gray,
                                    )
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable {
                                    controller.skipToIndex(idx)
                                    showQueue = false
                                },
                            )
                        }
                    }
                }
            }

            if (showTimerDialog) {
                AlertDialog(
                    onDismissRequest = { showTimerDialog = false },
                    title = { Text("Sleep Timer") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Off", 15 to "15 minutes", 30 to "30 minutes", 45 to "45 minutes", 60 to "60 minutes").forEach { (mins, label) ->
                                TextButton(
                                    onClick = {
                                        controller.setSleepTimerMinutes(mins)
                                        showTimerDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showTimerDialog = false }) { Text("Close") }
                    },
                )
            }
        }
    }
}
