package dev.openlist.android.player.video

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.media.MediaFormat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import dev.openlist.android.data.cache.SmartCacheManager
import dev.openlist.android.data.prefs.AudioDecoderMode
import dev.openlist.android.data.prefs.VideoDecoderMode
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderMode as NextLibDecoderMode
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegMediaSourceFactory
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegSubtitleExtractorsFactory
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.withFfmpegSubtitles
import okhttp3.OkHttpClient
import org.mozilla.universalchardet.UniversalDetector
import java.io.File
import java.nio.charset.Charset

object PlayerMediaMetadataKeys {
    const val REMOTE_PATH = "ol_remote_path"
    const val SERVER_ID = "ol_server_id"
    const val MEDIA_ITEM_ID = "ol_media_item_id"
    const val AUTH_TOKEN = "ol_auth_token"
    const val FFMPEG_EXTRACTION = "ol_ffmpeg_extraction"
    const val VIDEO_DECODER_MODE = "ol_video_decoder_mode"
    const val AUDIO_DECODER_MODE = "ol_audio_decoder_mode"
}

fun VideoDecoderMode.toNextLibMode(): NextLibDecoderMode = when (this) {
    VideoDecoderMode.AUTO -> NextLibDecoderMode.AUTO
    VideoDecoderMode.HARDWARE, VideoDecoderMode.HW_PLUS -> NextLibDecoderMode.SYSTEM
    VideoDecoderMode.FFMPEG -> NextLibDecoderMode.FFMPEG
}

fun AudioDecoderMode.toNextLibMode(): NextLibDecoderMode = when (this) {
    AudioDecoderMode.AUTO -> NextLibDecoderMode.AUTO
    AudioDecoderMode.HARDWARE -> NextLibDecoderMode.SYSTEM
    AudioDecoderMode.FFMPEG -> NextLibDecoderMode.FFMPEG
}

val MediaItem.usesFfmpegExtractor: Boolean
    get() {
        val config = localConfiguration ?: return false
        val extras = mediaMetadata.extras ?: return false
        val flag = extras.getBoolean(PlayerMediaMetadataKeys.FFMPEG_EXTRACTION, false)
        return flag && config.drmConfiguration == null &&
            Util.inferContentType(config.uri, config.mimeType) == C.CONTENT_TYPE_OTHER
    }

val MediaItem.authToken: String
    get() = mediaMetadata.extras?.getString(PlayerMediaMetadataKeys.AUTH_TOKEN).orEmpty()

val MediaItem.remotePath: String
    get() = mediaMetadata.extras?.getString(PlayerMediaMetadataKeys.REMOTE_PATH).orEmpty()

val MediaItem.serverId: String
    get() = mediaMetadata.extras?.getString(PlayerMediaMetadataKeys.SERVER_ID).orEmpty()

val MediaItem.mediaItemId: Long
    get() = mediaMetadata.extras?.getLong(PlayerMediaMetadataKeys.MEDIA_ITEM_ID, 0L) ?: 0L

fun MediaItem.withFfmpegExtraction(enabled: Boolean, mode: VideoDecoderMode): MediaItem {
    val newExtras = Bundle(mediaMetadata.extras ?: Bundle()).apply {
        putBoolean(PlayerMediaMetadataKeys.FFMPEG_EXTRACTION, enabled)
        putString(PlayerMediaMetadataKeys.VIDEO_DECODER_MODE, mode.name)
    }
    return buildUpon()
        .setMediaMetadata(mediaMetadata.buildUpon().setExtras(newExtras).build())
        .build()
}

/**
 * NextPlayer-derived MediaSource.Factory integrating:
 * - OkHttp upstream + Media3 SimpleCache (LRU byte cache so scrubbing/replaying avoids re-downloading)
 * - Per-item OpenList Authorization header injection
 * - NextLib FfmpegMediaSourceFactory (HW+ & FFmpeg extraction modes)
 * - NextLib FfmpegSubtitleExtractorsFactory + withFfmpegSubtitles (ASS/SSA/SRT/PGS/VTT)
 */
