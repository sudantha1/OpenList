package com.openlist.android.ui.gallery

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import com.openlist.android.domain.model.FileItem
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryViewerScreen(
    viewModel: GalleryViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var chromeVisible by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is GalleryEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is GalleryEvent.ShareImageUri -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = event.mimeType
                        putExtra(Intent.EXTRA_STREAM, event.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share ${event.fileName}"))
                }
            }
        }
    }

    if (state.isLoadingList) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color(0xFF38BDF8))
        }
        return
    }

    if (state.images.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Text("No images found in directory", color = Color.White)
        }
        return
    }

    val pagerState = rememberPagerState(
        initialPage = state.initialIndex.coerceIn(0, state.images.lastIndex),
        pageCount = { state.images.size }
    )

    LaunchedEffect(pagerState.currentPage) {
        viewModel.preloadAround(pagerState.currentPage)
    }

    val currentItem = state.images.getOrNull(pagerState.currentPage) ?: state.images.first()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            key = { pageIdx -> state.images[pageIdx].name },
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { pageIdx ->
            val item = state.images[pageIdx]
            val fullResUrl = state.resolvedUrls[item.path]
            ZoomableProgressiveImage(
                item = item,
                fullResUrl = fullResUrl,
                isActivePage = pageIdx == pagerState.currentPage,
                onSingleTap = { chromeVisible = !chromeVisible }
            )
        }

        // Top overlay bar
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))
                    )
                    .systemBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentItem.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} / ${state.images.size} · ${currentItem.formattedSize}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFCBD5E1)
                    )
                }
            }
        }

        // Bottom overlay actions (Save, Share, EXIF/Info)
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))
                    )
                    .systemBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GalleryActionItem(
                    icon = Icons.Outlined.Download,
                    label = "Save",
                    onClick = { viewModel.saveImageToDevice(currentItem) }
                )
                GalleryActionItem(
                    icon = Icons.Outlined.Share,
                    label = if (state.isSharing) "Preparing…" else "Share",
                    onClick = { viewModel.shareImage(context, currentItem) }
                )
                GalleryActionItem(
                    icon = Icons.Outlined.Info,
                    label = "EXIF & Info",
                    onClick = { viewModel.openExifInfo(currentItem) }
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .systemBarsPadding()
                .padding(bottom = 80.dp)
        )
    }

    // EXIF & File Metadata Bottom Sheet
    state.infoSheet?.let { info ->
        ModalBottomSheet(onDismissRequest = viewModel::closeExifInfo) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Image & EXIF Details", style = MaterialTheme.typography.titleLarge)
                HorizontalDivider()

                MetadataRow("File Name", info.item.name)
                MetadataRow("Path", info.item.path, monospace = true)
                MetadataRow("File Size", info.item.formattedSize)
                MetadataRow("Modified", info.item.formattedModified)
                if (info.provider.isNotBlank()) {
                    MetadataRow("Storage Driver", info.provider)
                }
                if (info.item.hashInfo.isNotBlank() && info.item.hashInfo != "{}") {
                    MetadataRow("Hashes", info.item.hashInfo, monospace = true)
                }

                if (info.isLoadingExif) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Reading EXIF metadata…", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (info.exifEntries.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    HorizontalDivider()
                    Text("Camera EXIF", style = MaterialTheme.typography.titleSmall)
                    info.exifEntries.forEach { (key, value) ->
                        MetadataRow(key, value)
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableProgressiveImage(
    item: FileItem,
    fullResUrl: String?,
    isActivePage: Boolean,
    onSingleTap: () -> Unit
) {
    val context = LocalContext.current
    var targetScale by remember(item.path) { mutableFloatStateOf(1f) }
    var offset by remember(item.path) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize(1, 1)) }

    // Reset zoom when user swipes away from page
    LaunchedEffect(isActivePage) {
        if (!isActivePage) {
            targetScale = 1f
            offset = Offset.Zero
        }
    }

    val animatedScale by animateFloatAsState(targetValue = targetScale, label = "galleryScale")
    val thumbKey = "thumb_${item.path}_${item.modifiedEpochMs}"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(item.path) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapPos ->
                        if (targetScale > 1.05f) {
                            targetScale = 1f
                            offset = Offset.Zero
                        } else {
                            val newScale = 2.6f
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                            val maxX = (containerSize.width * (newScale - 1f)) / 2f
                            val maxY = (containerSize.height * (newScale - 1f)) / 2f
                            offset = Offset(
                                x = ((center.x - tapPos.x) * (newScale - 1f)).coerceIn(-maxX, maxX),
                                y = ((center.y - tapPos.y) * (newScale - 1f)).coerceIn(-maxY, maxY)
                            )
                            targetScale = newScale
                        }
                    }
                )
            }
            .pointerInput(item.path) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        if (pointerCount >= 2 || targetScale > 1.01f) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroidSize = event.calculateCentroidSize(useCurrent = false)

                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val nextScale = (targetScale * zoomChange).coerceIn(1f, 5f)
                                val maxX = (containerSize.width * (nextScale - 1f)) / 2f
                                val maxY = (containerSize.height * (nextScale - 1f)) / 2f
                                val candidateX = offset.x + panChange.x
                                val candidateY = offset.y + panChange.y

                                val hitHorizontalBound = pointerCount == 1 &&
                                    nextScale > 1.01f &&
                                    abs(panChange.x) > abs(panChange.y) &&
                                    (candidateX > maxX + 4f || candidateX < -maxX - 4f)

                                targetScale = nextScale
                                offset = if (nextScale <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    Offset(
                                        x = candidateX.coerceIn(-maxX, maxX),
                                        y = candidateY.coerceIn(-maxY, maxY)
                                    )
                                }

                                // Only consume single-finger drags if still panning inside image bounds,
                                // allowing HorizontalPager to swipe smoothly at edges or at 1x zoom!
                                if (pointerCount >= 2 || (!hitHorizontalBound && centroidSize >= 0f)) {
                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) {
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val graphicsMod = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
                translationX = offset.x
                translationY = offset.y
            }

        // Layer 1: Instant cached thumbnail preview
        if (item.thumb.isNotBlank()) {
            val thumbRequest = remember(context, item.thumb, thumbKey) {
                ImageRequest.Builder(context)
                    .data(item.thumb)
                    .allowHardware(true)
                    .memoryCacheKey(thumbKey)
                    .diskCacheKey(thumbKey)
                    .build()
            }
            AsyncImage(
                model = thumbRequest,
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                modifier = graphicsMod
            )
        }

        // Layer 2: Progressive full-resolution raw_url
        if (!fullResUrl.isNullOrBlank()) {
            val fullResRequest = remember(context, fullResUrl, thumbKey) {
                ImageRequest.Builder(context)
                    .data(fullResUrl)
                    .placeholderMemoryCacheKey(thumbKey)
                    .size(Size.ORIGINAL)
                    .allowHardware(true)
                    .crossfade(200)
                    .build()
            }
            AsyncImage(
                model = fullResRequest,
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                modifier = graphicsMod
            )
        } else {
            CircularProgressIndicator(
                color = Color(0xFF38BDF8),
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

@Composable
private fun GalleryActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 12.dp)
    ) {
        IconButton(onClick = onClick) {
            Icon(icon, contentDescription = label, tint = Color.White)
        }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun MetadataRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif
            )
        )
    }
}
