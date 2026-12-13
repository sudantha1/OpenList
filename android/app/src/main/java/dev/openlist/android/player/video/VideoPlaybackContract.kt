package dev.openlist.android.player.video

import android.content.Context
import android.content.Intent
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class VideoSubtitleSource(
    val uri: String,
    val label: String,
    val mimeType: String = "",
)

@Serializable
data class VideoQueueItem(
    val title: String,
    val remotePath: String,
    val streamUrl: String,
    val fallbackProxyUrl: String = "",
    val thumbUrl: String = "",
    val sizeBytes: Long = 0L,
    val mediaItemId: Long = 0L,
    val subtitles: List<VideoSubtitleSource> = emptyList(),
)

@Serializable
data class VideoLaunchPayload(
    val serverId: String,
    val authToken: String,
    val items: List<VideoQueueItem>,
    val startIndex: Int = 0,
    val headers: Map<String, String> = emptyMap(),
)

object VideoPlayerLauncher {
    const val EXTRA_PAYLOAD = "openlist_video_payload"
    private val json = Json { ignoreUnknownKeys = true }

    fun launch(context: Context, payload: VideoLaunchPayload) {
        val intent = Intent(context, OpenListPlayerActivity::class.java).apply {
            putExtra(EXTRA_PAYLOAD, json.encodeToString(payload))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun decode(intent: Intent?): VideoLaunchPayload? {
        val raw = intent?.getStringExtra(EXTRA_PAYLOAD) ?: return null
        return runCatching { json.decodeFromString<VideoLaunchPayload>(raw) }.getOrNull()
    }
}
