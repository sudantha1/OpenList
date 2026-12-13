package dev.openlist.android.util

import java.text.DecimalFormat
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object FormatUtils {
    private val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return "${DecimalFormat("#,##0.#").format(value)} ${units[digitGroups]}"
    }

    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "00:00"
        val totalSeconds = ms / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatIsoDateShort(iso: String): String {
        if (iso.isBlank()) return ""
        return iso.replace("T", " ").substringBefore(".").substringBefore("Z").take(16)
    }

    fun joinPath(parent: String, name: String): String {
        val cleanParent = parent.trimEnd('/')
        val cleanName = name.trimStart('/')
        return if (cleanParent.isEmpty()) "/$cleanName" else "$cleanParent/$cleanName"
    }

    fun parentPath(path: String): String {
        val trimmed = path.trimEnd('/')
        if (trimmed.isEmpty() || trimmed == "/") return "/"
        return trimmed.substringBeforeLast('/', "").ifEmpty { "/" }
    }
}