class NextPlayerMediaSourceFactory(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val cacheManager: SmartCacheManager,
    private val cacheEnabled: () -> Boolean,
    private val cacheMaxMb: () -> Int,
) : MediaSource.Factory by DefaultMediaSourceFactory(context) {

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val headers = buildMap {
            val token = mediaItem.authToken
            if (token.isNotBlank()) put("Authorization", token)
        }

        val httpFactory = OkHttpDataSource.Factory(httpClient)
            .setDefaultRequestProperties(headers)
            .setUserAgent("OpenList-Android/1.0 (NextPlayer-Engine)")

        val baseFactory = DefaultDataSource.Factory(context, httpFactory)

        val effectiveFactory: DataSource.Factory = if (cacheEnabled() && !isAdaptiveStream(mediaItem)) {
            CacheDataSource.Factory()
                .setCache(cacheManager.getOrCreateMediaCache(cacheMaxMb()))
                .setUpstreamDataSourceFactory(baseFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            baseFactory
        }

        val headerAwareFactory = RequestHeadersDataSourceFactory(effectiveFactory, headers)

        if (mediaItem.usesFfmpegExtractor) {
            return FfmpegMediaSourceFactory(headerAwareFactory).createMediaSource(mediaItem)
        }

        return DefaultMediaSourceFactory(context, FfmpegSubtitleExtractorsFactory())
            .setDataSourceFactory(headerAwareFactory)
            .withFfmpegSubtitles(headerAwareFactory)
            .createMediaSource(mediaItem)
    }

    private fun isAdaptiveStream(item: MediaItem): Boolean {
        val uri = item.localConfiguration?.uri ?: return false
        val type = Util.inferContentType(uri, item.localConfiguration?.mimeType)
        return type == C.CONTENT_TYPE_HLS || type == C.CONTENT_TYPE_DASH || type == C.CONTENT_TYPE_RTSP
    }
}

class RequestHeadersDataSourceFactory(
    private val delegate: DataSource.Factory,
    private val headers: Map<String, String>,
) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        val source = delegate.createDataSource()
        return object : DataSource by source {
            override fun open(dataSpec: DataSpec): Long {
                val scheme = dataSpec.uri.scheme?.lowercase()
                val updated = if (headers.isNotEmpty() && (scheme == "http" || scheme == "https")) {
                    dataSpec.buildUpon()
                        .setHttpRequestHeaders(headers + dataSpec.httpRequestHeaders)
                        .build()
                } else {
                    dataSpec
                }
                return source.open(updated)
            }
        }
    }
}

/**
 * NextPlayer-derived HDR to SDR tone-mapping MediaCodecAdapter wrapper (API 31+).
 */
class OpenListHdrToneMapping {
    @Volatile
    var hdrEnabled: Boolean = true

    fun wrapCodecFactory(delegate: MediaCodecAdapter.Factory): MediaCodecAdapter.Factory =
        MediaCodecAdapter.Factory { configuration ->
            if (hdrEnabled || Build.VERSION.SDK_INT < 31) {
                delegate.createAdapter(configuration)
            } else {
                val mediaFormat = configuration.mediaFormat
                mediaFormat.setInteger(
                    MediaFormat.KEY_COLOR_TRANSFER_REQUEST,
                    MediaFormat.COLOR_TRANSFER_SDR_VIDEO,
                )
                try {
                    delegate.createAdapter(configuration)
                } catch (_: Exception) {
                    mediaFormat.removeKey(MediaFormat.KEY_COLOR_TRANSFER_REQUEST)
                    delegate.createAdapter(configuration)
                }
            }
        }
}

object SubtitleCharsetHelper {
    fun inferMimeType(nameOrUri: String): String {
        val ext = nameOrUri.substringBefore('?').substringAfterLast('.', "").lowercase()
        return when (ext) {
            "srt" -> MimeTypes.APPLICATION_SUBRIP
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            "vtt" -> MimeTypes.TEXT_VTT
            "ttml", "dfxp", "xml" -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    /**
     * Uses UniversalDetector (juniversalchardet) like NextPlayer to auto-detect non-UTF8 subtitles
     * (Sinhala/Tamil/CJK/Windows-125x/etc.) and convert them to a cached UTF-8 file.
     */
    fun convertLocalSubtitleToUtf8(
        context: Context,
        uri: Uri,
        cacheDir: File,
        preferredEncoding: String = "",
    ): Uri {
        return runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return uri
            val charsetName = if (preferredEncoding.isNotBlank() && Charset.isSupported(preferredEncoding)) {
                preferredEncoding
            } else {
                val detector = UniversalDetector(null)
                detector.handleData(bytes, 0, bytes.size.coerceAtMost(100_000))
                detector.dataEnd()
                detector.detectedCharset ?: "UTF-8"
            }
            if (charsetName.equals("UTF-8", ignoreCase = true)) return uri
            val sourceCharset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
            val decoded = String(bytes, sourceCharset)
            cacheDir.mkdirs()
            val outFile = File(cacheDir, "sub_${uri.toString().hashCode()}.srt")
            outFile.writeText(decoded, Charsets.UTF_8)
            Uri.fromFile(outFile)
        }.getOrDefault(uri)
    }
}
