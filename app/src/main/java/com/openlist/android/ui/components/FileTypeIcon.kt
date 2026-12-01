package com.openlist.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.openlist.android.domain.model.FileCategory
import com.openlist.android.domain.model.FileItem

@Composable
fun FileThumbnailOrIcon(
    item: FileItem,
    size: Dp = 44.dp,
    cornerRadius: Dp = 10.dp,
    modifier: Modifier = Modifier
) {
    val (icon, tint) = iconAndColorFor(item.category)
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val bgColor = remember(tint) { tint.copy(alpha = 0.14f) }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = item.name,
            tint = tint,
            modifier = Modifier.size(size * 0.54f)
        )

        if (item.thumb.isNotBlank() && !item.isDir) {
            val context = LocalContext.current
            val targetPx = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(96) }
            val imageRequest = remember(context, item.thumb, item.path, item.modifiedEpochMs, targetPx) {
                val cacheKey = "thumb_${item.path}_${item.modifiedEpochMs}"
                ImageRequest.Builder(context)
                    .data(item.thumb)
                    .size(targetPx)
                    .precision(Precision.INEXACT)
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

fun iconAndColorFor(category: FileCategory): Pair<ImageVector, Color> = when (category) {
    FileCategory.FOLDER -> Icons.Outlined.Folder to Color(0xFF38BDF8)
    FileCategory.VIDEO -> Icons.Outlined.Movie to Color(0xFF818CF8)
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
