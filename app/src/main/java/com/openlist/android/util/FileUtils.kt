package com.openlist.android.util

import android.webkit.MimeTypeMap
import com.openlist.android.domain.model.BreadcrumbSegment
import com.openlist.android.domain.model.FileCategory
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.SortConfig
import com.openlist.android.domain.model.SortField
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object FileUtils {

    private val DISPLAY_DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    private val VIDEO_EXTS = setOf(
        "mp4", "mkv", "webm", "mov", "avi", "m4v", "ts", "mts", "m2ts",
        "flv", "wmv", "3gp", "mpg", "mpeg", "ogv", "m3u8"
    )

    private val AUDIO_EXTS = setOf(
        "mp3", "flac", "m4a", "aac", "wav", "ogg", "opus", "wma", "ape", "alac", "aiff"
    )

    private val IMAGE_EXTS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "svg", "ico"
    )

    /**
     * Bitmap-decodable image formats eligible for direct /d{urlEncodedFullPath} thumbnail fallback
     * via Coil (300x300 INEXACT + hardware bitmaps) when the server does not return item.thumb.
     */
    private val PREVIEWABLE_IMAGE_EXTS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif"
    )

    private val MARKDOWN_EXTS = setOf("md", "markdown", "mdx")

    private val CODE_TEXT_EXTS = setOf(
        "txt", "json", "log", "xml", "yaml", "yml", "toml", "ini", "conf", "cfg", "env",
        "properties", "csv", "tsv", "sql", "sh", "bash", "zsh", "bat", "ps1",
        "kt", "kts", "java", "py", "go", "rs", "c", "h", "cpp", "hpp", "cs",
        "js", "jsx", "ts", "tsx", "html", "htm", "css", "scss", "vue", "svelte",
        "php", "rb", "swift", "dart", "lua", "r", "gradle", "dockerfile", "makefile", "gitignore"
    )

    private val SUBTITLE_EXTS = setOf("srt", "vtt", "ass", "ssa", "ttml", "dfxp")

    private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "iso")

    fun normalizePath(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "/") return "/"
        val segments = trimmed.split('/').filter { it.isNotEmpty() && it != "." }
        val resolved = ArrayDeque<String>()
        for (seg in segments) {
            if (seg == "..") {
                if (resolved.isNotEmpty()) resolved.removeLast()
            } else {
                resolved.addLast(seg)
            }
        }
        return if (resolved.isEmpty()) "/" else "/" + resolved.joinToString("/")
    }

    fun joinPath(parent: String, childName: String): String {
        val cleanParent = normalizePath(parent)
        val cleanChild = childName.trim().trim('/')
        if (cleanChild.isEmpty()) return cleanParent
        return if (cleanParent == "/") "/$cleanChild" else "$cleanParent/$cleanChild"
    }

    fun parentPathOf(path: String): String {
        val norm = normalizePath(path)
        if (norm == "/") return "/"
        val idx = norm.lastIndexOf('/')
        return if (idx <= 0) "/" else norm.substring(0, idx)
    }

    fun breadcrumbsFor(path: String): List<Pair<String, String>> {
        val norm = normalizePath(path)
        val result = mutableListOf("Root" to "/")
        if (norm == "/") return result
        val parts = norm.trim('/').split('/')
        var current = ""
        for (part in parts) {
            current = "$current/$part"
            result.add(part to current)
        }
        return result
    }

    fun breadcrumbSegmentsFor(path: String): List<BreadcrumbSegment> {
        val norm = normalizePath(path)
        val result = mutableListOf(BreadcrumbSegment(label = "Root", path = "/"))
        if (norm == "/") return result
        val parts = norm.trim('/').split('/')
        var current = ""
        for (part in parts) {
            current = "$current/$part"
            result.add(BreadcrumbSegment(label = part, path = current))
        }
        return result
    }

    fun computeBadgeLabel(name: String, isDir: Boolean, category: FileCategory): String {
        if (isDir || category == FileCategory.FOLDER) return "DIR"
        val ext = name.substringAfterLast('.', "").trim().uppercase(Locale.US)
        if (ext.isNotEmpty() && ext.length <= 5 && ext != name.uppercase(Locale.US)) {
            return ext
        }
        return when (category) {
            FileCategory.VIDEO -> "VID"
            FileCategory.AUDIO -> "AUD"
            FileCategory.IMAGE -> "IMG"
            FileCategory.PDF -> "PDF"
            FileCategory.MARKDOWN -> "MD"
            FileCategory.CODE_TEXT -> "TXT"
            FileCategory.ARCHIVE -> "ZIP"
            FileCategory.APK -> "APK"
            FileCategory.SUBTITLE -> "SUB"
            else -> "FILE"
        }
    }

    fun buildFileItem(
        name: String,
        path: String,
        parentPath: String,
        size: Long,
        isDir: Boolean,
        modifiedEpochMs: Long,
        modifiedRaw: String,
        createdRaw: String = "",
        sign: String = "",
        thumb: String = "",
        rawType: Int = 0,
        category: FileCategory = classifyFile(name, isDir, rawType),
        hashInfo: String = ""
    ): FileItem {
        val formattedSize = if (isDir) "Folder" else formatBytes(size)
        val formattedModified = formatTimestamp(modifiedEpochMs)
        val listSubtitle = if (isDir) {
            if (formattedModified == "—") "Folder" else "Folder • $formattedModified"
        } else {
            if (formattedModified == "—") formattedSize else "$formattedSize • $formattedModified"
        }
        val actionSheetSubtitle = if (isDir) {
            "Folder • $formattedModified"
        } else {
            "$formattedSize • $formattedModified"
        }
        val searchSubtitle = if (isDir) parentPath else "$parentPath • $formattedSize"
        val badge = computeBadgeLabel(name, isDir, category)

        return FileItem(
            name = name,
            path = path,
            parentPath = parentPath,
            size = size,
            isDir = isDir,
            modifiedEpochMs = modifiedEpochMs,
            modifiedRaw = modifiedRaw,
            createdRaw = createdRaw,
            sign = sign,
            thumb = thumb,
            rawType = rawType,
            category = category,
            hashInfo = hashInfo,
            badgeLabel = badge,
            formattedSize = formattedSize,
            formattedModified = formattedModified,
            listSubtitle = listSubtitle,
            actionSheetSubtitle = actionSheetSubtitle,
            searchSubtitle = searchSubtitle
        )
    }

    /**
     * Encodes each segment of an OpenList path for URL paths (/d/... or File-Path header)
     * preserving '/' separators and using %20 instead of '+' so Go's url.PathUnescape decodes cleanly.
     */
    fun encodeUrlPath(path: String): String {
        val norm = normalizePath(path)
        if (norm == "/") return "/"
        return norm.split('/').joinToString("/") { segment ->
            if (segment.isEmpty()) {
                ""
            } else {
                URLEncoder.encode(segment, StandardCharsets.UTF_8.name())
                    .replace("+", "%20")
                    .replace("%7E", "~")
            }
        }
    }

    fun buildDirectUrl(serverUrl: String, filePath: String, sign: String): String {
        val base = serverUrl.trim().trimEnd('/')
        if (base.isEmpty()) return ""
        val encodedPath = encodeUrlPath(filePath)
        return if (sign.isNotBlank()) {
            val encodedSign = URLEncoder.encode(sign, StandardCharsets.UTF_8.name())
            "$base/d$encodedPath?sign=$encodedSign"
        } else {
            "$base/d$encodedPath"
        }
    }

    fun resolveUrl(serverUrl: String, candidateUrl: String): String {
        val trimmed = candidateUrl.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val base = serverUrl.trim().trimEnd('/')
        if (base.isEmpty()) return ""
        return if (trimmed.startsWith("/")) "$base$trimmed" else "$base/$trimmed"
    }

    /**
     * Thumbnail resolution policy:
     * 1. If server-provided [rawThumb] is non-empty, resolve relative/absolute URL against [serverUrl].
     * 2. Else if file is a previewable raster image (jpg/jpeg/png/webp/gif/bmp/heic/heif), construct
     *    {baseUrl}/d{urlEncodedFullPath} (including ?sign=... when signed) for downsampled 300x300 Coil loading.
     * 3. Else (including Videos without server thumbnails), return "" so UI shows clean vector fallback
     *    without downloading heavy video streams on the device.
     */
    fun resolveItemThumbnailUrl(
        serverUrl: String,
        fullPath: String,
        fileName: String,
        isDir: Boolean,
        rawThumb: String,
        sign: String = ""
    ): String {
        if (isDir) return ""
        val explicitThumb = resolveUrl(serverUrl, rawThumb)
        if (explicitThumb.isNotBlank()) return explicitThumb

        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext in PREVIEWABLE_IMAGE_EXTS && serverUrl.isNotBlank()) {
            return buildDirectUrl(serverUrl, fullPath, sign)
        }
        return ""
    }

    fun classifyFile(name: String, isDir: Boolean, apiType: Int): FileCategory {
        if (isDir || apiType == 1) return FileCategory.FOLDER
        val lowerName = name.lowercase(Locale.US)
        val ext = lowerName.substringAfterLast('.', "")

        if (ext == "pdf") return FileCategory.PDF
        if (ext in MARKDOWN_EXTS) return FileCategory.MARKDOWN
        if (ext in SUBTITLE_EXTS) return FileCategory.SUBTITLE
        if (ext == "apk") return FileCategory.APK
        if (ext in VIDEO_EXTS) return FileCategory.VIDEO
        if (ext in AUDIO_EXTS) return FileCategory.AUDIO
        if (ext in IMAGE_EXTS) return FileCategory.IMAGE
        if (ext in CODE_TEXT_EXTS || lowerName in setOf("dockerfile", "makefile", "license", "readme")) {
            return FileCategory.CODE_TEXT
        }
        if (ext in ARCHIVE_EXTS) return FileCategory.ARCHIVE

        return when (apiType) {
            2 -> FileCategory.VIDEO
            3 -> FileCategory.AUDIO
            4 -> FileCategory.CODE_TEXT
            5 -> FileCategory.IMAGE
            else -> FileCategory.OTHER
        }
    }

    fun isSubtitleFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in SUBTITLE_EXTS
    }

    fun subtitleMimeTypeFor(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
            "vtt" -> "text/vtt"
            "ass", "ssa" -> "text/x-ssa"
            "ttml", "dfxp" -> "application/ttml+xml"
            else -> "application/x-subrip"
        }
    }

    fun mimeTypeFor(name: String, category: FileCategory? = null): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return when (ext) {
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "flv" -> "video/x-flv"
            "ts", "mts", "m2ts" -> "video/mp2t"
            "m3u8" -> "application/x-mpegURL"
            "flac" -> "audio/flac"
            "opus" -> "audio/opus"
            "ape" -> "audio/x-ape"
            "md", "markdown" -> "text/markdown"
            "json" -> "application/json"
            "apk" -> "application/vnd.android.package-archive"
            "srt" -> "application/x-subrip"
            "vtt" -> "text/vtt"
            else -> when (category) {
                FileCategory.VIDEO -> "video/*"
                FileCategory.AUDIO -> "audio/*"
                FileCategory.IMAGE -> "image/*"
                FileCategory.PDF -> "application/pdf"
                FileCategory.MARKDOWN, FileCategory.CODE_TEXT -> "text/plain"
                else -> "application/octet-stream"
            }
        }
    }

    fun parseIsoTimestampMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        return try {
            OffsetDateTime.parse(raw).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try {
                Instant.parse(raw).toEpochMilli()
            } catch (_: Exception) {
                0L
            }
        }
    }

    fun formatTimestamp(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        return try {
            Instant.ofEpochMilli(epochMs)
                .atZone(ZoneId.systemDefault())
                .format(DISPLAY_DATE_FORMATTER)
        } catch (_: Exception) {
            "—"
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "—"
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unitIndex = -1
        while (value >= 1024.0 && unitIndex < units.lastIndex) {
            value /= 1024.0
            unitIndex++
        }
        return if (value >= 100.0) {
            String.format(Locale.US, "%.0f %s", value, units[unitIndex])
        } else if (value >= 10.0) {
            String.format(Locale.US, "%.1f %s", value, units[unitIndex])
        } else {
            String.format(Locale.US, "%.2f %s", value, units[unitIndex])
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        if (bytesPerSec < 1024L) return "$bytesPerSec B/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(remainingBytes: Long, speedBytesPerSec: Long): String {
        if (remainingBytes <= 0L || speedBytesPerSec <= 0L) return ""
        val totalSeconds = (remainingBytes / speedBytesPerSec).coerceAtLeast(1L)
        if (totalSeconds > 86_400L) return ">24h left"
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L -> "~${hours}h ${minutes}m left"
            minutes > 0L -> "~${minutes}m ${seconds}s left"
            else -> "~${seconds}s left"
        }
    }

    fun formatDurationMs(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L)) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatSignedSeekDeltaMs(deltaMs: Long): String {
        val sign = if (deltaMs >= 0L) "+" else "-"
        return "$sign${formatDurationMs(abs(deltaMs))}"
    }

    fun sortItems(items: List<FileItem>, config: SortConfig): List<FileItem> {
        val baseComparator = when (config.field) {
            SortField.NAME -> Comparator<FileItem> { a, b ->
                a.name.compareTo(b.name, ignoreCase = true)
            }
            SortField.SIZE -> Comparator<FileItem> { a, b ->
                val cmp = a.size.compareTo(b.size)
                if (cmp != 0) cmp else a.name.compareTo(b.name, ignoreCase = true)
            }
            SortField.MODIFIED -> Comparator<FileItem> { a, b ->
                val cmp = a.modifiedEpochMs.compareTo(b.modifiedEpochMs)
                if (cmp != 0) cmp else a.name.compareTo(b.name, ignoreCase = true)
            }
            SortField.TYPE -> Comparator<FileItem> { a, b ->
                val cmp = a.extension.compareTo(b.extension, ignoreCase = true)
                if (cmp != 0) cmp else a.name.compareTo(b.name, ignoreCase = true)
            }
        }
        val directed = if (config.ascending) baseComparator else baseComparator.reversed()
        return if (config.pinFoldersTop) {
            items.sortedWith { a, b ->
                if (a.isDir != b.isDir) {
                    if (a.isDir) -1 else 1
                } else {
                    directed.compare(a, b)
                }
            }
        } else {
            items.sortedWith(directed)
        }
    }
}
