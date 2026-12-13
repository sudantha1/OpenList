package org.openlist.mobile

import android.net.Uri
import java.util.Locale

object MediaLinks {
    enum class Kind { VIDEO, AUDIO, PHOTO }
    private val video = setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "3gp", "ts", "m3u8", "mpd")
    private val audio = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "wma", "mid")
    private val image = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "avif", "heic")

    fun kind(uri: Uri): Kind? {
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
        val ext = path.substringAfterLast('.', "")
        return when {
            ext in video || uri.getQueryParameter("mime")?.startsWith("video/") == true -> Kind.VIDEO
            ext in audio || uri.getQueryParameter("mime")?.startsWith("audio/") == true -> Kind.AUDIO
            ext in image || uri.getQueryParameter("mime")?.startsWith("image/") == true -> Kind.PHOTO
            else -> null
        }
    }
}
