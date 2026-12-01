package com.openlist.android.ui.gallery

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import com.openlist.android.domain.model.FileItem
import kotlin.math.abs

private val GalleryHairline = Color.White.copy(alpha = 0.08f)
private val GalleryPillSurface = Color(0xD9141923)
private val GalleryCyan = Color(0xFF38BDF8)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryViewerScreen(
    viewModel: GalleryViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val snackbarHostState = remember { SnackbarHostState() }
    var chromeVisible by remember { mutableStateOf(true) }
    var activeDismissDragFraction by remember { mutableFloatStateOf(0f) }

    // Edge-to-edge system bar synchronization on pure #000000 canvas
    LaunchedEffect(chromeVisible) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (chromeVisible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val window = (view.context as? Activity)?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is GalleryEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is GalleryEvent.CopyTextToClipboard -> {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(event.label, event.text))
                }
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
            CircularProgressIndicator(color = GalleryCyan)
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
        activeDismissDragFraction = 0f
        viewModel.preloadAround(pagerState.currentPage)
    }

    val currentItem = state.images.getOrNull(pagerState.currentPage) ?: state.images.first()
    val backdropAlpha = (1f - activeDismissDragFraction * 0.55f).coerceIn(0.35f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = backdropAlpha))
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
                onSingleTap = { chromeVisible = !chromeVisible },
                onDismissProgress = { fraction -> activeDismissDragFraction = fraction },
                onDismiss = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onBack()
                }
            )
        }

        // Floating Translucent Top Bar: Back, Filename, Counter ("3 / 24"), and Info ("i") Button
        AnimatedVisibility(
            visible = chromeVisible && activeDismissDragFraction < 0.08f,
            enter = fadeIn(tween(160)) + slideInVertically(
                initialOffsetY = { -it / 2 },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
            exit = fadeOut(tween(140)) + slideOutVertically(
                targetOffsetY = { -it / 2 },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xD9000000), Color.Transparent))
                    )
                    .systemBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(GalleryPillSurface)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentItem.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} / ${state.images.size} • ${currentItem.formattedSize}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8)
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                IconButton(
                    onClick = { viewModel.openExifInfo(currentItem) },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(GalleryPillSurface)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Image Info",
                        tint = Color.White
                    )
                }
            }
        }

        // Floating Translucent Bottom Action Pill: Save, Share, Copy Direct Link
        AnimatedVisibility(
            visible = chromeVisible && activeDismissDragFraction < 0.08f,
            enter = fadeIn(tween(160)) + slideInVertically(
                initialOffsetY = { it },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
            exit = fadeOut(tween(140)) + slideOutVertically(
                targetOffsetY = { it },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = GalleryPillSurface,
                border = BorderStroke(1.dp, GalleryHairline)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GalleryPillAction(
                        icon = Icons.Outlined.Download,
                        label = "Save",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.saveImageToDevice(currentItem)
                        }
                    )
                    GalleryPillAction(
                        icon = Icons.Outlined.Share,
                        label = if (state.isSharing) "Preparing…" else "Share",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.shareImage(context, currentItem)
                        }
                    )
                    GalleryPillAction(
                        icon = Icons.Outlined.Link,
                        label = "Copy Link",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.copyDirectLink(currentItem)
                        }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .systemBarsPadding()
                .padding(bottom = 86.dp)
        )
    }

    // Image & EXIF Metadata BottomSheet
    state.infoSheet?.let { info ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::closeExifInfo,
            sheetState = sheetState,
            containerColor = Color(0xFF141923),
            contentColor = Color.White,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Image Details",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                HorizontalDivider(color = GalleryHairline)

                MetadataRow("File Name", info.item.name)
                MetadataRow(
                    label = "Resolution",
                    value = when {
                        info.resolution.isNotBlank() -> info.resolution
                        info.isLoadingExif -> "Inspecting dimensions…"
                        else -> "—"
                    }
                )
                MetadataRow("File Size", info.item.formattedSize)
                MetadataRow("Modified", info.item.formattedModified)
                MetadataRow("Path", info.item.path, monospace = true)
                if (info.provider.isNotBlank()) {
                    MetadataRow("Storage Driver", info.provider)
                }

                if (info.isLoadingExif) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        CircularProgressIndicator(
                            color = GalleryCyan,
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Reading resolution & EXIF metadata…",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8)
                        )
                    }
                } else if (info.exifEntries.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    HorizontalDivider(color = GalleryHairline)
                    Text(
                        text = "Camera EXIF",
                        style = MaterialTheme.typography.titleSmall,
                        color = GalleryCyan
                    )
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
    onSingleTap: () -> Unit,
    onDismissProgress: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val dismissThresholdPx = remember(density) { with(density) { 150.dp.toPx() } }

    var targetScale by remember(item.path) { mutableFloatStateOf(1f) }
    var offset by remember(item.path) { mutableStateOf(Offset.Zero) }
    var dismissDragY by remember(item.path) { mutableFloatStateOf(0f) }
    var containerSize by remember { mutableStateOf(IntSize(1, 1)) }

    LaunchedEffect(isActivePage) {
        if (!isActivePage) {
            targetScale = 1f
            offset = Offset.Zero
            dismissDragY = 0f
        }
    }

    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "galleryZoomScale"
    )
    val animatedDismissY by animateFloatAsState(
        targetValue = dismissDragY,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "galleryDismissY"
    )

    val thumbKey = "thumb300_${item.path}_${item.modifiedEpochMs}"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(item.path) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapPos ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (targetScale > 1.05f) {
                            targetScale = 1f
                            offset = Offset.Zero
                        } else {
                            val newScale = 2.5f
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
            .pointerInput(item.path, dismissThresholdPx) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var verticalDismissActive = false
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }

                        if (pointerCount >= 2 || targetScale > 1.02f) {
                            verticalDismissActive = false
                            if (dismissDragY != 0f) {
                                dismissDragY = 0f
                                onDismissProgress(0f)
                            }
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroidSize = event.calculateCentroidSize(useCurrent = false)

                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val nextScale = (targetScale * zoomChange).coerceIn(1f, 5f)
                                if ((targetScale < 4.95f && nextScale >= 5f) ||
                                    (targetScale > 1.03f && nextScale <= 1f)
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                val maxX = (containerSize.width * (nextScale - 1f)) / 2f
                                val maxY = (containerSize.height * (nextScale - 1f)) / 2f
                                val candidateX = offset.x + panChange.x
                                val candidateY = offset.y + panChange.y

                                val hitHorizontalBound = pointerCount == 1 &&
                                    nextScale > 1.02f &&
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

                                if (pointerCount >= 2 || (!hitHorizontalBound && centroidSize >= 0f)) {
                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) {
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        } else if (pointerCount == 1 && targetScale <= 1.02f) {
                            val pan = event.calculatePan()
                            if (!verticalDismissActive && pan.y > 10f && abs(pan.y) > abs(pan.x) * 1.3f) {
                                verticalDismissActive = true
                            }
                            if (verticalDismissActive) {
                                dismissDragY = (dismissDragY + pan.y).coerceAtLeast(0f)
                                val frac = (dismissDragY / (dismissThresholdPx * 1.6f)).coerceIn(0f, 1f)
                                onDismissProgress(frac)
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (verticalDismissActive) {
                        if (dismissDragY >= dismissThresholdPx) {
                            onDismiss()
                        } else {
                            dismissDragY = 0f
                            onDismissProgress(0f)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val dismissScaleFactor = (1f - (animatedDismissY / 1600f)).coerceIn(0.80f, 1f)
        val graphicsMod = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = animatedScale * dismissScaleFactor
                scaleY = animatedScale * dismissScaleFactor
                translationX = offset.x
                translationY = offset.y + animatedDismissY
            }

        // Layer 1: Instant cached 300x300 thumbnail preview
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

        // Layer 2: Full-resolution image
        if (!fullResUrl.isNullOrBlank()) {
            val fullResRequest = remember(context, fullResUrl, thumbKey) {
                ImageRequest.Builder(context)
                    .data(fullResUrl)
                    .placeholderMemoryCacheKey(thumbKey)
                    .size(Size.ORIGINAL)
                    .allowHardware(true)
                    .crossfade(160)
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
                color = GalleryCyan,
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

@Composable
private fun GalleryPillAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge
        )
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
            color = Color(0xFF94A3B8)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif
            )
        )
    }
}
