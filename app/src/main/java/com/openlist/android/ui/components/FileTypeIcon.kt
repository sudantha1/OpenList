package com.openlist.android.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.openlist.android.domain.model.FileCategory
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.PlaybackResumeInfo
import com.openlist.android.ui.theme.OpenListDesign

@Composable
fun FileThumbnailOrIcon(
    item: FileItem,
    size: Dp = 52.dp,
    cornerRadius: Dp = 12.dp,
    showHairlineBorder: Boolean = true,
    modifier: Modifier = Modifier
) {
    val (icon, tint) = iconAndColorFor(item.category)
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val bgColor = remember(tint) { tint.copy(alpha = 0.12f) }
    val hairlineColor = OpenListDesign.hairlineColor

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bgColor)
            .then(
                if (showHairlineBorder) {
                    Modifier.border(width = 1.dp, color = hairlineColor, shape = shape)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = item.name,
            tint = tint,
            modifier = Modifier.size(size * 0.48f)
        )

        if (item.thumb.isNotBlank() && !item.isDir) {
            val context = LocalContext.current
            val cacheKey = item.deterministicCacheKey()
            val imageRequest = remember(context, item.thumb, cacheKey) {
                ImageRequest.Builder(context)
                    .data(item.thumb)
                    .size(256, 256)
                    .precision(Precision.INEXACT)
                    .bitmapConfig(Bitmap.Config.RGB_565)
                    .allowHardware(true)
                    .crossfade(120)
                    .memoryCacheKey(cacheKey)
                    .diskCacheKey(cacheKey)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun GridFilePreviewHeader(
    item: FileItem,
    isSelected: Boolean,
    resumeInfo: PlaybackResumeInfo?,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (icon, tint) = iconAndColorFor(item.category)
    val bgColor = remember(tint) { tint.copy(alpha = 0.11f) }
    val context = LocalContext.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 11f)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = item.name,
            tint = tint,
            modifier = Modifier.size(42.dp)
        )

        if (item.thumb.isNotBlank() && !item.isDir) {
            val cacheKey = item.deterministicCacheKey()
            val imageRequest = remember(context, item.thumb, cacheKey) {
                ImageRequest.Builder(context)
                    .data(item.thumb)
                    .size(256, 256)
                    .precision(Precision.INEXACT)
                    .bitmapConfig(Bitmap.Config.RGB_565)
                    .allowHardware(true)
                    .crossfade(120)
                    .memoryCacheKey(cacheKey)
                    .diskCacheKey(cacheKey)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Subtle bottom gradient scrim for clean visual depth without shadow overdraw
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(38.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.50f))
                    )
                )
        )

        // Top-left selection check OR translucent file-type pill badge
        if (isSelected) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color(0xE60B0E14))
            )
        } else if (item.badgeLabel.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0xA60B0E14),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
            ) {
                Text(
                    text = item.badgeLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (item.isDir) tint else Color(0xFFE2E8F0),
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }

        // Trailing top-right compact menu button
        IconButton(
            onClick = onMenuClick,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0x660B0E14))
        ) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = "More options",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }

        // Saved video/audio resume progress bar along bottom edge
        if (resumeInfo != null && resumeInfo.durationMs > 0L) {
            LinearProgressIndicator(
                progress = { resumeInfo.progressFraction },
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.White.copy(alpha = 0.22f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
            )
        }
    }
}

fun iconAndColorFor(category: FileCategory): Pair<ImageVector, Color> = when (category) {
    FileCategory.FOLDER -> Icons.Outlined.Folder to Color(0xFF38BDF8)
    FileCategory.VIDEO -> Icons.Outlined.Movie to Color(0xFF6366F1)
    FileCategory.AUDIO -> Icons.Outlined.AudioFile to Color(0xFFF472B6)
    FileCategory.IMAGE -> Icons.Outlined.Image to Color(0xFF34D399)
    FileCategory.PDF -> Icons.Outlined.PictureAsPdf to Color(0xFFF87171)
    FileCategory.MARKDOWN -> Icons.Outlined.Description to Color(0xFF60A5FA)
    FileCategory.CODE_TEXT -> Icons.Outlined.Code to Color(0xFFFBBF24)
    FileCategory.ARCHIVE -> Icons.Outlined.FolderZip to Color(0xFFA78BFA)
    FileCategory.APK -> Icons.Outlined.Android to Color(0xFF4ADE80)
    FileCategory.SUBTITLE -> Icons.Outlined.Subtitles to Color(0xFF2DD4BF)
    FileCategory.OTHER -> Icons.Outlined.InsertDriveFile to Color(0xFF94A3B8)
}
